package com.nuvio.app.core.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Default indication on Android TV: the focused element is drawn slightly larger with a white
 * outline, so the remote's position is always visible. Touch/press feedback stays a light overlay.
 */
internal object TvFocusIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TvFocusNode(interactionSource)
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0x7F0C05
}

/** For clickables that deliberately draw no press feedback: on TV they still need the focus outline. */
fun tvFocusIndicationOrNull(): androidx.compose.foundation.Indication? = if (TvMode.isTv) TvFocusIndication else null

/**
 * Ripple with a visible focus state for Material components that draw their own ripple. The colour
 * follows the content colour, so the focus overlay is light on dark surfaces and dark on light buttons.
 */
internal val TvRippleConfiguration = RippleConfiguration(
    color = Color.Unspecified,
    rippleAlpha = RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.24f, hoveredAlpha = 0.08f, pressedAlpha = 0.20f),
)

private class TvFocusNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var focused = false
    private var pressed = false

    override fun onAttach() {
        coroutineScope.launch {
            val focuses = mutableListOf<FocusInteraction.Focus>()
            val presses = mutableListOf<PressInteraction.Press>()
            source.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focuses += interaction
                    is FocusInteraction.Unfocus -> focuses -= interaction.focus
                    is PressInteraction.Press -> presses += interaction
                    is PressInteraction.Release -> presses -= interaction.press
                    is PressInteraction.Cancel -> presses -= interaction.press
                }
                val nowFocused = focuses.isNotEmpty()
                val nowPressed = presses.isNotEmpty()
                if (nowFocused != focused || nowPressed != pressed) {
                    focused = nowFocused
                    pressed = nowPressed
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (!focused) {
            drawContent()
            if (pressed) drawRect(Color.White.copy(alpha = 0.12f))
            return
        }
        // Small items grow by 4%; wide ones (text fields, rows) by at most ~12dp so content does not shift.
        val growth = if (size.width > 0f) minOf(FOCUS_SCALE - 1f, 12.dp.toPx() / size.width) else 0f
        scale(1f + growth) { this@draw.drawContent() }
        drawRect(Color.White.copy(alpha = if (pressed) 0.18f else 0.08f))
        val stroke = 3.dp.toPx()
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(12.dp.toPx()),
            style = Stroke(width = stroke),
        )
    }

    private companion object {
        const val FOCUS_SCALE = 1.04f
    }
}
