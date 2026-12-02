package app.heywatchlist.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Icônes dessinées à la main (pas de bibliothèque d'icônes), sur une grille de
 * 24 × 24. Les contours sont noirs : [HeyIcon] les teinte.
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

    /**
     * Cerveau : tout ce que fait l'IA (recherche, conseil de Claude, assistant).
     * C'est l'icône « neurology » des Material Symbols (Google, licence Apache 2.0),
     * telle quelle sur sa grille de 960 (moins un point sans surface), pas un dessin à nous.
     */
    val Brain: ImageVector by lazy {
        ImageVector.Builder(
            name = "Brain",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = BRAIN_VIEWPORT,
            viewportHeight = BRAIN_VIEWPORT,
        ).addPath(
            pathData = addPathNodes(BRAIN_PATH),
            fill = SolidColor(Color.Black),
        ).build()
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

    private const val BRAIN_VIEWPORT = 960f
    private const val BRAIN_PATH =
        "M390,840Q339,840 302,804.5Q265,769 260,719Q200,711 160,666Q120,621 120,560" +
        "Q120,539 125.5,518.5Q131,498 142,480Q131,462 125.5,442Q120,422 120,400Q120,339 160,294.5" +
        "Q200,250 259,242Q259,242 259,242Q259,242 259,242Q262,191 300,155.5Q338,120 390,120" +
        "Q416,120 438.5,130Q461,140 480,157Q498,140 521,130Q544,120 570,120Q622,120 659.5,155" +
        "Q697,190 700,241Q700,241 700,241Q700,241 700,241Q759,249 799.5,294Q840,339 840,400" +
        "Q840,422 834.5,442Q829,462 818,480Q829,498 834.5,518.5Q840,539 840,560Q840,622 799.5,666.5" +
        "Q759,711 699,719Q694,769 657.5,804.5Q621,840 570,840Q545,840 521.5,830.5Q498,821 480,804" +
        "Q461,821 438,830.5Q415,840 390,840ZM520,250L520,710Q520,731 534.5,745.5Q549,760 570,760" +
        "Q590,760 604.5,744Q619,728 620,708Q599,700 581.5,686.5Q564,673 550,654Q540,640 542.5,624" +
        "Q545,608 559,598Q573,588 589,590.5Q605,593 615,607Q626,623 643,631.5Q660,640 680,640" +
        "Q713,640 736.5,616.5Q760,593 760,560Q760,555 759.5,550Q759,545 757,540Q740,550 720.5,555" +
        "Q701,560 680,560Q663,560 651.5,548.5Q640,537 640,520Q640,503 651.5,491.5Q663,480 680,480" +
        "Q713,480 736.5,456.5Q760,433 760,400Q760,367 736.5,344Q713,321 680,320Q669,338 651.5,351.5" +
        "Q634,365 613,373Q597,379 582,372Q567,365 562,349Q557,333 563.5,318Q570,303 586,298" +
        "Q601,293 610.5,280Q620,267 620,250Q620,229 605.5,214.5Q591,200 570,200Q549,200 534.5,214.5" +
        "Q520,229 520,250ZM440,710L440,250Q440,229 425.5,214.5Q411,200 390,200Q369,200 354.5,214.5" +
        "Q340,229 340,250Q340,266 349,279.5Q358,293 373,298Q389,303 396,318Q403,333 398,349" +
        "Q392,365 377,372Q362,379 346,373Q325,365 307.5,351.5Q290,338 279,320Q247,321 223.5,344.5" +
        "Q200,368 200,400Q200,433 223.5,456.5Q247,480 280,480Q297,480 308.5,491.5Q320,503 320,520" +
        "Q320,537 308.5,548.5Q297,560 280,560Q259,560 239.5,555Q220,550 203,540Q201,545 200.5,550" +
        "Q200,555 200,560Q200,593 223.5,616.5Q247,640 280,640Q300,640 317,631.5Q334,623 345,607" +
        "Q355,593 371,590.5Q387,588 401,598Q415,608 417.5,624Q420,640 410,654Q396,673 378,687" +
        "Q360,701 339,709Q340,729 355,744.5Q370,760 390,760Q411,760 425.5,745.5Q440,731 440,710Z"
}

/**
 * Une icône de [HeyIcons], teintée. [contentDescription] vaut `null` quand le
 * texte voisin dit déjà la même chose.
 */
@Composable
fun HeyIcon(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = HeyTheme.colors.onBackground,
    iconSize: Dp = 24.dp,
) {
    Image(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier.size(iconSize),
        colorFilter = ColorFilter.tint(tint),
    )
}
