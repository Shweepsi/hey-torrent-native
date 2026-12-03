package app.heywatchlist.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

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
 * Retour d'appui de toute l'app (`LocalIndication`, posé par `HeyTheme`) : un voile
 * de [color] sur l'élément tant qu'on appuie, qui vient et repart en 150 ms. Il
 * remplace le voile noir à 30 % de Compose sans Material. L'élément le découpe à
 * sa forme en plaçant `clip` avant `clickable`.
 */
class PressVeil(private val color: Color, private val animated: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressVeilNode(interactionSource, color, animated)

    override fun equals(other: Any?): Boolean = other is PressVeil && other.color == color && other.animated == animated

    override fun hashCode(): Int = 31 * color.hashCode() + animated.hashCode()
}

private class PressVeilNode(
    private val interactionSource: InteractionSource,
    private val color: Color,
    private val animated: Boolean,
) : Modifier.Node(), DrawModifierNode {
    private val strength = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var presses = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                }
                val target = if (presses > 0) 1f else 0f
                launch {
                    if (animated) {
                        strength.animateTo(target, tween(PRESS_MILLIS)) { invalidateDraw() }
                    } else {
                        strength.snapTo(target)
                        invalidateDraw()
                    }
                }
            }
        }
    }

    // Redessiné à chaque pas de l'animation, sans recomposition.
    override fun ContentDrawScope.draw() {
        drawContent()
        if (strength.value > 0f) drawRect(color = color, alpha = strength.value)
    }
}

/**
 * Le « souffle » du libellé « IA » pendant que l'IA répond : il s'éclaircit puis
 * revient, sans rien d'autre. Rien ne bouge quand [active] est faux ni quand les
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
    return graphicsLayer { alpha = 1f - BREATH_FADE * breath.value }
}

private const val PRESSED_SCALE = 0.97f
private const val PRESS_MILLIS = 150
private const val BREATH_MILLIS = 1000
private const val BREATH_FADE = 0.45f
