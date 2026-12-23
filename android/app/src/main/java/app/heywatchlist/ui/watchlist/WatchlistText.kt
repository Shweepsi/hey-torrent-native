package app.heywatchlist.ui.watchlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.heywatchlist.R
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.RequestState
import app.heywatchlist.core.SeasonProgress
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.discover.pluralString
import app.heywatchlist.ui.theme.HeyTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Des saisons sont sur Plex, et rien d'autre ne se télécharge. */
private val WatchlistEntry.partlyOnPlex: Boolean get() = seasonProgress?.partlyOnPlex == true

/** Nom court de l'état d'une demande ; `null` sans demande ni envoi en attente (compte libre). */
@Composable
internal fun stateLabel(entry: WatchlistEntry): String? = when {
    entry.pending -> stringResource(R.string.watchlist_pending)
    else -> when (entry.state) {
        null -> null
        RequestState.Requested -> stringResource(R.string.watchlist_state_requested)
        RequestState.InProgress -> stringResource(
            if (entry.partlyOnPlex) R.string.watchlist_state_partly_on_plex else R.string.watchlist_state_in_progress,
        )
        RequestState.Available -> stringResource(R.string.watchlist_state_available)
        RequestState.Refused -> entry.refusalReason?.let { stringResource(R.string.watchlist_state_refused_reason, it) }
            ?: stringResource(R.string.watchlist_state_refused)
    }
}

/** Teinte de l'état : un repère en plus du texte et de l'icône, jamais seule. */
internal fun stateTone(entry: WatchlistEntry): StatusTone = when {
    entry.pending -> StatusTone.Neutral
    else -> when (entry.state) {
        null -> StatusTone.Neutral
        RequestState.Requested -> StatusTone.Info
        RequestState.InProgress -> if (entry.partlyOnPlex) StatusTone.Success else StatusTone.Progress
        RequestState.Available -> StatusTone.Success
        RequestState.Refused -> StatusTone.Danger
    }
}

/** Icône de l'état. */
internal fun stateIcon(entry: WatchlistEntry): ImageVector = when {
    entry.pending -> HeyIcons.Clock
    else -> when (entry.state) {
        null -> HeyIcons.Check
        RequestState.Requested -> HeyIcons.Clock
        RequestState.InProgress -> if (entry.partlyOnPlex) HeyIcons.Play else HeyIcons.Download
        RequestState.Available -> HeyIcons.Play
        RequestState.Refused -> HeyIcons.Close
    }
}

/**
 * Demande qui attend encore (demandée ou en cours) : la marquer « Vu » la
 * retire, d'où une confirmation. Un titre arrivé, refusé ou sans demande se
 * marque « Vu » sans question.
 */
internal val WatchlistEntry.requestPending: Boolean
    get() = state == RequestState.Requested || state == RequestState.InProgress

/** Pastille de l'état d'une demande ; rien pour une entrée sans demande (compte libre). */
@Composable
internal fun StatePill(entry: WatchlistEntry, modifier: Modifier = Modifier) {
    val label = stateLabel(entry) ?: return
    StatusPill(text = label, tone = stateTone(entry), icon = stateIcon(entry), modifier = modifier, maxLines = 2)
}

/**
 * Pastille sous le titre de la fiche : l'état de la demande (et, dessous, le
 * détail d'une série dont les saisons n'en sont pas au même point), sinon « Vu le
 * 2 déc. » pour un titre vu, sinon « Sur Plex » pour un titre présent sur
 * Plex ; rien d'autre.
 */
@Composable
internal fun DetailStatePill(entry: WatchlistEntry?, onPlex: Boolean, modifier: Modifier = Modifier) {
    val watchedAt = entry?.watchedAt
    when {
        entry != null && stateLabel(entry) != null -> Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatePill(entry)
            entry.seasonProgress?.let {
                HeyText(
                    text = seasonProgressLabel(it),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
            }
        }
        watchedAt != null -> StatusPill(
            text = stringResource(R.string.watchlist_watched_on, formatDay(watchedAt)),
            tone = StatusTone.Success,
            icon = HeyIcons.Eye,
            modifier = modifier,
        )
        onPlex -> StatusPill(
            text = stringResource(R.string.badge_on_plex),
            tone = StatusTone.Success,
            icon = HeyIcons.Play,
            modifier = modifier,
        )
    }
}

/** « 2 déc. » à partir de secondes Unix, dans le fuseau du téléphone. */
private fun formatDay(epochSeconds: Long): String =
    Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(DayFormat)

private val DayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)

/** « Saison 2 », « Saisons 1, 3 et épisodes spéciaux ». `null` pour un film, ou une série pas encore figée par le serveur. */
@Composable
internal fun seasonsLabel(entry: WatchlistEntry): String? {
    if (entry.kind != MediaKind.Tv) return null
    return seasonNumbersLabel(entry.seasons ?: return null)
}

/** « Saison 1 en téléchargement · Saison 2 en cours de diffusion ». */
@Composable
internal fun seasonProgressLabel(progress: SeasonProgress): String = listOf(
    progress.onPlex to R.string.watchlist_seasons_on_plex,
    progress.downloading to R.string.watchlist_seasons_downloading,
    progress.waiting to R.string.watchlist_seasons_waiting,
    progress.airing to R.string.watchlist_seasons_airing,
    progress.announced to R.string.watchlist_seasons_announced,
).filter { (seasons, _) -> seasons.isNotEmpty() }
    .map { (seasons, text) -> stringResource(text, seasonNumbersLabel(seasons)) }
    .joinToString(" · ")

@Composable
private fun seasonNumbersLabel(seasons: List<Int>): String {
    val numbered = seasons.filter { it > 0 }
    val specials = 0 in seasons
    val numbers = numbered.joinToString(", ")
    return when {
        numbered.isEmpty() -> stringResource(R.string.watchlist_specials)
        specials -> pluralString(R.plurals.watchlist_seasons_and_specials, numbered.size, numbers)
        else -> pluralString(R.plurals.watchlist_seasons, numbered.size, numbers)
    }
}
