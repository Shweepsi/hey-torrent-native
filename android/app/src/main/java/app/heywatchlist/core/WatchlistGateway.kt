package app.heywatchlist.core

import androidx.annotation.StringRes
import app.heywatchlist.R

/** État d'une demande, partagé par toutes les personnes qui l'attendent. */
enum class RequestState { Requested, InProgress, Available, Refused }

/** Où en est chaque saison voulue d'une série, quand elles n'en sont pas toutes au même point. */
data class SeasonProgress(
    val onPlex: List<Int> = emptyList(),
    /** Parmi [onPlex] : déjà vues par cette personne. */
    val seen: List<Int> = emptyList(),
    /** Envoyées, pas encore sur Plex. */
    val downloading: List<Int> = emptyList(),
    /** Sorties en entier, pas encore envoyées. */
    val waiting: List<Int> = emptyList(),
    /** Diffusion pas finie. */
    val airing: List<Int> = emptyList(),
    /** Aucun épisode diffusé. */
    val announced: List<Int> = emptyList(),
)

/**
 * Un titre de la watchlist et l'état de sa demande (aucun pour un compte libre).
 * Le cœur range les titres à voir d'abord, puis les « Déjà vus ».
 */
data class WatchlistEntry(
    val kind: MediaKind,
    val id: Long,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    /** Série : saisons demandées ; `null` : film ou série entière. */
    val seasons: List<Int>?,
    /** Date d'ajout, en secondes Unix. */
    val addedAt: Long,
    /** `null` : pas de demande (watchlist personnelle d'un compte libre). */
    val state: RequestState?,
    /** Motif d'un refus, écrit par l'administrateur. */
    val refusalReason: String?,
    /** Changement fait sur ce téléphone, pas encore reçu par le serveur. */
    val pending: Boolean,
    /** Compte libre : marqué « Vu » à cette date (secondes Unix) ; `null` : à voir. */
    val watchedAt: Long? = null,
    /** Série demandée : détail par saison ; `null` : l'état suffit. */
    val seasonProgress: SeasonProgress? = null,
) {
    val key: String get() = "${kind.name}-$id"

    /** Dans les « Déjà vus ». */
    val watched: Boolean get() = watchedAt != null

    /** Le titre tel que la fiche l'attend ; elle complète le reste en se chargeant. */
    fun toTitle() = Title(
        id = id,
        kind = kind,
        title = title,
        year = year,
        releaseDate = null,
        overview = "",
        posterUrl = posterUrl,
        backdropUrl = null,
        rating = 0.0,
        voteCount = 0,
        genreIds = emptyList(),
    )
}

/**
 * La watchlist après un changement local ou une synchronisation. [offline] : le
 * serveur n'a pas répondu à la dernière synchronisation, les changements
 * attendent. [rejected] : le serveur a refusé un changement, abandonné et déjà
 * retiré de [entries] (synchronisation seulement).
 */
data class WatchlistSnapshot(val entries: List<WatchlistEntry>, val offline: Boolean, val rejected: Boolean = false)

/** Cause d'un échec d'une opération sur la watchlist. Le réseau n'en est jamais une. */
enum class WatchlistFailure(@param:StringRes val messageRes: Int) {
    SignedOut(R.string.catalog_error_signed_out),

    /** Le serveur refuse ce titre ou ces saisons. */
    Rejected(R.string.watchlist_error_rejected),
    NotConfigured(R.string.catalog_error_not_configured),
    CoreUnavailable(R.string.catalog_error_core_unavailable),
    Unknown(R.string.watchlist_error_unknown),
}

class WatchlistFailureException(val failure: WatchlistFailure, cause: Throwable? = null) :
    Exception(failure.name, cause)

/**
 * Frontière entre l'interface et la watchlist du cœur Rust. Chaque méthode
 * s'exécute hors du fil principal et lève [WatchlistFailureException].
 */
interface WatchlistGateway {
    /** Watchlist connue sur le téléphone, sans réseau. */
    suspend fun entries(): List<WatchlistEntry>

    /**
     * Envoie les changements en attente et relit la watchlist du serveur : le
     * seul appel qui touche au réseau.
     */
    suspend fun refresh(): WatchlistSnapshot

    /**
     * Les changements suivants s'écrivent dans la copie locale et rendent
     * la liste aussitôt (sans réseau) ; [refresh] les envoie.
     *
     * [seasons] : `null` pour un film ou une série entière.
     */
    suspend fun add(title: Title, seasons: List<Int>?): WatchlistSnapshot

    suspend fun remove(kind: MediaKind, id: Long): WatchlistSnapshot

    /** Compte libre : marque le titre « Vu » (ajouté s'il n'y était pas), ou le remet à voir. */
    suspend fun setWatched(title: Title, watched: Boolean): WatchlistSnapshot

    /** Marque vues les saisons de cette série qui sont sur Plex ; la suite reste demandée. */
    suspend fun markSeasonsSeen(id: Long): WatchlistSnapshot
}
