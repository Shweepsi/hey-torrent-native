package app.heywatchlist.ui.watchlist

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.heywatchlist.R
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.PlexLinks
import app.heywatchlist.core.SeasonSummary
import app.heywatchlist.core.Title
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.Skeleton
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Ajout à la watchlist sur la fiche : un bouton tant que le titre n'y est pas,
 * puis l'état de la demande. Un film déjà sur Plex affiche « Disponible sur
 * Plex » à la place du bouton. Une série se demande entière ou par saisons.
 *
 * [seasons] : saisons de la fiche, `null` tant qu'elle se charge (le choix des
 * saisons attend). [busy] : un changement part. [trailer] : bouton de
 * bande-annonce (`compact` : moitié de rangée), posé à gauche de l'ajout, ou
 * en pleine largeur sous l'état de la demande une fois le titre dans la
 * watchlist. [plexLink] : liens « Ouvrir dans Plex » d'un titre présent sur
 * Plex ; le bouton remplace l'encart « Disponible sur Plex » et se place à
 * droite de la bande-annonce. Le passage au choix des saisons (et le retour)
 * est animé. Compte libre ([plexMode] faux) : « Marquer comme vu » sous l'ajout
 * ([onSetWatched]) ; un titre vu passe dans les « Déjà vus », et se remet à voir.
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
    trailer: (@Composable (compact: Boolean, modifier: Modifier) -> Unit)? = null,
    plexLink: PlexLinks? = null,
    loading: Boolean = false,
    plexMode: Boolean = false,
    onSetWatched: (watched: Boolean) -> Unit = {},
) {
    WatchlistHaptics(inList = entry != null)
    if (loading) {
        LoadingPanel(title, entry, busy, onRemove, plexMode, modifier)
        return
    }
    var picking by rememberSaveable(title.key) { mutableStateOf(false) }
    val isSeries = title.kind == MediaKind.Tv
    val choices = seasons.orEmpty().distinctBy { it.number }
    val showPicker = picking && isSeries && choices.isNotEmpty()
    // Un film déjà sur Plex ne se demande pas. Une série, si : elle y est dès son premier épisode.
    val alreadyOnPlex = entry == null && title.onPlex && !isSeries
    val mode = when {
        showPicker -> PanelMode.Picker
        alreadyOnPlex -> PanelMode.OnPlex
        entry == null -> PanelMode.Add
        else -> PanelMode.InList(entry)
    }
    val animations = rememberAnimationsEnabled()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Le choix des saisons s'ouvre (et se referme) en glissant : fondu et hauteur animée.
        AnimatedContent(
            targetState = mode,
            contentKey = { it::class },
            transitionSpec = { panelTransition(animations) },
            label = "watchlist-panel",
        ) { shown ->
            when (shown) {
                PanelMode.Picker -> SeasonPicker(
                    seasons = choices,
                    initial = entry?.seasons,
                    busy = busy,
                    plexMode = plexMode,
                    onSubmit = { chosen ->
                        picking = false
                        onAdd(chosen)
                    },
                    onCancel = { picking = false },
                )

                // Avec le lien, « Ouvrir dans Plex » remplace l'encart, à droite de la bande-annonce.
                PanelMode.OnPlex -> if (plexLink != null) {
                    TrailerAndPlex(trailer, plexLink)
                } else {
                    OnPlexNotice()
                }

                // Deux moitiés égales ; à côté de la bande-annonce, l'ajout prend son libellé court.
                PanelMode.Add -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    trailer?.invoke(true, Modifier.weight(1f))
                    HeyButton(
                        text = stringResource(if (trailer != null) R.string.watchlist_add_short else R.string.watchlist_add),
                        compact = trailer != null,
                        icon = HeyIcons.Plus,
                        enabled = !busy && !(isSeries && seasons == null),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            // Une série sans saison connue se demande entière.
                            if (isSeries && choices.isNotEmpty()) picking = true else onAdd(null)
                        },
                    )
                }

                is PanelMode.InList -> InWatchlist(
                    entry = shown.entry,
                    busy = busy,
                    canEditSeasons = isSeries && choices.isNotEmpty() && !shown.entry.watched,
                    onEditSeasons = { picking = true },
                    onRemove = onRemove,
                )
            }
        }
        if (!plexMode && !showPicker) WatchedToggle(watched = entry?.watched == true, busy = busy, onSetWatched = onSetWatched)
        val link = plexLink.takeIf { title.onPlex }
        when {
            // Déjà dans la rangée du dessus.
            mode == PanelMode.OnPlex && link != null -> Unit
            entry != null || showPicker || alreadyOnPlex ->
                if (link != null) TrailerAndPlex(trailer, link) else trailer?.invoke(false, Modifier.fillMaxWidth())
            // Série sur Plex pas encore demandée : la rangée du dessus porte la bande-annonce et l'ajout.
            link != null -> OpenInPlexButton(link, compact = false, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * Panneau pendant le chargement de la fiche : l'état de la demande s'il est connu, et la
 * place des boutons à leur taille (bande-annonce et ajout ou Plex, côte à côte). Montrer
 * d'abord un bouton seul puis la rangée finale faisait sauter la fiche.
 */
@Composable
private fun LoadingPanel(
    title: Title,
    entry: WatchlistEntry?,
    busy: Boolean,
    onRemove: () -> Unit,
    plexMode: Boolean,
    modifier: Modifier,
) {
    // Série sur Plex pas encore demandée : l'ajout puis Plex, sur deux rangées.
    // Compte libre : « Marquer comme vu » en plus.
    val rows = when {
        !plexMode -> 2
        entry == null && title.onPlex && title.kind == MediaKind.Tv -> 2
        else -> 1
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (entry != null) {
            // « Modifier les saisons » garde sa place ; il agit une fois les saisons lues.
            InWatchlist(
                entry = entry,
                busy = busy,
                canEditSeasons = title.kind == MediaKind.Tv && !entry.watched,
                onEditSeasons = {},
                onRemove = onRemove,
            )
        }
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) {
                    Skeleton(modifier = Modifier.weight(1f).height(ButtonRowHeight), shape = HeyTheme.shapes.pill)
                }
            }
        }
    }
}

