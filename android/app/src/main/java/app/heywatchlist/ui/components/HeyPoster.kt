package app.heywatchlist.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.heywatchlist.ui.theme.HeyTheme
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import kotlinx.coroutines.launch

/**
 * Affiche, fond, vignette ou logo chargé par Coil : un fond uni tant que l'image
 * n'est pas là, puis l'image. Si elle manque ou échoue, le fond porte
 * [placeholderIcon]. Le contenu est décoratif : l'appelant porte le libellé.
 *
 * Seule une image qui arrive du réseau ou du disque apparaît en fondu ; une
 * image déjà en mémoire (affiche qui revient à l'écran au défilement, au
 * changement d'onglet ou au retour d'une fiche) est là tout de suite. Sans
 * cela, chaque retour refaisait le passage fond uni puis fondu : un
 * clignotement.
 *
 * Quand [url] change (l'aperçu d'une liste, puis la même image en plus grand sur
 * la fiche), la dernière image affichée reste dessous jusqu'à la fin du fondu de
 * la nouvelle, et lui sert de repli si elle échoue.
 *
 * Toute image à bord porte un filet de 1 dp à l'intérieur de ce bord, couleur des
 * bordures du thème : une image claire ne se fond plus dans un fond clair
 * (`docs/DESIGN.md`, « Finition »). Un fond plein cadre ([RectangleShape]) n'en a pas.
 */
@Composable
fun HeyPoster(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = HeyTheme.shapes.poster,
    placeholderIcon: ImageVector = HeyIcons.Film,
) {
    val colors = HeyTheme.colors
    // Dernière adresse dont l'image est arrivée, notée dès l'arrivée : si l'adresse change
    // pendant un fondu (aperçu de la liste puis grande taille de la fiche), l'image en cours
    // reste dessous au lieu de laisser un trou.
    var shown by remember { mutableStateOf<String?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    var covered by remember(url) { mutableStateOf(false) }
    val animations = rememberAnimationsEnabled()
    // Opacité de l'image : lue au dessin seulement, le fondu ne recompose rien.
    val fade = remember(url) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // Image d'avant le changement d'adresse, gardée jusqu'à ce que la nouvelle la couvre.
    val before = remember(url) { shown }
    val previous = if (url != null && !covered) before?.takeIf { it != url } else null
    Box(
        // Le filet vient après le fond : il se dessine par-dessus l'image.
        modifier = modifier
            .clip(shape)
            .background(colors.glassFillFallback)
            .then(if (shape != RectangleShape) Modifier.border(1.dp, colors.glassBorder, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (previous != null) {
            AsyncImage(
                model = previous,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (url == null || (failed && previous == null)) {
            HeyIcon(icon = placeholderIcon, contentDescription = null, tint = colors.onBackgroundMuted, iconSize = 32.dp)
        } else if (!failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    // Seule une image venue du réseau se fond. Déjà sur l'appareil (mémoire ou disque),
                    // elle apparaît d'un coup : la fiche ouverte depuis une liste ne refait pas
                    // apparaître en fondu une affiche déjà vue, ni son fond d'ambiance.
                    val fromDevice = success.result.dataSource != DataSource.NETWORK
                    shown = url
                    scope.launch {
                        if (fromDevice || !animations) {
                            fade.snapTo(1f)
                        } else {
                            fade.animateTo(1f, tween(durationMillis = FADE_MILLIS))
                        }
                        covered = true
                    }
                },
                onError = { failed = true },
            )
        }
    }
}

private const val FADE_MILLIS = 200
