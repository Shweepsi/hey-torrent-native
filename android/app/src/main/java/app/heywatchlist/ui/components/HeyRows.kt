package app.heywatchlist.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.heywatchlist.ui.theme.HeyTheme

/** Groupe de lignes sur une même surface de verre (sans flou : la liste défile). */
@Composable
fun HeyRowGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, glassEdge(colors), shape)
            .padding(vertical = 4.dp),
    ) { content() }
}

/** Filet entre deux lignes, aligné sur leur texte : [start] vaut la place de la pastille. */
@Composable
fun HeyRowDivider(start: Dp = 66.dp) {
    Box(
        modifier = Modifier
            .padding(start = start)
            .fillMaxWidth()
            .height(1.dp)
            .background(HeyTheme.colors.glassBorder),
    )
}

/**
 * Une ligne : pastille, nom, détail, état ; toute la ligne se touche si
 * [onClick] est donné. [modifier] précède la marge (une bascule, par exemple).
 */
@Composable
fun HeyRow(
    title: String,
    subtitle: String?,
    badge: @Composable () -> Unit,
    status: @Composable () -> Unit,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    titleColor: Color = HeyTheme.colors.onBackground,
    subtitleLines: Int = 1,
) {
    val touch = if (onClick != null) {
        Modifier.clickable(
            enabled = enabled,
            indication = LocalIndication.current,
            interactionSource = null,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(touch)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        badge()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            HeyText(text = title, style = HeyTheme.typography.label, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                HeyText(
                    text = it,
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                    maxLines = subtitleLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        status()
    }
}

/** Ligne simple, un texte seul ; [chevron] : elle ouvre autre chose. */
@Composable
fun HeyTextRow(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    chevron: Boolean = true,
    color: Color = HeyTheme.colors.onBackground,
    style: TextStyle = HeyTheme.typography.label,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(
                enabled = enabled,
                indication = LocalIndication.current,
                interactionSource = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = TextRowPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeyText(
            text = text,
            style = style,
            color = if (enabled) color else HeyTheme.colors.onBackgroundMuted,
            modifier = Modifier.weight(1f),
        )
        if (chevron) RowChevron()
    }
}

/** Marge d'une [HeyTextRow], pour aligner son filet. */
val TextRowPadding = 18.dp

/** Chevron d'une ligne qui ouvre un autre écran ou une liste ; [expanded] : vers le bas. */
@Composable
fun RowChevron(expanded: Boolean = false) {
    HeyIcon(
        icon = HeyIcons.ChevronDown,
        contentDescription = null,
        tint = HeyTheme.colors.onBackgroundMuted,
        iconSize = 16.dp,
        modifier = Modifier.rotate(if (expanded) 0f else -90f),
    )
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color = HeyTheme.colors.primary) {
    BadgeTile(tint) { HeyIcon(icon = icon, contentDescription = null, tint = tint, iconSize = 20.dp) }
}

/** La pastille de l'assistant : le libellé « IA » à la place d'une icône. */
@Composable
fun AiBadge() {
    BadgeTile(HeyTheme.colors.primary) { AiMark(size = 15.sp) }
}

@Composable
private fun BadgeTile(tint: Color, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
