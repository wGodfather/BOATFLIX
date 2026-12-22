package com.nuvio.app.features.downloads

import android.util.AtomicFile
import androidx.core.content.FileProvider
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * AtomicFile commits a write by renaming the new file over the old one. rename(2) on a device
 * replaces the target, but java.io.File.renameTo does not on a Windows host, so every write
 * after the first would be dropped there. Replace the target the way the device does.
 */
@Implements(AtomicFile::class)
class ReplacingRenameAtomicFile {
    companion object {
        @JvmStatic
        @Implementation
        fun rename(source: File, target: File) {
            if (target.isDirectory) target.delete()
            // AtomicFile only logs a failed rename.
            runCatching { Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        }
    }
}

/** FileProvider keeps the folders of the first application it served, but every test has an application of its own. */
internal fun forgetFileProviderRoots() {
    val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>
    synchronized(cache) { cache.clear() }
}

/**
 * FileProvider checks that a file lies under a configured root with a '/' separator, which never
 * matches a Windows host path. Compare the paths with '/' separators as on a device.
 */
@Implements(className = "androidx.core.content.FileProvider\$SimplePathStrategy", isInAndroidSdk = false)
class PortableFileProviderRoots {
    @Implementation
    fun belongsToRoot(filePath: String, rootPath: String): Boolean {
        val root = rootPath.replace(File.separatorChar, '/').removeSuffix("/")
        return filePath.replace(File.separatorChar, '/').startsWith("$root/")
    }
}
