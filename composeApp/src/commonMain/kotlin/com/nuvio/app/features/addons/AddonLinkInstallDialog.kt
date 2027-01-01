package com.nuvio.app.features.addons

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.deeplink.addonLinkHost
import com.nuvio.app.core.ui.NuvioStatusModal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.addon_link_install_confirm
import nuvio.composeapp.generated.resources.addon_link_install_message
import nuvio.composeapp.generated.resources.addon_link_install_title
import nuvio.composeapp.generated.resources.v151_sec_addon_details
import nuvio.composeapp.generated.resources.v151_sec_addon_failed
import nuvio.composeapp.generated.resources.v151_sec_addon_loading
import nuvio.composeapp.generated.resources.v151_sec_addon_offer_catalogs
import nuvio.composeapp.generated.resources.v151_sec_addon_offer_details
import nuvio.composeapp.generated.resources.v151_sec_addon_offer_none
import nuvio.composeapp.generated.resources.v151_sec_addon_offer_sources
import nuvio.composeapp.generated.resources.v151_sec_addon_offer_subtitles
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val DETAILS_TIMEOUT_MS = 10_000L
private const val MAX_NAME_CHARS = 60

internal enum class AddonOffer(val label: StringResource) {
    Catalogs(Res.string.v151_sec_addon_offer_catalogs),
    Details(Res.string.v151_sec_addon_offer_details),
    Sources(Res.string.v151_sec_addon_offer_sources),
    Subtitles(Res.string.v151_sec_addon_offer_subtitles),
}

internal data class AddonLinkDetails(val name: String, val offers: List<AddonOffer>)

/**
 * Asks before an addon from a link is installed: a web page or another app can open such a link, so only the user
 * decides. The answer never waits for the addon's name and content, which appear once its server has sent them.
 */
@Composable
internal fun AddonLinkInstallDialog(manifestUrl: String?, onInstall: () -> Unit, onDismiss: () -> Unit) {
    if (manifestUrl == null) return
    var isLoading by remember(manifestUrl) { mutableStateOf(true) }
    var details by remember(manifestUrl) { mutableStateOf<AddonLinkDetails?>(null) }
    LaunchedEffect(manifestUrl) {
        details = loadAddonLinkDetails(manifestUrl)
        isLoading = false
    }
    val loaded = details
    val about = when {
        loaded != null -> stringResource(
            Res.string.v151_sec_addon_details,
            loaded.name,
            loaded.offers.map { stringResource(it.label) }.joinToString(", ")
                .ifEmpty { stringResource(Res.string.v151_sec_addon_offer_none) },
        )
        isLoading -> stringResource(Res.string.v151_sec_addon_loading)
        else -> stringResource(Res.string.v151_sec_addon_failed)
    }
    NuvioStatusModal(
        title = stringResource(Res.string.addon_link_install_title),
        message = stringResource(Res.string.addon_link_install_message, "${addonLinkHost(manifestUrl)}\n\n$about"),
        // The text is long for a phone held sideways: the buttons must stay reachable.
        modifier = Modifier.verticalScroll(rememberScrollState()),
        isVisible = true,
        confirmText = stringResource(Res.string.addon_link_install_confirm),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = onInstall,
        onDismiss = onDismiss,
    )
}

private suspend fun loadAddonLinkDetails(link: String): AddonLinkDetails? = try {
    withTimeoutOrNull(DETAILS_TIMEOUT_MS) {
        withContext(Dispatchers.Default) {
            val response = httpRequestRaw("GET", manifestAddress(link), mapOf("Accept" to "application/json"), body = "")
            if (response.status in 200..299) parseAddonLinkDetails(response.body) else null
        }
    }
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

/** A link without the file name is completed the way [AddonRepository.addAddon] does it. */
internal fun manifestAddress(link: String): String {
    val address = link.substringBefore('#')
    val path = address.substringBefore('?')
    val file = path.trimEnd('/').let { if (it.endsWith("/manifest.json")) it else "$it/manifest.json" }
    return file + address.removePrefix(path)
}

/** Reads only what the question shows: nothing of an addon the user has not agreed to is set up here. */
internal fun parseAddonLinkDetails(payload: String): AddonLinkDetails? {
    val root = runCatching { Json.parseToJsonElement(payload) }.getOrNull() as? JsonObject ?: return null
    // The text comes from the addon: line breaks or direction marks could make it look like part of the question.
    val name = root["name"].text()?.map { if (it.isISOControl()) ' ' else it }
        ?.filter { it.category != CharCategory.FORMAT }?.joinToString("")
        ?.trim()?.take(MAX_NAME_CHARS)?.takeIf { it.isNotEmpty() } ?: return null
    val resources = (root["resources"] as? JsonArray).orEmpty()
        .mapNotNull { ((it as? JsonObject)?.get("name") ?: it).text()?.lowercase() }
    return AddonLinkDetails(
        name = name,
        offers = AddonOffer.entries.filter { offer ->
            when (offer) {
                AddonOffer.Catalogs -> !(root["catalogs"] as? JsonArray).isNullOrEmpty()
                AddonOffer.Details -> "meta" in resources
                AddonOffer.Sources -> "stream" in resources
                AddonOffer.Subtitles -> "subtitles" in resources || "subtitle" in resources
            }
        },
    )
}

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
