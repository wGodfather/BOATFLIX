@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.plugins

import com.nuvio.app.features.plugins.runtime.network.LOCAL_NETWORK_BLOCKED
import com.nuvio.app.features.plugins.runtime.network.PluginFetchBlockedException
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.AF_UNSPEC
import platform.posix.SEEK_END
import platform.posix.SOCK_STREAM
import platform.posix.addrinfo
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.freeaddrinfo
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.getaddrinfo
import platform.posix.memset
import platform.posix.rewind
import platform.posix.sockaddr_in
import platform.posix.sockaddr_in6

internal object PluginStorage {
    private const val pluginsStateKey = "plugins_state"
    private const val scraperCodeDirectoryName = "nuvio_plugin_scrapers"
    private val scraperCodeLock = SynchronizedObject()

    fun loadState(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey("${pluginsStateKey}_$profileId")

    fun saveState(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            payload,
            forKey = "${pluginsStateKey}_$profileId",
        )
    }

    fun hasScraperCode(profileId: Int, scraperId: String): Boolean =
        NSFileManager.defaultManager.fileExistsAtPath(scraperCodePath(profileId, scraperId))

    fun loadScraperCode(profileId: Int, scraperId: String): String? = synchronized(scraperCodeLock) {
        readUtf8File(scraperCodePath(profileId, scraperId))
    }

    fun saveScraperCode(
        profileId: Int,
        scraperId: String,
        code: String,
        overwrite: Boolean,
    ): Boolean {
        val manager = NSFileManager.defaultManager
        val target = scraperCodePath(profileId, scraperId)
        if (!overwrite && manager.fileExistsAtPath(target)) return true
        return synchronized(scraperCodeLock) {
            val directory = scraperCodeDirectory(profileId)
            if (!manager.createDirectoryAtPath(directory, true, null, null)) return@synchronized false
            if (!overwrite && manager.fileExistsAtPath(target)) return@synchronized true

            val temporary = "$target.tmp"
            val backup = "$target.backup"
            if (!writeUtf8File(temporary, code)) return@synchronized false

            try {
                if (!overwrite && manager.fileExistsAtPath(target)) return@synchronized true
                if (manager.fileExistsAtPath(backup) && !manager.removeItemAtPath(backup, null)) {
                    return@synchronized false
                }
                val hadTarget = manager.fileExistsAtPath(target)
                if (hadTarget && !manager.moveItemAtPath(target, backup, null)) return@synchronized false
                if (!manager.moveItemAtPath(temporary, target, null)) {
                    if (hadTarget) manager.moveItemAtPath(backup, target, null)
                    return@synchronized false
                }
                if (manager.fileExistsAtPath(backup)) manager.removeItemAtPath(backup, null)
                true
            } finally {
                if (manager.fileExistsAtPath(temporary)) manager.removeItemAtPath(temporary, null)
                if (manager.fileExistsAtPath(backup) && !manager.fileExistsAtPath(target)) {
                    manager.moveItemAtPath(backup, target, null)
                }
            }
        }
    }

    fun loadScraperSettings(scraperId: String): String? =
        NSUserDefaults.standardUserDefaults.stringForKey("settings_${scraperId}")

    fun saveScraperSettings(scraperId: String, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            payload,
            forKey = "settings_${scraperId}",
        )
    }

    private fun scraperCodeDirectory(profileId: Int): String =
        "${NSHomeDirectory()}/Library/Application Support/$scraperCodeDirectoryName/$profileId"

    private fun scraperCodePath(profileId: Int, scraperId: String): String =
        "${scraperCodeDirectory(profileId)}/${pluginDigestHex("SHA256", scraperId)}.js"
}

@OptIn(ExperimentalForeignApi::class)
private fun readUtf8File(path: String): String? {
    val file = fopen(path, "rb") ?: return null
    return try {
        if (fseek(file, 0L, SEEK_END) != 0) return null
        val size = ftell(file)
        if (size < 0L || size > Int.MAX_VALUE.toLong()) return null
        rewind(file)
        val bytes = ByteArray(size.toInt())
        if (bytes.isNotEmpty()) {
            val read = bytes.usePinned { pinned ->
                fread(pinned.addressOf(0), 1.convert(), bytes.size.convert(), file)
            }
            if (read.toLong() != bytes.size.toLong()) return null
        }
        bytes.decodeToString()
    } finally {
        fclose(file)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun writeUtf8File(path: String, value: String): Boolean {
    val bytes = value.encodeToByteArray()
    val file = fopen(path, "wb") ?: return false
    return try {
        if (bytes.isEmpty()) {
            true
        } else {
            val written = bytes.usePinned { pinned ->
                fwrite(pinned.addressOf(0), 1.convert(), bytes.size.convert(), file)
            }
            written.toLong() == bytes.size.toLong()
        }
    } finally {
        fclose(file)
    }
}

internal fun currentPluginPlatform(): String = "ios"

internal fun currentPluginPlatformTags(): Set<String> = setOf(currentPluginPlatform())

internal fun currentEpochMillis(): Long =
    (platform.Foundation.NSDate().timeIntervalSince1970 * 1000.0).toLong()

/**
 * Addresses [host] resolves to, so plugin fetches to names pointing at local addresses can be refused.
 * Unlike Android and desktop this fails closed: the iOS HTTP client resolves the name again on its own and
 * offers no DNS hook, so a name that cannot be resolved here is refused instead of being left to the client.
 */
internal suspend fun resolvePluginHostAddresses(host: String): List<ByteArray>? =
    withContext(Dispatchers.IO) {
        lookupHostAddresses(host)?.takeIf { it.isNotEmpty() }
            ?: throw PluginFetchBlockedException(LOCAL_NETWORK_BLOCKED)
    }

/** Every IPv4 and IPv6 address getaddrinfo returns for [host]; null when the lookup fails. */
@OptIn(ExperimentalForeignApi::class)
private fun lookupHostAddresses(host: String): List<ByteArray>? = memScoped {
    val hints = alloc<addrinfo>()
    memset(hints.ptr, 0, sizeOf<addrinfo>().convert())
    hints.ai_family = AF_UNSPEC
    hints.ai_socktype = SOCK_STREAM
    val result = alloc<CPointerVar<addrinfo>>()
    if (getaddrinfo(host, null, hints.ptr, result.ptr) != 0) return@memScoped null
    try {
        val addresses = mutableListOf<ByteArray>()
        var node = result.value
        while (node != null) {
            val info = node.pointed
            val address = info.ai_addr
            if (address != null) {
                when (info.ai_family) {
                    AF_INET -> addresses += address.reinterpret<sockaddr_in>().pointed.sin_addr.ptr.readBytes(4)
                    AF_INET6 -> addresses += address.reinterpret<sockaddr_in6>().pointed.sin6_addr.ptr.readBytes(16)
                    // Any other family: an empty address, which isBlockedPluginAddress refuses.
                    else -> addresses += ByteArray(0)
                }
            }
            node = info.ai_next
        }
        addresses
    } finally {
        freeaddrinfo(result.value)
    }
}
