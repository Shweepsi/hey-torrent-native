package app.heywatchlist.ui.watchlist

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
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
import app.heywatchlist.core.SeasonSummary
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.discover.pluralString
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Nom court de l'état d'une demande ; `null` sans demande ni envoi en attente (compte libre). */
@Composable
internal fun stateLabel(entry: WatchlistEntry): String? = when {
    entry.pending -> stringResource(R.string.watchlist_pending)
    else -> when (entry.state) {
        null -> null
        RequestState.Requested -> stringResource(R.string.watchlist_state_requested)
        RequestState.InProgress -> stringResource(R.string.watchlist_state_in_progress)
        RequestState.Available -> stringResource(R.string.watchlist_state_available)
        RequestState.Refused -> entry.refusalReason?.let { stringResource(R.string.watchlist_state_refused_reason, it) }
            ?: stringResource(R.string.watchlist_state_refused)
    }
}

/** Une pastille : texte, teinte, icône. */
internal data class PillContent(val text: String, val tone: StatusTone, val icon: ImageVector)

/**
 * Pastilles d'une série dont les saisons n'en sont pas au même point, deux au
 * plus : ce qu'il reste à regarder (« Saison 2 sur Plex » ; tout est vu :
 * « Saisons 1, 2 vues »), puis la suite
 * (« Saison 3 bientôt sur Plex » si elle est envoyée, sinon « Saison 3
 * demandée »). Rien sur Plex : seulement ce qui est envoyé. Vide : l'état de
 * la demande suffit.
 */
@Composable
internal fun progressPills(progress: SeasonProgress): List<PillContent> {
    val pills = mutableListOf<PillContent>()
    if (progress.toSee.isNotEmpty()) {
        val text = stringResource(R.string.watchlist_seasons_on_plex, seasonNumbersLabel(progress.toSee))
        pills += PillContent(text, StatusTone.Success, HeyIcons.Play)
    } else if (progress.onPlex.isNotEmpty()) {
        val text = seasonsText(progress.onPlex, R.plurals.watchlist_seasons_seen, R.string.watchlist_specials_seen)
        pills += PillContent(text, StatusTone.Success, HeyIcons.Eye)
    }
    val requested = (progress.waiting + progress.airing + progress.announced).sorted()
    if (progress.downloading.isNotEmpty()) {
        val text = stringResource(R.string.watchlist_seasons_soon, seasonNumbersLabel(progress.downloading))
        pills += PillContent(text, StatusTone.Progress, HeyIcons.Download)
    } else if (pills.isNotEmpty() && requested.isNotEmpty()) {
        val text = seasonsText(requested, R.plurals.watchlist_seasons_requested, R.string.watchlist_specials_requested)
        pills += PillContent(text, StatusTone.Info, HeyIcons.Clock)
    }
    return pills
}

/** « Saisons 1, 2 vues », « Épisodes spéciaux demandés ». */
@Composable
private fun seasonsText(seasons: List<Int>, @PluralsRes numberedText: Int, @StringRes specialsText: Int): String {
    val numbered = seasons.filter { it > 0 }
    if (numbered.isEmpty()) return stringResource(specialsText)
    return pluralString(numberedText, numbered.size, numbered.joinToString(", "))
}

/** Les pastilles d'une demande, l'une sous l'autre. */
@Composable
internal fun PillStack(pills: List<PillContent>, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        pills.forEach { StatusPill(text = it.text, tone = it.tone, icon = it.icon, maxLines = 2) }
    }
}

/** Teinte de l'état : un repère en plus du texte et de l'icône, jamais seule. */
internal fun stateTone(entry: WatchlistEntry): StatusTone = when {
    entry.pending -> StatusTone.Neutral
    else -> when (entry.state) {
        null -> StatusTone.Neutral
        RequestState.Requested -> StatusTone.Info
        RequestState.InProgress -> StatusTone.Progress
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
        RequestState.InProgress -> HeyIcons.Download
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

/** Saisons sur Plex pas encore vues. */
internal val SeasonProgress.toSee: List<Int> get() = onPlex - seen.toSet()

/** Des saisons se regardent et la suite est attendue : « Vu » ne vaut que pour elles, la demande reste. */
internal val WatchlistEntry.hasSeasonsToSee: Boolean
    get() = requestPending && !pending && seasonProgress?.toSee.orEmpty().isNotEmpty()

/** Titre à voir qui se regarde déjà : arrivé sur Plex (au moins des saisons), ou gardé sans demande. */
internal val WatchlistEntry.readyToWatch: Boolean
    get() = !pending && (state == null || state == RequestState.Available || hasSeasonsToSee)

/** La fiche a une saison que cette série n'a pas dans la watchlist. */
internal fun WatchlistEntry?.lacksSeasonOf(choices: List<SeasonSummary>): Boolean =
    this?.seasons?.let { known -> choices.any { it.number !in known } } == true

/** Pastille de l'état d'une demande (deux pour une série arrivée en partie) ; rien pour une entrée sans demande (compte libre). */
@Composable
internal fun StatePill(entry: WatchlistEntry, modifier: Modifier = Modifier) {
    val label = stateLabel(entry) ?: return
    val pills = entry.seasonProgress?.takeIf { !entry.pending && entry.state != RequestState.Refused }?.let { progressPills(it) }.orEmpty()
    PillStack(pills.ifEmpty { listOf(PillContent(label, stateTone(entry), stateIcon(entry))) }, modifier)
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
internal fun formatDay(epochSeconds: Long): String =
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
