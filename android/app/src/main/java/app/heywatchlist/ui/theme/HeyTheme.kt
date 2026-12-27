package app.heywatchlist.ui.theme

import android.content.res.Configuration
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.heywatchlist.ui.components.PressVeil
import app.heywatchlist.ui.components.rememberAnimationsEnabled

/**
 * Jetons de couleur d'HeyWatchlist. Le thème sombre est la référence ; le
 * thème clair en est la déclinaison, avec les mêmes rôles.
 */
@Immutable
class HeyColors(
    /** Accent des textes, icônes et liens. */
    val primary: Color,
    /**
     * Aplat des boutons et pastilles accentués : plus profond que [primary],
     * pour que le texte blanc posé dessus garde au moins 4,5:1.
     */
    val primaryFill: Color,
    /** Bas du dégradé de [primaryFill]. */
    val primaryFillEnd: Color,
    /** Texte posé sur [primaryFill]. */
    val onPrimary: Color,
    val background: Color,
    val onBackground: Color,
    /** Texte secondaire : libellés, sous-titres. */
    val onBackgroundMuted: Color,
    /** Teinte du verre dépoli, posée sur le flou. */
    val glassFill: Color,
    /** Verre sans flou (repli) : plus opaque, pour garder le texte lisible. */
    val glassFillFallback: Color,
    val glassBorder: Color,
    /**
     * Teinte des barres flottantes (haut et onglets) posée sur le flou du
     * contenu qui défile dessous : plus couvrante que [glassFill], pour que le
     * texte reste lisible au-dessus d'une affiche claire comme sombre.
     */
    val chromeFill: Color,
    val error: Color,
    /** Seconde couleur des halos décoratifs du fond. */
    val accent: Color,
    /** Reflet du haut d'une surface en verre (le filet s'éclaircit vers le haut). */
    val glassHighlight: Color,
    /** État « disponible ». */
    val success: Color,
    /** État « en cours ». */
    val warning: Color,
)

private val DarkColors = HeyColors(
    primary = Color(0xFF4F9CF7),
    primaryFill = Color(0xFF2E74DB),
    primaryFillEnd = Color(0xFF2462C8),
    onPrimary = Color.White,
    background = Color(0xFF0C0C0F),
    onBackground = Color(0xFFF5F5F8),
    onBackgroundMuted = Color(0xFFF5F5F8).copy(alpha = 0.72f),
    glassFill = Color.White.copy(alpha = 0.09f),
    glassFillFallback = Color(0xFF1B1B22).copy(alpha = 0.88f),
    glassBorder = Color.White.copy(alpha = 0.2f),
    chromeFill = Color(0xFF101015).copy(alpha = 0.68f),
    error = Color(0xFFFF8A80),
    accent = Color(0xFF7C5CFF),
    glassHighlight = Color.White.copy(alpha = 0.42f),
    success = Color(0xFF5FD49A),
    warning = Color(0xFFF2B65A),
)

private val LightColors = HeyColors(
    primary = Color(0xFF1A66CC),
    primaryFill = Color(0xFF1A66CC),
    primaryFillEnd = Color(0xFF1757B0),
    onPrimary = Color.White,
    background = Color(0xFFF3F5FA),
    onBackground = Color(0xFF121317),
    onBackgroundMuted = Color(0xFF121317).copy(alpha = 0.68f),
    glassFill = Color.White.copy(alpha = 0.55f),
    glassFillFallback = Color.White.copy(alpha = 0.92f),
    glassBorder = Color(0xFF121317).copy(alpha = 0.12f),
    chromeFill = Color(0xFFF7F8FC).copy(alpha = 0.76f),
    error = Color(0xFFB3261E),
    accent = Color(0xFFB9A8FF),
    glassHighlight = Color.White.copy(alpha = 0.95f),
    success = Color(0xFF12703F),
    warning = Color(0xFF8A5300),
)

/** Typographie : sans-serif système, titres larges et nets. */
@Immutable
class HeyTypography(
    val display: TextStyle,
    /** Titre d'une fiche ou d'un grand encart. */
    val headline: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    /** Légende sous une affiche, mentions secondaires. */
    val caption: TextStyle,
)

private val DefaultTypography = HeyTypography(
    display = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp,
    ),
    headline = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
    ),
    title = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    label = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    caption = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 17.sp,
    ),
)

/** Formes très arrondies. */
@Immutable
class HeyShapes(
    val card: RoundedCornerShape,
    val button: RoundedCornerShape,
    /** Barre d'onglets flottante et pastilles : bords entièrement arrondis. */
    val pill: RoundedCornerShape,
    /** Affiches et vignettes. */
    val poster: RoundedCornerShape,
)

/** Rayon des cartes : base des formes concentriques ([concentric]). */
val CardRadius = 28.dp

/**
 * Forme d'un élément posé dans un parent arrondi à [padding] de son bord :
 * rayon du parent moins la marge, pour que l'écart reste égal dans les coins
 * (choix du propriétaire, v0.28.1).
 */
fun concentric(parentRadius: Dp, padding: Dp): RoundedCornerShape =
    RoundedCornerShape(concentricRadius(parentRadius, padding))

/** Rayon de [concentric], pour une forme dont seuls certains coins touchent le parent. */
fun concentricRadius(parentRadius: Dp, padding: Dp): Dp = (parentRadius - padding).coerceAtLeast(0.dp)

private val DefaultShapes = HeyShapes(
    card = RoundedCornerShape(CardRadius),
    button = RoundedCornerShape(20.dp),
    pill = RoundedCornerShape(percent = 50),
    poster = RoundedCornerShape(16.dp),
)

// Valeurs par défaut sûres : un composable hors de HeyTheme reste affichable.
private val LocalHeyColors = staticCompositionLocalOf { DarkColors }
private val LocalHeyTypography = staticCompositionLocalOf { DefaultTypography }
private val LocalHeyShapes = staticCompositionLocalOf { DefaultShapes }

private const val PRESS_VEIL_ALPHA = 0.08f

/** Accès aux jetons du thème courant : `HeyTheme.colors.primary`, etc. */
object HeyTheme {
    val colors: HeyColors
        @Composable @ReadOnlyComposable
        get() = LocalHeyColors.current

    val typography: HeyTypography
        @Composable @ReadOnlyComposable
        get() = LocalHeyTypography.current

    val shapes: HeyShapes
        @Composable @ReadOnlyComposable
        get() = LocalHeyShapes.current
}

/** Thème sombre du téléphone (`isNightModeActive` n'existe que depuis Android 11). */
val Configuration.isNight: Boolean
    get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/**
 * Barres système transparentes (bord à bord), icônes accordées au thème
 * [dark]. Un style explicite, et non automatique, coupe aussi le voile
 * qu'Android pose sous la barre à trois boutons.
 */
fun transparentBars(dark: Boolean): SystemBarStyle {
    val clear = android.graphics.Color.TRANSPARENT
    return if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
}

/** Thème d'HeyWatchlist, sombre ou clair selon le réglage du système. */
@Composable
fun HeyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val animations = rememberAnimationsEnabled()
    // Appui : le voile léger des boutons (8 %) partout, au lieu du voile noir de Compose.
    val press = remember(colors, animations) { PressVeil(colors.onBackground.copy(alpha = PRESS_VEIL_ALPHA), animations) }
    CompositionLocalProvider(
        LocalHeyColors provides colors,
        LocalHeyTypography provides DefaultTypography,
        LocalHeyShapes provides DefaultShapes,
        LocalIndication provides press,
        content = content,
    )
}
