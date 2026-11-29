package app.heywatchlist.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.heywatchlist.R
import app.heywatchlist.core.Title
import app.heywatchlist.ui.theme.HeyTheme

/** Rapport largeur/hauteur d'une affiche. */
const val POSTER_ASPECT_RATIO = 2f / 3f

/**
 * Affiche d'un titre avec son nom en dessous (jamais sur l'affiche). La largeur
 * vient de l'appelant. [caption] : année, date de sortie…
 */
@Composable
fun TitleCard(title: Title, onClick: () -> Unit, modifier: Modifier = Modifier, caption: String? = null) {
    val press = rememberPress()
    Column(
        modifier = modifier
            .pressScale(press)
            // Pas de découpe arrondie sur toute la carte : ses coins rognaient la légende
            // sous l'affiche. L'enfoncement suffit comme retour au toucher.
            .clickable(interactionSource = press.interaction, indication = null, role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            HeyPoster(
                url = title.posterUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(POSTER_ASPECT_RATIO)
                    .border(1.dp, HeyTheme.colors.glassBorder, HeyTheme.shapes.poster),
            )
            if (title.onPlex) OnPlexBadge(modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
        }
        // Légende de hauteur fixe (deux lignes de titre et une de légende) : dans une rangée qui
        // défile, une carte à titre court puis une à deux lignes feraient sinon sauter la rangée.
        // L'année suit le titre ; la place libre reste en bas, pas entre les deux.
        val line = with(LocalDensity.current) { HeyTheme.typography.caption.lineHeight.toDp() }
        Column(
            modifier = Modifier.height(line * 3 + LegendGap),
            verticalArrangement = Arrangement.spacedBy(LegendGap),
        ) {
            HeyText(
                text = title.title,
                style = HeyTheme.typography.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            caption?.let {
                HeyText(
                    text = it,
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val LegendGap = 2.dp

/**
 * Pastille « Sur Plex » posée sur une affiche : fond sombre opaque, jamais de
 * texte à même l'image, et sans flou (elle se répète dans des listes).
 */
@Composable
fun OnPlexBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(HeyTheme.shapes.pill)
            .background(ScrimColor)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        HeyIcon(icon = HeyIcons.Check, contentDescription = null, tint = OnScrim, iconSize = 12.dp)
        HeyText(text = stringResource(R.string.badge_on_plex), style = HeyTheme.typography.caption, color = OnScrim, maxLines = 1)
    }
}

/** Squelette d'une [TitleCard]. */
@Composable
fun TitleCardSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Skeleton(modifier = Modifier.fillMaxWidth().aspectRatio(POSTER_ASPECT_RATIO))
        // Même hauteur que la légende d'une carte : rien ne saute quand les titres arrivent.
        val line = with(LocalDensity.current) { HeyTheme.typography.caption.lineHeight.toDp() }
        Column(
            modifier = Modifier.height(line * 3 + LegendGap),
            verticalArrangement = Arrangement.spacedBy(LegendGap),
        ) {
            Skeleton(modifier = Modifier.fillMaxWidth(0.8f).height(12.dp), shape = HeyTheme.shapes.button)
            Skeleton(modifier = Modifier.fillMaxWidth(0.5f).height(12.dp), shape = HeyTheme.shapes.button)
        }
    }
}
