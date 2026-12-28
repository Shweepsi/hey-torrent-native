package app.heywatchlist.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Interrupteur, en bout de ligne. Il ne fait que montrer l'état : c'est la
 * ligne entière qui se touche (`toggleable`, rôle `Switch`).
 */
@Composable
fun HeySwitch(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = HeyTheme.colors
    val animations = rememberAnimationsEnabled()
    val track by animateColorAsState(
        targetValue = if (checked) colors.primaryFill else colors.onBackgroundMuted,
        animationSpec = if (animations) tween(SWITCH_MILLIS) else snap(),
        label = "switch-track",
    )
    val knob by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = if (animations) tween(SWITCH_MILLIS) else snap(),
        label = "switch-knob",
    )
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .size(width = 52.dp, height = 32.dp)
            .clip(CircleShape)
            .background(track)
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(x = knob.roundToPx(), y = 0) }
                .size(26.dp)
                .shadow(elevation = 2.dp, shape = CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

private const val SWITCH_MILLIS = 150
