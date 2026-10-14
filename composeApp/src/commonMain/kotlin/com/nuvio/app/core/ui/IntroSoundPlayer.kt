package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

internal interface IntroSoundPlayer {
    suspend fun play(wav: ByteArray)
    fun close()
}

internal val LocalIntroSoundPlayer = staticCompositionLocalOf<IntroSoundPlayer?> { null }

@Composable
internal expect fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer
