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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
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
import app.heywatchlist.ui.components.HeySheet
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.Skeleton
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Zone d'actions de la fiche : deux bascules côte à côte, « Vu » à gauche et
 * « Watchlist » à droite, qui s'allument et s'éteignent au même endroit (comme
 * `WatchlistSection` d'iOS). L'état de la demande se lit dans la pastille sous
 * le titre ([DetailStatePill]) ; la bande-annonce et « Regarder sur Plex »
 * suivent, sous les bascules.
 *
 * « Watchlist » ajoute (en mode Plex : demande ; une série ouvre le choix des
 * saisons, animé) ; allumée, elle propose de retirer, après confirmation.
 * « Vu » range le titre dans les « Déjà vus » ; allumé, il le remet à voir,
 * sans question. Une demande qui attend demande confirmation avant « Vu », qui
 * la retire. Un film déjà sur Plex, en mode Plex, se garde de côté sans demande
 * (le serveur n'en crée pas).
 *
 * [seasons] : saisons de la fiche, `null` tant qu'elle se charge (le choix des
 * saisons attend). [busy] : un changement part. [trailer] : bouton de
 * bande-annonce (`compact` : moitié de rangée). [plexLink] : liens d'un titre
 * présent sur Plex. [loading] : la fiche se charge ; la rangée de la
 * bande-annonce garde sa place.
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
    onSetWatched: (watched: Boolean) -> Unit = {},
) {
    WatchlistHaptics(inList = entry != null)
    var picking by rememberSaveable(title.key) { mutableStateOf(false) }
    var confirming by rememberSaveable(title.key) { mutableStateOf<Confirm?>(null) }
    val isSeries = title.kind == MediaKind.Tv
    val choices = seasons.orEmpty().distinctBy { it.number }
    val showPicker = picking && isSeries && choices.isNotEmpty()
    val animations = rememberAnimationsEnabled()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Le choix des saisons s'ouvre (et se referme) en glissant : fondu et hauteur animée.
        AnimatedContent(
            targetState = showPicker,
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
                            watched = entry?.watched == true,
                            busy = busy,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when {
                                    entry?.watched == true -> onSetWatched(false)
                                    entry?.requestPending == true -> confirming = Confirm.WatchPending
                                    else -> onSetWatched(true)
                                }
                            },
                        )
                        WatchlistToggle(
                            inList = entry != null,
                            enabled = !busy && !(entry == null && isSeries && seasons == null),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when {
                                    entry != null -> confirming = Confirm.Remove
                                    // Une série sans saison connue se demande entière.
                                    isSeries && choices.isNotEmpty() -> picking = true
                                    else -> onAdd(null)
                                }
                            },
                        )
                    }
                    if (entry != null && isSeries && !entry.watched) {
                        // « Modifier les saisons » garde sa place pendant le chargement ; il agit une fois les saisons lues.
                        HeyButton(
                            text = stringResource(R.string.watchlist_edit_seasons),
                            kind = HeyButtonKind.Link,
                            enabled = !busy && choices.isNotEmpty(),
                            onClick = { picking = true },
                        )
                    }
                }
            }
        }
        val link = plexLink.takeIf { title.onPlex }
        when {
            loading -> Skeleton(modifier = Modifier.fillMaxWidth().height(ButtonRowHeight), shape = HeyTheme.shapes.pill)
            showPicker -> Unit
            trailer != null && link != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                trailer(true, Modifier.weight(1f))
                OpenInPlexButton(link, compact = true, modifier = Modifier.weight(1f))
            }
            trailer != null -> trailer(false, Modifier.fillMaxWidth())
            link != null -> OpenInPlexButton(link, compact = false, modifier = Modifier.fillMaxWidth())
        }
    }
    confirming?.let { asked ->
        ConfirmSheet(
            confirm = asked,
            hasRequest = entry?.state != null,
            watched = entry?.watched == true,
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

/** Hauteur d'un bouton ([HeyButton]). */
private val ButtonRowHeight = 52.dp

/** « Vu » : verre neutre, puis vert allumé une fois le titre vu. */
@Composable
private fun WatchedToggle(watched: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    HeyButton(
        text = stringResource(R.string.watchlist_toggle_watched),
        icon = HeyIcons.Eye,
        kind = HeyButtonKind.Secondary,
        tint = if (watched) HeyTheme.colors.success else null,
        enabled = !busy,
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
 * titre porte une demande (mode Plex) ; [watched] : il est dans les « Déjà vus ».
 */
@Composable
internal fun ConfirmSheet(
    confirm: Confirm,
    hasRequest: Boolean,
    watched: Boolean,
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
            body = if (watched) R.string.watchlist_remove_confirm_watched else null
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
 * Ouvre le titre dans l'app Plex (lien `plex:`, adressé à l'app Plex) ; sans
 * l'app, ou si elle refuse le lien, Plex dans le navigateur.
 */
@Composable
private fun OpenInPlexButton(link: PlexLinks, compact: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.settings_privacy_unavailable)
    HeyButton(
        text = stringResource(R.string.detail_open_in_plex),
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

/**
 * Choix entre la série entière et des saisons précises. [initial] : saisons
 * déjà demandées (`null` : série entière, ou première demande).
 */
@Composable
private fun SeasonPicker(
    seasons: List<SeasonSummary>,
    initial: List<Int>?,
    busy: Boolean,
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
            text = stringResource(R.string.watchlist_choose_seasons),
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
                text = stringResource(R.string.watchlist_seasons_submit),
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
