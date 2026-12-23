package app.heywatchlist.ui.watchlist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.heywatchlist.R
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.SeasonSummary
import app.heywatchlist.core.Title
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeySheet
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Zone d'actions de la fiche : deux bascules côte à côte, « Vu » à gauche et
 * « Watchlist » à droite (comme `WatchlistSection` d'iOS). L'état de la
 * demande se lit dans la pastille sous le titre ([DetailStatePill]) ; la
 * bande-annonce et « Regarder sur Plex » sont dans « Où regarder ».
 *
 * Trois états, une bascule allumée au plus : rien, à voir (« Watchlist ») ou
 * vu (« Vu »). « Watchlist » ajoute (en mode Plex : demande ; une série ouvre
 * le choix des saisons, animé), remet à voir un titre vu, et, allumée, propose
 * de retirer après confirmation. « Vu » range le titre dans les « Déjà vus »
 * (une demande qui attend, après confirmation, car elle est retirée) ; allumé,
 * il retire la marque, sans question. Un appui pendant un envoi ([busy]) est
 * ignoré : les bascules ne grisent pas, elles ne clignotent donc pas.
 *
 * [seasons] : saisons de la fiche, `null` tant qu'elle se charge (le choix des
 * saisons attend).
 */
@Composable
fun WatchlistPanel(
    title: Title,
    entry: WatchlistEntry?,
    seasons: List<SeasonSummary>?,
    busy: Boolean,
    onAdd: (seasons: List<Int>?) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onSetWatched: (watched: Boolean) -> Unit = {},
    onMarkSeasonsSeen: () -> Unit = {},
) {
    WatchlistHaptics(inList = entry != null)
    var picking by rememberSaveable(title.key) { mutableStateOf(false) }
    var confirming by rememberSaveable(title.key) { mutableStateOf<Confirm?>(null) }
    val isSeries = title.kind == MediaKind.Tv
    val watched = entry?.watched == true
    // À voir : dans la watchlist et pas encore vu.
    val inList = entry != null && !watched
    val choices = seasons.orEmpty().distinctBy { it.number }
    val showPicker = picking && isSeries && choices.isNotEmpty()
    val animations = rememberAnimationsEnabled()
    // Le choix des saisons s'ouvre (et se referme) en glissant : fondu et hauteur animée.
    AnimatedContent(
        targetState = showPicker,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = { panelTransition(animations) },
        label = "watchlist-panel",
    ) { picker ->
        if (picker) {
            SeasonPicker(
                seasons = choices,
                initial = entry?.seasons,
                busy = busy,
                onSubmit = { chosen ->
                    picking = false
                    onAdd(chosen)
                },
                onCancel = { picking = false },
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WatchedToggle(
                        watched = watched,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            when {
                                busy -> Unit
                                // Le titre n'était plus « à voir » : il quitte la watchlist.
                                watched -> onRemove()
                                // Des saisons à voir, la suite attendue : elle reste demandée.
                                entry?.hasSeasonsToSee == true -> onMarkSeasonsSeen()
                                entry?.requestPending == true -> confirming = Confirm.WatchPending
                                else -> onSetWatched(true)
                            }
                        },
                    )
                    WatchlistToggle(
                        inList = inList,
                        enabled = !(entry == null && isSeries && seasons == null),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            when {
                                busy -> Unit
                                inList -> confirming = Confirm.Remove
                                // Vu, mais d'autres saisons existent : on choisit la suite.
                                watched && entry.lacksSeasonOf(choices) -> picking = true
                                // Vu, puis à revoir : remis à voir (en mode Plex, la demande revient).
                                watched -> onSetWatched(false)
                                // Une série sans saison connue s'ajoute sans choix : le serveur prend toutes ses saisons.
                                isSeries && choices.isNotEmpty() -> picking = true
                                else -> onAdd(null)
                            }
                        },
                    )
                }
                if (inList && isSeries) {
                    // « Modifier les saisons » garde sa place pendant le chargement ; il agit une fois les saisons lues.
                    HeyButton(
                        text = stringResource(R.string.watchlist_edit_seasons),
                        kind = HeyButtonKind.Link,
                        enabled = choices.isNotEmpty(),
                        onClick = { if (!busy) picking = true },
                    )
                }
            }
        }
    }
    confirming?.let { asked ->
        ConfirmSheet(
            confirm = asked,
            hasRequest = entry?.state != null,
            onConfirm = {
                when (asked) {
                    Confirm.Remove -> onRemove()
                    Confirm.WatchPending -> onSetWatched(true)
                }
            },
            onDismiss = { confirming = null },
        )
    }
}

/** « Vu » : verre neutre, puis vert allumé une fois le titre vu. */
@Composable
private fun WatchedToggle(watched: Boolean, modifier: Modifier, onClick: () -> Unit) {
    HeyButton(
        text = stringResource(R.string.watchlist_toggle_watched),
        icon = HeyIcons.Eye,
        kind = HeyButtonKind.Secondary,
        tint = if (watched) HeyTheme.colors.success else null,
        compact = true,
        modifier = modifier.semantics { selected = watched },
        onClick = onClick,
    )
}

/** « Watchlist » : bouton principal tant que le titre n'y est pas, puis allumé (bleu). */
@Composable
private fun WatchlistToggle(inList: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    HeyButton(
        text = stringResource(R.string.watchlist_toggle_watchlist),
        icon = if (inList) HeyIcons.BookmarkFilled else HeyIcons.Plus,
        kind = if (inList) HeyButtonKind.Secondary else HeyButtonKind.Primary,
        tint = if (inList) HeyTheme.colors.primary else null,
        enabled = enabled,
        compact = true,
        modifier = modifier.semantics { selected = inList },
        onClick = onClick,
    )
}

