package com.nuvio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.ui.ImageAddressInterceptor
import com.nuvio.app.core.ui.NativeProfileSwitcherController
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.BoatflixIntro
import com.nuvio.app.core.ui.addPlatformImageComponents
import com.nuvio.app.core.ui.InterfaceScale
import com.nuvio.app.core.ui.desktopUiScaleForWindow
import com.nuvio.app.core.ui.platformProvidesImageLoader
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.TabsRoute

fun disposeRoute(route: AppRoute) {
    disposeRouteResources(route)
}

@OptIn(ExperimentalCoilApi::class)
@Composable
@Preview
fun App(
    initialTab: AppScreenTab = AppScreenTab.Home,
    initialRoute: AppRoute = TabsRoute,
    useNativeNavigation: Boolean = false,
    useNativeTabBar: Boolean = false,
    useTabletFloatingTabBar: Boolean = false,
    ownsAppRuntime: Boolean = true,
    bypassAppGate: Boolean = false,
    onNavigate: ((AppRoute, launchSingleTop: Boolean) -> Unit)? = null,
    onGoBack: (() -> Unit)? = null,
    onReplace: ((AppRoute) -> Unit)? = null,
    onActivate: ((AppScreenTab) -> Unit)? = null,
    onAppReady: ((Boolean) -> Unit)? = null,
    onTabTitles: ((home: String, search: String, library: String, profile: String, switchProfile: String, addProfile: String) -> Unit)? = null,
    nativeProfileSwitcherController: NativeProfileSwitcherController? = null,
    appGateController: AppGateController? = null,
) {
    var introVisible by rememberSaveable { mutableStateOf(ownsAppRuntime && !bypassAppGate && initialRoute == TabsRoute) }
    AppEnvironment {
        Box(Modifier.fillMaxSize()) {
        // The app starts under the intro so session, profile and home catalogs load while it
        // plays. Mobile already covers it with the launch overlay; desktop keeps it hidden.
        Box(Modifier.fillMaxSize().heldBehindIntro(introVisible && isDesktop)) {
        AppGate(
            initialTab = initialTab,
            initialRoute = initialRoute,
            useNativeNavigation = useNativeNavigation,
            useNativeTabBar = useNativeTabBar,
            useTabletFloatingTabBar = useTabletFloatingTabBar,
            ownsAppRuntime = ownsAppRuntime,
            bypassAppGate = bypassAppGate,
            renderMainContent = true,
            showLaunchOverlay = !isDesktop,
            onNavigate = onNavigate,
            onGoBack = onGoBack,
            onReplace = onReplace,
            onActivate = onActivate,
            onAppReady = onAppReady,
            onMainContentMountChanged = null,
            onMainContentVisibleChanged = null,
            onTabTitles = onTabTitles,
            nativeProfileSwitcherController = nativeProfileSwitcherController,
            appGateController = appGateController,
        )
        }
        if (introVisible) BoatflixIntro(onFinished = { introVisible = false })
        }
    }
}

/**
 * Keeps composed content running (effects, loads, measurement) while it is neither placed nor
 * drawn, so it takes no pointer input or focus search, and swallows key events that would reach it.
 */
internal fun Modifier.heldBehindIntro(held: Boolean): Modifier =
    if (!held) {
        this
    } else {
        this
            .onPreviewKeyEvent { true }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {}
            }
    }

// Everything goes into one components {} block: each components {} call replaces the whole registry.
@OptIn(ExperimentalCoilApi::class)
internal fun newAppImageLoader(context: PlatformContext): ImageLoader =
    ImageLoader.Builder(context)
        .crossfade(true)
        .diskCachePolicy(CachePolicy.ENABLED)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .components {
            add(CustomPosterFallbackInterceptor())
            add(ImageAddressInterceptor())
            add(SvgDecoder.Factory())
            add(
                coil3.network.ktor3.KtorNetworkFetcherFactory(
                    cacheStrategy = { coil3.network.cachecontrol.CacheControlCacheStrategy() },
                ),
            )
            addPlatformImageComponents()
        }
        .build()

@Composable
internal fun AppEnvironment(content: @Composable () -> Unit) {
    if (!platformProvidesImageLoader) {
        setSingletonImageLoaderFactory { context -> newAppImageLoader(context) }
    }
    val selectedTheme by remember {
        ThemeSettingsRepository.ensureLoaded()
        ThemeSettingsRepository.selectedTheme
    }.collectAsStateWithLifecycle()
    val amoledEnabled by remember {
        ThemeSettingsRepository.amoledEnabled
    }.collectAsStateWithLifecycle()

    val customThemeColors by ThemeSettingsRepository.customThemeColors.collectAsStateWithLifecycle()
    val interfaceScale by InterfaceScale.percent.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        NuvioTheme(
            appTheme = selectedTheme,
            amoled = amoledEnabled,
            customThemeColors = customThemeColors,
            desktopUiScale = desktopUiScaleForWindow(maxWidth.value, maxHeight.value) * interfaceScale / 100f,
        ) {
            content()
        }
    }
}
