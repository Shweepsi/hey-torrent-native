package app.heywatchlist.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.heywatchlist.R
import app.heywatchlist.ui.theme.BrandFont
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Le libellé « IA » : deux lettres en police de la marque, dans la couleur
 * principale. Il remplace toute icône d'IA (choix du propriétaire, 02/12/2026).
 * Muet pour le lecteur d'écran : l'élément qui le porte dit ce qu'il fait.
 */
@Composable
fun AiMark(modifier: Modifier = Modifier, size: TextUnit = 16.sp, color: Color = HeyTheme.colors.primary) {
    HeyText(
        text = stringResource(R.string.ai_mark),
        modifier = modifier.clearAndSetSemantics {},
        style = HeyTheme.typography.label.copy(fontFamily = BrandFont, fontSize = size, letterSpacing = 0.02.em),
        color = color,
        maxLines = 1,
    )
}

/**
 * Bouton rond en verre, cible de 48 dp, qui lance la recherche avec l'IA.
 * [breathing] : l'IA répond, le libellé s'éclaircit et se rallume.
 */
@Composable
fun AiButton(contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, breathing: Boolean = false) {
    val press = rememberPress()
    GlassSurface(
        // Le découpage précède le toucher : le retour visuel suit le rond, pas le carré.
        modifier = modifier
            .pressScale(press)
            .size(48.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                interactionSource = press.interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = CircleShape,
    ) {
        AiMark(modifier = Modifier.align(Alignment.Center).breathing(breathing))
    }
}