/** Ce qui se confirme avant de perdre quelque chose. */
internal enum class Confirm {
    /** Éteindre « Watchlist » : retire le titre (et sa demande, en mode Plex). */
    Remove,

    /** Allumer « Vu » sur une demande qui attend : la retire. */
    WatchPending,
}

/**
 * Confirmation en feuille du bas, seulement quand on perd quelque chose :
 * retirer un titre, ou marquer vu une demande qui attend. [hasRequest] : le
 * titre porte une demande (mode Plex).
 */
@Composable
internal fun ConfirmSheet(
    confirm: Confirm,
    hasRequest: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val heading: Int
    val body: Int?
    val action: Int
    when {
        confirm == Confirm.WatchPending -> {
            heading = R.string.watchlist_watch_pending_title
            body = R.string.watchlist_watch_pending_message
            action = R.string.watchlist_mark_watched
        }
        hasRequest -> {
            heading = R.string.watchlist_remove_request_title
            body = R.string.watchlist_remove_request_message
            action = R.string.watchlist_remove_request_action
        }
        else -> {
            heading = R.string.watchlist_remove_confirm_title
            body = null
            action = R.string.watchlist_remove
        }
    }
    HeySheet(title = stringResource(heading), body = body?.let { stringResource(it) }, onDismiss = onDismiss) { sheet ->
        HeyButton(
            text = stringResource(action),
            kind = if (confirm == Confirm.Remove) HeyButtonKind.Danger else HeyButtonKind.Primary,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                onConfirm()
                sheet.close()
            },
        )
        HeyButton(
            text = stringResource(R.string.poster_menu_cancel),
            kind = HeyButtonKind.Link,
            modifier = Modifier.fillMaxWidth(),
            onClick = { sheet.close() },
        )
    }
}

/** Fondu enchaîné court et hauteur animée ; rien sans les animations du système. */
private fun panelTransition(animations: Boolean): ContentTransform {
    if (!animations) return EnterTransition.None togetherWith ExitTransition.None
    return ContentTransform(
        targetContentEnter = fadeIn(tween(PANEL_FADE_IN_MILLIS, delayMillis = PANEL_FADE_OUT_MILLIS)) +
            expandVertically(tween(PANEL_SIZE_MILLIS)),
        initialContentExit = fadeOut(tween(PANEL_FADE_OUT_MILLIS)),
        sizeTransform = SizeTransform(clip = false) { _, _ -> tween(PANEL_SIZE_MILLIS, easing = FastOutSlowInEasing) },
    )
}

private const val PANEL_FADE_OUT_MILLIS = 90
private const val PANEL_FADE_IN_MILLIS = 210
private const val PANEL_SIZE_MILLIS = 300

/**
 * Choix des saisons : une case par saison, et « Tout cocher » / « Tout
 * décocher » en tête. Seules les saisons cochées comptent : une nouvelle
 * saison ne s'ajoute jamais seule. [initial] : saisons déjà choisies (`null` :
 * première demande, ou ancienne « série entière » pas encore figée, tout
 * coché).
 */
@Composable
private fun SeasonPicker(
    seasons: List<SeasonSummary>,
    initial: List<Int>?,
    busy: Boolean,
    onSubmit: (List<Int>) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    val numbers = seasons.map { it.number }
    var chosen by rememberSaveable { mutableStateOf(initialSeasons(initial, numbers).toList()) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, colors.glassBorder, shape)
            .padding(vertical = 8.dp),
    ) {
        HeyText(
            text = stringResource(R.string.watchlist_choose_seasons),
            style = HeyTheme.typography.title,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        HeyButton(
            text = stringResource(
                if (allChosen(chosen.toSet(), numbers)) R.string.watchlist_select_none else R.string.watchlist_select_all,
            ),
            kind = HeyButtonKind.Link,
            modifier = Modifier.padding(horizontal = 4.dp),
            onClick = { chosen = toggleAll(chosen.toSet(), numbers).toList() },
        )
        seasons.forEach { season ->
            val label = season.name.ifBlank { stringResource(R.string.detail_season_default, season.number) }
            ChoiceRow(
                label = label,
                checked = season.number in chosen,
                onToggle = {
                    chosen = if (season.number in chosen) chosen - season.number else chosen + season.number
                },
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeyButton(
                text = stringResource(R.string.watchlist_seasons_submit),
                enabled = !busy && chosen.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onSubmit(chosen.sorted()) },
            )
            HeyButton(
                text = stringResource(R.string.watchlist_seasons_cancel),
                kind = HeyButtonKind.Secondary,
                modifier = Modifier.fillMaxWidth(),
                onClick = onCancel,
            )
        }
    }
}

/** Ligne à cocher, cible d'au moins 48 dp. */
@Composable
private fun ChoiceRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    val colors = HeyTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(HeyTheme.shapes.button)
                .background(if (checked) colors.primary else colors.glassFill)
                .border(1.dp, if (checked) colors.primary else colors.glassBorder, HeyTheme.shapes.button),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) HeyIcon(icon = HeyIcons.Check, contentDescription = null, tint = colors.onPrimary, iconSize = 16.dp)
        }
        HeyText(text = label, modifier = Modifier.weight(1f))
    }
}

/**
 * Retour haptique d'Android quand le titre entre dans la watchlist (confirmation)
 * ou en sort (léger) ; rien à l'ouverture de la fiche.
 */
@Composable
private fun WatchlistHaptics(inList: Boolean) {
    val haptics = LocalHapticFeedback.current
    var known by remember { mutableStateOf(inList) }
    LaunchedEffect(inList) {
        if (inList != known) {
            haptics.performHapticFeedback(if (inList) HapticFeedbackType.Confirm else HapticFeedbackType.ContextClick)
            known = inList
        }
    }
}
