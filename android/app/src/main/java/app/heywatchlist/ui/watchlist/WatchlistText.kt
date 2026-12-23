package app.heywatchlist.ui.watchlist

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.heywatchlist.R
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.RequestState
import app.heywatchlist.core.SeasonProgress
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.discover.pluralString
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Une partie de la série se regarde déjà. */
private val WatchlistEntry.partlyOnPlex: Boolean get() = !seasonProgress?.onPlex.isNullOrEmpty()

/** Nom court de l'état d'une demande ; `null` sans demande ni envoi en attente (compte libre). */
@Composable
internal fun stateLabel(entry: WatchlistEntry): String? = when {
    entry.pending -> stringResource(R.string.watchlist_pending)
    else -> when (entry.state) {
        null -> null
        RequestState.Requested -> stringResource(R.string.watchlist_state_requested)
        RequestState.InProgress -> inProgressLabel(entry.seasonProgress)
        RequestState.Available -> stringResource(R.string.watchlist_state_available)
        RequestState.Refused -> entry.refusalReason?.let { stringResource(R.string.watchlist_state_refused_reason, it) }
            ?: stringResource(R.string.watchlist_state_refused)
    }
}

/**
 * « Bientôt sur Plex » ; pour une série envoyée en partie, les saisons
 * concernées : « Saison 1 sur Plex » dès qu'une se regarde, sinon « Saison 1
 * bientôt sur Plex ».
 */
@Composable
internal fun inProgressLabel(progress: SeasonProgress?): String = when {
    progress == null -> stringResource(R.string.watchlist_state_in_progress)
    progress.onPlex.isNotEmpty() -> stringResource(R.string.watchlist_seasons_on_plex, seasonNumbersLabel(progress.onPlex))
    progress.downloading.isNotEmpty() -> stringResource(R.string.watchlist_seasons_soon, seasonNumbersLabel(progress.downloading))
    else -> stringResource(R.string.watchlist_state_in_progress)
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
 * Pastille sous le titre de la fiche : l'état de la demande, sinon « Vu le
 * 2 déc. » pour un titre vu, sinon « Sur Plex » pour un titre présent sur
 * Plex ; rien d'autre.
 */
@Composable
internal fun DetailStatePill(entry: WatchlistEntry?, onPlex: Boolean, modifier: Modifier = Modifier) {
    val watchedAt = entry?.watchedAt
    when {
        entry != null && stateLabel(entry) != null -> StatePill(entry, modifier)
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

/** « Saison 2 », « Saisons 1, 3 ». */
@Composable
internal fun seasonNumbersLabel(seasons: List<Int>): String {
    val numbered = seasons.filter { it > 0 }
    val specials = 0 in seasons
    val numbers = numbered.joinToString(", ")
    return when {
        numbered.isEmpty() -> stringResource(R.string.watchlist_specials)
        specials -> pluralString(R.plurals.watchlist_seasons_and_specials, numbered.size, numbers)
        else -> pluralString(R.plurals.watchlist_seasons, numbered.size, numbers)
    }
}
