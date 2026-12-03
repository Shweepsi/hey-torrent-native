package app.heywatchlist.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Icônes dessinées à la main (pas de bibliothèque d'icônes), sur une grille de
 * 24 × 24. Les contours sont noirs : [HeyIcon] les teinte, et règle leur trait
 * à [ICON_STROKE] quelle que soit la taille.
 */
object HeyIcons {
    val Search: ImageVector by lazy {
        stroked("Search") {
            moveTo(18f, 11f)
            arcTo(7f, 7f, 0f, true, true, 4f, 11f)
            arcTo(7f, 7f, 0f, true, true, 18f, 11f)
            moveTo(16.2f, 16.2f)
            lineTo(21f, 21f)
        }
    }

    val Back: ImageVector by lazy {
        stroked("Back") {
            moveTo(19f, 12f)
            lineTo(5f, 12f)
            moveTo(12f, 5f)
            lineTo(5f, 12f)
            lineTo(12f, 19f)
        }
    }

    val Close: ImageVector by lazy {
        stroked("Close") {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val ChevronDown: ImageVector by lazy {
        stroked("ChevronDown") {
            moveTo(6f, 9f)
            lineTo(12f, 15f)
            lineTo(18f, 9f)
        }
    }

    val Plus: ImageVector by lazy {
        stroked("Plus") {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(5f, 12f)
            lineTo(19f, 12f)
        }
    }

    val Check: ImageVector by lazy {
        stroked("Check") {
            moveTo(5f, 12.5f)
            lineTo(10f, 17.5f)
            lineTo(19f, 7f)
        }
    }

    /** Cercle et point d'exclamation : un échec, une alerte. */
    val Alert: ImageVector by lazy {
        stroked("Alert") {
            moveTo(21f, 12f)
            arcTo(9f, 9f, 0f, true, true, 3f, 12f)
            arcTo(9f, 9f, 0f, true, true, 21f, 12f)
            moveTo(12f, 7.5f)
            lineTo(12f, 13f)
            moveTo(12f, 16.5f)
            lineTo(12f, 16.6f)
        }
    }

    val Play: ImageVector by lazy {
        filled("Play") {
            moveTo(8f, 5f)
            lineTo(19f, 12f)
            lineTo(8f, 19f)
            close()
        }
    }

    val Star: ImageVector by lazy {
        filled("Star") {
            moveTo(12f, 2.5f)
            lineTo(14.8f, 8.7f)
            lineTo(21.5f, 9.4f)
            lineTo(16.5f, 13.9f)
            lineTo(17.9f, 20.5f)
            lineTo(12f, 17.1f)
            lineTo(6.1f, 20.5f)
            lineTo(7.5f, 13.9f)
            lineTo(2.5f, 9.4f)
            lineTo(9.2f, 8.7f)
            close()
        }
    }

    /** Image absente : une pellicule. */
    val Film: ImageVector by lazy {
        stroked("Film") {
            moveTo(6f, 4f)
            lineTo(18f, 4f)
            arcTo(2f, 2f, 0f, false, true, 20f, 6f)
            lineTo(20f, 18f)
            arcTo(2f, 2f, 0f, false, true, 18f, 20f)
            lineTo(6f, 20f)
            arcTo(2f, 2f, 0f, false, true, 4f, 18f)
            lineTo(4f, 6f)
            arcTo(2f, 2f, 0f, false, true, 6f, 4f)
            close()
            moveTo(8f, 4f)
            lineTo(8f, 20f)
            moveTo(16f, 4f)
            lineTo(16f, 20f)
            moveTo(4f, 9f)
            lineTo(8f, 9f)
            moveTo(4f, 15f)
            lineTo(8f, 15f)
            moveTo(16f, 9f)
            lineTo(20f, 9f)
            moveTo(16f, 15f)
            lineTo(20f, 15f)
        }
    }

    /** Photo absente : un buste. */
    val Person: ImageVector by lazy {
        stroked("Person") {
            moveTo(16f, 8f)
            arcTo(4f, 4f, 0f, true, true, 8f, 8f)
            arcTo(4f, 4f, 0f, true, true, 16f, 8f)
            moveTo(4f, 21f)
            curveTo(4f, 16.5f, 7.5f, 14f, 12f, 14f)
            curveTo(16.5f, 14f, 20f, 16.5f, 20f, 21f)
        }
    }

    /** Onglet Découvrir : une boussole. */
    val Compass: ImageVector by lazy {
        stroked("Compass") {
            circle(12f, 12f, 9f)
            moveTo(15.5f, 8.5f)
            lineTo(13.4f, 13.4f)
            lineTo(8.5f, 15.5f)
            lineTo(10.6f, 10.6f)
            close()
        }
    }

    /** Onglet Watchlist : un marque-page. */
    val Bookmark: ImageVector by lazy {
        stroked("Bookmark") {
            moveTo(6.5f, 4f)
            lineTo(17.5f, 4f)
            lineTo(17.5f, 20f)
            lineTo(12f, 16.2f)
            lineTo(6.5f, 20f)
            close()
        }
    }

    /** Titre de la watchlist, sur une affiche : le même marque-page, plein. */
    val BookmarkFilled: ImageVector by lazy {
        filled("BookmarkFilled") {
            moveTo(6.5f, 4f)
            lineTo(17.5f, 4f)
            lineTo(17.5f, 20f)
            lineTo(12f, 16.2f)
            lineTo(6.5f, 20f)
            close()
        }
    }

    /** Titre déjà vu : un œil. */
    val Eye: ImageVector by lazy {
        stroked("Eye") {
            moveTo(2.5f, 12f)
            curveTo(5f, 7.5f, 8.3f, 5.5f, 12f, 5.5f)
            curveTo(15.7f, 5.5f, 19f, 7.5f, 21.5f, 12f)
            curveTo(19f, 16.5f, 15.7f, 18.5f, 12f, 18.5f)
            curveTo(8.3f, 18.5f, 5f, 16.5f, 2.5f, 12f)
            close()
            circle(12f, 12f, 3f)
        }
    }

    /** Onglet Réglages : des curseurs. */
    val Sliders: ImageVector by lazy {
        stroked("Sliders") {
            moveTo(4f, 7f)
            lineTo(7f, 7f)
            circle(9f, 7f, 2f)
            moveTo(11f, 7f)
            lineTo(20f, 7f)
            moveTo(4f, 12f)
            lineTo(13f, 12f)
            circle(15f, 12f, 2f)
            moveTo(17f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 17f)
            lineTo(6f, 17f)
            circle(8f, 17f, 2f)
            moveTo(10f, 17f)
            lineTo(20f, 17f)
        }
    }

    val Bell: ImageVector by lazy {
        stroked("Bell") {
            moveTo(6f, 16f)
            lineTo(6f, 11f)
            arcTo(6f, 6f, 0f, false, true, 18f, 11f)
            lineTo(18f, 16f)
            lineTo(19.5f, 18f)
            lineTo(4.5f, 18f)
            close()
            moveTo(10f, 20.5f)
            arcTo(2f, 2f, 0f, false, false, 14f, 20.5f)
        }
    }

    /** Demande en attente. */
    val Clock: ImageVector by lazy {
        stroked("Clock") {
            circle(12f, 12f, 9f)
            moveTo(12f, 7f)
            lineTo(12f, 12f)
            lineTo(15.5f, 14f)
        }
    }

    /** Téléchargement, demande en cours. */
    val Download: ImageVector by lazy {
        stroked("Download") {
            moveTo(12f, 4f)
            lineTo(12f, 15f)
            moveTo(7f, 10.5f)
            lineTo(12f, 15.5f)
            lineTo(17f, 10.5f)
            moveTo(5f, 19.5f)
            lineTo(19f, 19.5f)
        }
    }

    /** Admin : les demandes reçues. */
    val Inbox: ImageVector by lazy {
        stroked("Inbox") {
            moveTo(4f, 13f)
            lineTo(6.5f, 5f)
            lineTo(17.5f, 5f)
            lineTo(20f, 13f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(4f, 13f)
            lineTo(8.5f, 13f)
            lineTo(10f, 15.5f)
            lineTo(14f, 15.5f)
            lineTo(15.5f, 13f)
            lineTo(20f, 13f)
        }
    }

    /** Admin : les serveurs. */
    val Server: ImageVector by lazy {
        stroked("Server") {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 11f)
            lineTo(4f, 11f)
            close()
            moveTo(4f, 13f)
            lineTo(20f, 13f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(7.5f, 8f)
            lineTo(7.6f, 8f)
            moveTo(7.5f, 16f)
            lineTo(7.6f, 16f)
        }
    }

    /** Admin : les comptes et leur accès. */
    val People: ImageVector by lazy {
        stroked("People") {
            circle(9f, 8f, 3.5f)
            moveTo(2.5f, 20f)
            curveTo(2.5f, 16f, 5.5f, 14f, 9f, 14f)
            curveTo(12.5f, 14f, 15.5f, 16f, 15.5f, 20f)
            moveTo(15f, 4.9f)
            arcTo(3.2f, 3.2f, 0f, false, true, 15f, 11.1f)
            moveTo(17f, 14.3f)
            curveTo(19.6f, 15f, 21.5f, 16.9f, 21.5f, 20f)
        }
    }

    /** Admin : les statistiques. */
    val Chart: ImageVector by lazy {
        stroked("Chart") {
            moveTo(4f, 20f)
            lineTo(20f, 20f)
            moveTo(7f, 16.5f)
            lineTo(7f, 12f)
            moveTo(12f, 16.5f)
            lineTo(12f, 6f)
            moveTo(17f, 16.5f)
            lineTo(17f, 9.5f)
        }
    }

    /** Cercle complet de centre ([cx], [cy]) et de rayon [r], en deux demi-arcs. */
    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, false, true, cx - r, cy)
        arcTo(r, r, 0f, false, true, cx + r, cy)
    }

    private fun stroked(name: String, pathBuilder: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = pathBuilder,
        ).build()

    private fun filled(name: String, pathBuilder: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            fill = SolidColor(Color.Black),
            pathBuilder = pathBuilder,
        ).build()
}

/**
 * Trait de toutes les icônes à contour, à l'écran, quelle que soit leur taille
 * (`docs/DESIGN.md`, « Finition ») : sans cela, il allait de 1 dp (icône de 12)
 * à 3 dp (icône de 36).
 */
val ICON_STROKE = 1.75.dp

/**
 * Une icône de [HeyIcons], teintée. [contentDescription] vaut `null` quand le
 * texte voisin dit déjà la même chose.
 *
 * Tailles de l'app, cinq en tout : 12 (pastilles), 16 (lignes d'état),
 * 20 (boutons, champ de recherche), 24 (onglets, boutons ronds) et 32 (image
 * absente, état vide, avatar).
 */
@Composable
fun HeyIcon(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = HeyTheme.colors.onBackground,
    iconSize: Dp = 24.dp,
) {
    val drawn = remember(icon, iconSize) { icon.withStrokeAt(iconSize) }
    Image(
        imageVector = drawn,
        contentDescription = contentDescription,
        modifier = modifier.size(iconSize),
        colorFilter = ColorFilter.tint(tint),
    )
}

/**
 * La même icône, son trait recalculé pour mesurer [ICON_STROKE] une fois dessinée
 * en [size] : le trait d'un vecteur suit sa grille, donc la taille d'affichage.
 * Les formes pleines ne changent pas.
 */
internal fun ImageVector.withStrokeAt(size: Dp): ImageVector {
    val width = ICON_STROKE.value * viewportWidth / size.value
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = defaultWidth,
        defaultHeight = defaultHeight,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        tintColor = tintColor,
        tintBlendMode = tintBlendMode,
        autoMirror = autoMirror,
    )
    root.forEach { builder.copy(it, width) }
    return builder.build()
}

private fun ImageVector.Builder.copy(node: VectorNode, strokeWidth: Float) {
    when (node) {
        is VectorPath -> addPath(
            pathData = node.pathData,
            pathFillType = node.pathFillType,
            name = node.name,
            fill = node.fill,
            fillAlpha = node.fillAlpha,
            stroke = node.stroke,
            strokeAlpha = node.strokeAlpha,
            strokeLineWidth = if (node.stroke != null) strokeWidth else node.strokeLineWidth,
            strokeLineCap = node.strokeLineCap,
            strokeLineJoin = node.strokeLineJoin,
            strokeLineMiter = node.strokeLineMiter,
            trimPathStart = node.trimPathStart,
            trimPathEnd = node.trimPathEnd,
            trimPathOffset = node.trimPathOffset,
        )
        is VectorGroup -> {
            addGroup(
                name = node.name,
                rotate = node.rotation,
                pivotX = node.pivotX,
                pivotY = node.pivotY,
                scaleX = node.scaleX,
                scaleY = node.scaleY,
                translationX = node.translationX,
                translationY = node.translationY,
                clipPathData = node.clipPathData,
            )
            node.forEach { copy(it, strokeWidth) }
            clearGroup()
        }
    }
}