/** Hauteur d'un bouton ([HeyButton]). */
private val ButtonRowHeight = 52.dp

/** Bande-annonce et « Ouvrir dans Plex » côte à côte, à parts égales ; Plex seul en pleine largeur sans bande-annonce. */
@Composable
private fun TrailerAndPlex(trailer: (@Composable (compact: Boolean, modifier: Modifier) -> Unit)?, link: PlexLinks) {
    if (trailer == null) {
        OpenInPlexButton(link, compact = false, modifier = Modifier.fillMaxWidth())
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        trailer(true, Modifier.weight(1f))
        OpenInPlexButton(link, compact = true, modifier = Modifier.weight(1f))
    }
}

/** Ce que montre le panneau ; seul un changement de genre est animé, pas un changement d'état. */
private sealed interface PanelMode {
    data object Picker : PanelMode

    data object OnPlex : PanelMode

    data object Add : PanelMode

    data class InList(val entry: WatchlistEntry) : PanelMode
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
 * Ouvre le titre dans l'app Plex (lien `plex:`, adressé à l'app Plex) ; sans
 * l'app, ou si elle refuse le lien, Plex dans le navigateur.
 */
@Composable
private fun OpenInPlexButton(link: PlexLinks, compact: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.settings_privacy_unavailable)
    HeyButton(
        text = stringResource(if (compact) R.string.detail_open_in_plex_short else R.string.detail_open_in_plex),
        icon = HeyIcons.Play,
        kind = HeyButtonKind.Secondary,
        compact = compact,
        modifier = modifier,
        onClick = {
            val inApp = link.app?.let { app ->
                Intent(Intent.ACTION_VIEW, Uri.parse(app)).setPackage(PLEX_PACKAGE)
            }
            val opened = inApp != null && context.tryStart(inApp)
            if (!opened && !context.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(link.web)))) {
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            }
        },
    )
}

/** Lance [intent] ; faux si aucune app ne le prend. */
private fun Context.tryStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Paquet de l'app Plex pour Android. */
private const val PLEX_PACKAGE = "com.plexapp.android"

