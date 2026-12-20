package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioAsyncImage as AsyncImage
import com.nuvio.app.core.ui.tvFocusIndicationOrNull
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.tmdb.TmdbWatchProviders
import com.nuvio.app.features.tmdb.WatchProvider
import com.nuvio.app.features.tmdb.WatchProviderGroups
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** "Where to watch": provider logos for the user's region, loaded lazily; renders nothing when unavailable. */
@Composable
fun DetailWatchProvidersSection(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
) {
    var groups by remember(meta.id) { mutableStateOf<WatchProviderGroups?>(null) }
    LaunchedEffect(meta.id) {
        groups = TmdbWatchProviders.load(meta.id, meta.type, meta.imdbId)
    }
    val loaded = groups ?: return
    val uriHandler = LocalUriHandler.current
    val link = loaded.link
    val openLink: (() -> Unit)? = link?.let { url -> { runCatching { uriHandler.openUri(url) } } }

    DetailSection(
        title = stringResource(Res.string.watch_providers_title),
        modifier = modifier.then(
            if (openLink != null) Modifier.clickable(
                indication = tvFocusIndicationOrNull(),
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = openLink,
            ) else Modifier
        ),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WatchProviderGroup(stringResource(Res.string.watch_providers_subscription), loaded.subscription)
            WatchProviderGroup(stringResource(Res.string.watch_providers_rent_buy), loaded.rentOrBuy)
            Text(
                text = stringResource(Res.string.watch_providers_source),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchProviderGroup(label: String, providers: List<WatchProvider>) {
    if (providers.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            providers.forEach { provider ->
                Column(modifier = Modifier.width(64.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (provider.logoUrl != null) {
                        AsyncImage(
                            model = provider.logoUrl,
                            contentDescription = provider.name,
                            modifier = Modifier.width(48.dp).height(48.dp).clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}
