package app.heywatchlist.admin

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIconButton
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeySheet
import app.heywatchlist.ui.components.HeySpinner
import app.heywatchlist.ui.components.HeyStatusLine
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.SheetCloser
import app.heywatchlist.ui.components.StatusKind
import app.heywatchlist.ui.components.glassEdge
import app.heywatchlist.ui.components.pressScale
import app.heywatchlist.ui.components.rememberPress
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Carte d'une liste qui défile : teinte translucide et filet du verre, sans
 * flou (`docs/DESIGN.md`, le flou est réservé aux surfaces fixes).
 */
@Composable
fun AdminCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    val press = rememberPress()
    val touch = if (onClick != null) {
        Modifier.clickable(
            interactionSource = press.interaction,
            indication = LocalIndication.current,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(press)
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, glassEdge(colors), shape)
            .then(touch)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Pastille ronde à l'initiale d'un prénom, teinte tirée du prénom. Décorative. */
@Composable
fun InitialAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val hue = (name.hashCode().mod(360)).toFloat()
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.hsv(hue, 0.55f, 0.5f))
            .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        HeyText(
            text = name.trim().take(1).uppercase(),
            style = if (size >= 32.dp) HeyTheme.typography.label else HeyTheme.typography.caption.copy(fontSize = 11.sp),
            color = Color.White,
        )
    }
}

/** Titre d'écran, avec un retour facultatif. */
@Composable
fun AdminHeader(title: String, onBack: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            HeyIconButton(icon = HeyIcons.Back, contentDescription = stringResource(R.string.action_back), onClick = onBack)
        }
        HeyText(
            text = title,
            style = if (onBack == null) HeyTheme.typography.display else HeyTheme.typography.headline,
            modifier = Modifier.weight(1f).semantics { heading() },
            maxLines = 2,
        )
    }
}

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

/** Message d'échec, en rouge avec son icône. */
@Composable
fun FailureText(failure: AdminFailure, modifier: Modifier = Modifier) {
    HeyStatusLine(text = stringResource(failure.messageRes), kind = StatusKind.Failure, modifier = modifier)
}

/** Échec d'une lecture, avec « Réessayer ». */
@Composable
fun FailurePanel(failure: AdminFailure, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    AdminCard(modifier = modifier) {
        FailureText(failure)
        HeyButton(
            text = stringResource(R.string.action_retry),
            onClick = onRetry,
            kind = HeyButtonKind.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Texte discret au centre d'une liste vide. */
@Composable
fun EmptyText(text: String, modifier: Modifier = Modifier) {
    HeyText(text = text, color = HeyTheme.colors.onBackgroundMuted, modifier = modifier.padding(24.dp))
}

/** Chargement en cours, avec sa description lue par les lecteurs d'écran. */
@Composable
fun LoadingRow(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeySpinner(description = text)
        HeyText(text = text, color = HeyTheme.colors.onBackgroundMuted)
    }
}

/** Confirmation ou petite saisie, dans une feuille qui monte du bas ([HeySheet]). */
@Composable
fun AdminDialog(
    title: String,
    onDismiss: () -> Unit,
    body: String? = null,
    content: @Composable ColumnScope.(SheetCloser) -> Unit,
) {
    HeySheet(title = title, onDismiss = onDismiss, body = body, content = content)
}

/** Deux boutons côte à côte, de même largeur. */
@Composable
fun ButtonRow(content: @Composable (Modifier) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        content(Modifier.weight(1f))
    }
}
