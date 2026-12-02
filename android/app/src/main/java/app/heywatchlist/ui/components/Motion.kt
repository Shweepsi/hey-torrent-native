package app.heywatchlist.ui.components

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/**
 * Faux quand la personne a supprimé les animations dans les réglages
 * d'accessibilité d'Android (échelle de durée des animations à zéro) : les
 * composants animés se figent alors. Lu à l'affichage de l'écran.
 */
@Composable
fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
}

/** Enfoncement d'un élément touchable : il rétrécit un peu tant qu'on appuie. */
@Stable
class Press internal constructor(val interaction: MutableInteractionSource, internal val scale: State<Float>)

/** À partager entre [pressScale] et le `clickable` de l'élément (son `interactionSource`). */
@Composable
fun rememberPress(): Press {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val animations = rememberAnimationsEnabled()
    val scale = animateFloatAsState(
        targetValue = if (pressed && animations) PRESSED_SCALE else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return remember(interaction, scale) { Press(interaction, scale) }
}

/** Applique l'enfoncement de [press] ; à placer en tête de la chaîne, avant le fond. */
fun Modifier.pressScale(press: Press): Modifier = graphicsLayer {
    scaleX = press.scale.value
    scaleY = press.scale.value
}

/**
 * Le « souffle » d'une icône pendant que l'IA répond : elle gonfle et s'éclaircit
 * à peine, puis revient. Rien ne bouge quand [active] est faux ni quand les
 * animations sont supprimées dans l'accessibilité d'Android.
 */
@Composable
fun Modifier.breathing(active: Boolean): Modifier {
    if (!active || !rememberAnimationsEnabled()) return this
    val breath = rememberInfiniteTransition(label = "breathing").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = BREATH_MILLIS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    // La valeur n'est lue qu'au dessin : le souffle ne recompose rien.
    return graphicsLayer {
        val scale = 1f + BREATH_GROWTH * breath.value
        scaleX = scale
        scaleY = scale
        alpha = 1f - BREATH_FADE * breath.value
    }
}

private const val PRESSED_SCALE = 0.97f
private const val BREATH_MILLIS = 1000
private const val BREATH_GROWTH = 0.07f
private const val BREATH_FADE = 0.45f
