package app.heywatchlist.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.heywatchlist.R
import app.heywatchlist.core.MediaKind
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
    val shortcut = LocalPosterShortcuts.current?.shortcutFor(title)
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .pressScale(press)
            // Pas de découpe arrondie sur toute la carte : ses coins rognaient la légende
            // sous l'affiche. L'enfoncement suffit comme retour au toucher.
            // Appui long (avec vibration) : raccourci de la watchlist, s'il y en a un.
            .combinedClickable(
                interactionSource = press.interaction,
                indication = null,
                role = Role.Button,
                onLongClickLabel = shortcut?.let { stringResource(it.label) },
                onLongClick = shortcut?.let { { menuOpen = true } },
                onClick = onClick,
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            HeyPoster(
                url = title.posterUrl,
                modifier = Modifier.fillMaxWidth().aspectRatio(POSTER_ASPECT_RATIO),
            )
            PosterBadges(title, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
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
    if (menuOpen && shortcut != null) {
        PosterShortcutSheet(title = title, shortcut = shortcut, onDismiss = { menuOpen = false })
    }
}

private val LegendGap = 2.dp

// Pastilles des affiches : marge de côté et écart entre l'icône et le texte.
private val BadgePadding = 7.dp
private val BadgeGap = 4.dp

/** Raccourci de l'appui long sur une affiche. */
enum class PosterShortcut(@StringRes val label: Int) {
    Add(R.string.watchlist_add),
    Remove(R.string.watchlist_remove_long),
}

/**
 * Raccourcis de la watchlist depuis une affiche, fournis par l'écran
 * principal : retirer un titre déjà demandé, ou ajouter un film pas encore sur
 * Plex. Une série se demande depuis sa fiche (choix des saisons).
 */
class PosterShortcuts(
    private val inWatchlist: Set<String>,
    val onAdd: (Title) -> Unit,
    val onRemove: (Title) -> Unit,
) {
    fun shortcutFor(title: Title): PosterShortcut? = when {
        title.key in inWatchlist -> PosterShortcut.Remove
        title.kind == MediaKind.Movie && !title.onPlex -> PosterShortcut.Add
        else -> null
    }
}

/** Absents (aperçus, captures), l'appui long ne fait rien. */
val LocalPosterShortcuts = compositionLocalOf<PosterShortcuts?> { null }

/**
 * Menu de l'appui long : feuille du bas, à portée du pouce, avec le nom du
 * titre et son raccourci.
 */
@Composable
private fun PosterShortcutSheet(title: Title, shortcut: PosterShortcut, onDismiss: () -> Unit) {
    val shortcuts = LocalPosterShortcuts.current ?: return
    HeySheet(title = title.title, onDismiss = onDismiss) { sheet ->
        HeyButton(
            text = stringResource(shortcut.label),
            onClick = {
                when (shortcut) {
                    PosterShortcut.Add -> shortcuts.onAdd(title)
                    PosterShortcut.Remove -> shortcuts.onRemove(title)
                }
                sheet.close()
            },
            kind = if (shortcut == PosterShortcut.Add) HeyButtonKind.Primary else HeyButtonKind.Danger,
            icon = if (shortcut == PosterShortcut.Add) HeyIcons.Plus else null,
            modifier = Modifier.fillMaxWidth(),
        )
        HeyButton(
            text = stringResource(R.string.poster_menu_cancel),
            onClick = { sheet.close() },
            kind = HeyButtonKind.Link,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Clés ([Title.key]) des titres demandés par la personne et pas encore
 * disponibles (demandés ou en cours) : leur affiche porte « Demandé ».
 * Fournies par l'écran principal, d'après la watchlist. Jamais les demandes
 * des autres : les voir dissuaderait d'ajouter le titre, et donc d'être
 * prévenu de son arrivée.
 */
val LocalWaitingTitles = compositionLocalOf { emptySet<String>() }

/**
 * Titres de la watchlist de la personne, par clé ([Title.key]) : [seen] déjà
 * vus (pastille « Vu », tous les comptes), [saved] à voir dans sa watchlist
 * personnelle (petit marque-page ; compte libre seulement, car en mode Plex
 * « Sur Plex » et « Demandé » parlent). Fournies par l'écran principal.
 */
data class PosterMarks(val seen: Set<String> = emptySet(), val saved: Set<String> = emptySet())

val LocalPosterMarks = compositionLocalOf { PosterMarks() }

/** Les titres que la personne n'a pas marqués « Vu » : Découvrir cache les vus, la recherche les garde. */
fun List<Title>.unseen(marks: PosterMarks): List<Title> =
    if (marks.seen.isEmpty()) this else filter { it.key !in marks.seen }

/**
 * La pastille de l'affiche de [title], une seule : « Vu » d'abord (la personne
 * l'a dit), puis « Sur Plex », « Demandé », enfin le marque-page d'un
 * compte libre.
 */
@Composable
fun PosterBadges(title: Title, modifier: Modifier = Modifier) {
    val marks = LocalPosterMarks.current
    when {
        title.key in marks.seen -> SeenBadge(modifier)
        title.onPlex -> OnPlexBadge(modifier)
        title.key in LocalWaitingTitles.current -> WaitingBadge(modifier)
        title.key in marks.saved -> SavedMark(modifier)
    }
}

/**
 * Marque discrète sur l'affiche du titre [key], pour une vignette de liste :
 * « Vu » (icône seule si [compact], la vignette étant trop étroite pour le
 * mot) s'il est déjà vu, un marque-page s'il est dans la watchlist
 * personnelle d'un compte libre, rien sinon.
 */
@Composable
fun PosterMark(key: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val marks = LocalPosterMarks.current
    when {
        key in marks.seen -> if (compact) SeenMark(modifier) else SeenBadge(modifier)
        key in marks.saved -> SavedMark(modifier)
    }
}

/** Pastille « Vu », même style que « Sur Plex » : titre déjà vu d'un compte libre. */
@Composable
fun SeenBadge(modifier: Modifier = Modifier) {
    PosterBadge(icon = HeyIcons.Eye, text = stringResource(R.string.badge_seen), modifier = modifier)
}

/** « Vu » en icône seule, pour une petite vignette. */
@Composable
fun SeenMark(modifier: Modifier = Modifier) {
    PosterDot(icon = HeyIcons.Eye, description = stringResource(R.string.badge_seen), modifier = modifier)
}

/** Marque-page : le titre est dans la watchlist de ce compte libre. Discret, sans texte. */
@Composable
fun SavedMark(modifier: Modifier = Modifier) {
    PosterDot(icon = HeyIcons.BookmarkFilled, description = stringResource(R.string.watchlist_in_list), modifier = modifier)
}

@Composable
private fun PosterDot(icon: ImageVector, description: String, modifier: Modifier) {
    Box(
        modifier = modifier.size(22.dp).clip(CircleShape).background(ScrimColor),
        contentAlignment = Alignment.Center,
    ) {
        HeyIcon(icon = icon, contentDescription = description, tint = OnScrim, iconSize = 12.dp)
    }
}

/**
 * Pastille « Sur Plex » posée sur une affiche : fond sombre opaque, jamais de
 * texte à même l'image, et sans flou (elle se répète dans des listes).
 */
@Composable
fun OnPlexBadge(modifier: Modifier = Modifier) {
    // Le triangle n'occupe que le milieu de sa grille (8 à 19 sur 24) : 2 dp de moins avant lui
    // et 3 dp de moins après, il s'aligne sur l'horloge et l'œil des autres pastilles.
    PosterBadge(
        icon = HeyIcons.Play,
        text = stringResource(R.string.badge_on_plex),
        modifier = modifier,
        start = BadgePadding - 2.dp,
        gap = BadgeGap - 3.dp,
    )
}

/** Pastille « Demandé », même style que « Sur Plex » : titre demandé, pas encore disponible. */
@Composable
fun WaitingBadge(modifier: Modifier = Modifier) {
    PosterBadge(icon = HeyIcons.Clock, text = stringResource(R.string.badge_waiting), modifier = modifier)
}

@Composable
private fun PosterBadge(
    icon: ImageVector,
    text: String,
    modifier: Modifier,
    start: Dp = BadgePadding,
    gap: Dp = BadgeGap,
) {
    Row(
        modifier = modifier
            .clip(HeyTheme.shapes.pill)
            .background(ScrimColor)
            .padding(start = start, end = BadgePadding, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        HeyIcon(icon = icon, contentDescription = null, tint = OnScrim, iconSize = 12.dp)
        HeyText(text = text, style = HeyTheme.typography.caption, color = OnScrim, maxLines = 1)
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