/** Compte libre : « Marquer comme vu », ou « Remettre à voir » pour un titre déjà vu. */
@Composable
private fun WatchedToggle(watched: Boolean, busy: Boolean, onSetWatched: (Boolean) -> Unit) {
    HeyButton(
        text = stringResource(if (watched) R.string.watchlist_unmark_watched else R.string.watchlist_mark_watched),
        icon = if (watched) HeyIcons.Bookmark else HeyIcons.Check,
        kind = HeyButtonKind.Secondary,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
        onClick = { onSetWatched(!watched) },
    )
}

/** Encart « Disponible sur Plex », à la place du bouton d'ajout. */
@Composable
private fun OnPlexNotice() {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, colors.glassBorder, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeyIcon(icon = HeyIcons.Check, contentDescription = null, tint = colors.success, iconSize = 24.dp)
        HeyText(text = stringResource(R.string.detail_on_plex), style = HeyTheme.typography.label)
    }
}

@Composable
private fun InWatchlist(
    entry: WatchlistEntry,
    busy: Boolean,
    canEditSeasons: Boolean,
    onEditSeasons: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    // Encart compact : l'état à gauche, « Retirer » en simple lien à droite, sur une seule ligne.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, colors.glassBorder, shape)
            .padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HeyIcon(
                icon = HeyIcons.Check,
                contentDescription = null,
                tint = if (entry.watched) colors.success else colors.primary,
                iconSize = 24.dp,
            )
            Column(
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HeyText(
                    text = stringResource(if (entry.watched) R.string.watchlist_watched else R.string.watchlist_in_list),
                    style = HeyTheme.typography.label,
                )
                StatePill(entry)
                seasonsLabel(entry)?.let {
                    HeyText(text = it, style = HeyTheme.typography.caption, color = colors.onBackgroundMuted)
                }
            }
            HeyButton(
                text = stringResource(R.string.watchlist_remove),
                kind = HeyButtonKind.DangerLink,
                enabled = !busy,
                onClick = onRemove,
            )
        }
        if (canEditSeasons) {
            HeyButton(
                text = stringResource(R.string.watchlist_edit_seasons),
                kind = HeyButtonKind.Secondary,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                onClick = onEditSeasons,
            )
        }
    }
}

/**
 * Choix entre la série entière et des saisons précises. [initial] : saisons
 * déjà demandées (`null` : série entière, ou première demande). [plexMode] :
 * « demander » pour un compte associé, « ajouter » pour un compte libre.
 */
@Composable
private fun SeasonPicker(
    seasons: List<SeasonSummary>,
    initial: List<Int>?,
    busy: Boolean,
    plexMode: Boolean,
    onSubmit: (List<Int>?) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    var whole by rememberSaveable { mutableStateOf(initial == null) }
    var chosen by rememberSaveable { mutableStateOf(initial.orEmpty().toList()) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, colors.glassBorder, shape)
            .padding(vertical = 8.dp),
    ) {
        HeyText(
            text = stringResource(if (plexMode) R.string.watchlist_choose_seasons else R.string.watchlist_choose_seasons_personal),
            style = HeyTheme.typography.title,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        ChoiceRow(
            label = stringResource(R.string.watchlist_whole_series),
            checked = whole,
            onToggle = {
                whole = true
                chosen = emptyList()
            },
        )
        seasons.forEach { season ->
            val label = season.name.ifBlank { stringResource(R.string.detail_season_default, season.number) }
            ChoiceRow(
                label = label,
                checked = !whole && season.number in chosen,
                onToggle = {
                    whole = false
                    chosen = if (season.number in chosen) chosen - season.number else chosen + season.number
                },
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeyButton(
                text = stringResource(if (plexMode) R.string.watchlist_seasons_submit else R.string.watchlist_seasons_submit_personal),
                enabled = !busy && (whole || chosen.isNotEmpty()),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onSubmit(if (whole) null else chosen.sorted()) },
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
            if (checked) HeyIcon(icon = HeyIcons.Check, contentDescription = null, tint = colors.onPrimary, iconSize = 18.dp)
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
