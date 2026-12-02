package app.heywatchlist.core

import androidx.annotation.StringRes
import app.heywatchlist.R
import kotlinx.coroutines.CancellationException

/** Film ou série. */
enum class MediaKind { Movie, Tv }

/** Une liste du catalogue, une rangée de l'écran Découvrir. */
enum class Shelf {
    /** Films et séries mêlés. */
    TrendingWeek,
    PopularMovies,
    NowPlayingMovies,
    UpcomingMovies,
    TopRatedMovies,
    PopularSeries,
    OnTheAirSeries,
    TopRatedSeries,
}

/** Un titre dans une liste : affiche, titre, année, note. */
data class Title(
    val id: Long,
    val kind: MediaKind,
    val title: String,
    val year: Int?,
    /** `AAAA-MM-JJ`. */
    val releaseDate: String?,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    /** Note moyenne sur 10 ; 0 sans vote. */
    val rating: Double,
    val voteCount: Int,
    val genreIds: List<Int>,
    /** Présent sur Plex : badge « Sur Plex ». */
    val onPlex: Boolean = false,
) {
    /** Clé stable et unique d'un titre dans une liste (un film et une série peuvent partager un numéro). */
    val key: String get() = "${kind.name}-$id"
}

/** Une page de titres. [stale] : lue dans le cache de l'appareil faute de réseau. */
data class TitlePage(val items: List<Title>, val page: Int, val totalPages: Int, val stale: Boolean)

/** Titres proposés au compte. [byAssistant] : choisis par Claude (« Choisi pour toi »), sinon par TMDB (« Pour toi »). */
data class ForYou(val titles: TitlePage, val byAssistant: Boolean)

data class Genre(val id: Int, val name: String)

data class CastMember(val name: String, val character: String?, val profileUrl: String?)

enum class VideoKind { Trailer, Teaser, Clip, Featurette, Other }

/** Vidéo hébergée par YouTube. */
data class Video(val youtubeKey: String, val kind: VideoKind)

data class SeasonSummary(
    val number: Int,
    val name: String,
    val episodeCount: Int,
    val airDate: String?,
    val posterUrl: String?,
)

/** Fiche complète d'un film ou d'une série. */
data class TitleDetail(
    val summary: Title,
    val tagline: String?,
    val genres: List<Genre>,
    /** Film : durée ; série : durée d'un épisode. */
    val runtimeMinutes: Int?,
    val seasonsCount: Int?,
    val seasons: List<SeasonSummary>,
    val cast: List<CastMember>,
    /** Réalisateurs (film) ou créateurs (série). */
    val directors: List<String>,
    /** Bandes-annonces d'abord. */
    val videos: List<Video>,
    /** Titres recommandés, ceux présents sur Plex d'abord. */
    val similar: List<Title>,
    val stale: Boolean,
    /** Autres films de la même saga, par date de sortie ; vide hors saga. */
    val collection: List<Title> = emptyList(),
    /**
     * « Où regarder » en France, pour un compte libre seulement ; `null` : pas
     * de section (compte en mode Plex, ou fiche lue sans les plateformes).
     */
    val watch: WatchOptions? = null,
) {
    /** La vidéo à proposer : une bande-annonce, à défaut un teaser. */
    val trailer: Video?
        get() = videos.firstOrNull { it.kind == VideoKind.Trailer } ?: videos.firstOrNull { it.kind == VideoKind.Teaser }
}

/** Une plateforme de streaming, de location ou d'achat. */
data class WatchProvider(val id: Long, val name: String, val logoUrl: String?)

/** Plateformes d'un titre en France, par type d'offre ; tout vide : pas en streaming pour le moment. */
data class WatchOptions(
    val subscription: List<WatchProvider> = emptyList(),
    /** Gratuit, avec ou sans publicité. */
    val free: List<WatchProvider> = emptyList(),
    val rentOrBuy: List<WatchProvider> = emptyList(),
) {
    val isEmpty: Boolean
        get() = subscription.isEmpty() && free.isEmpty() && rentOrBuy.isEmpty()
}

data class Episode(
    val number: Int,
    val name: String,
    val overview: String,
    val airDate: String?,
    val runtimeMinutes: Int?,
    val stillUrl: String?,
)

data class SeasonDetail(
    val number: Int,
    val name: String,
    val overview: String,
    val episodes: List<Episode>,
    val stale: Boolean,
)

/**
 * Cause d'un échec de lecture du catalogue, traduite en français par ressource.
 * Indépendante des types générés par UniFFI, comme [AccountFailure].
 */
enum class CatalogFailure(@param:StringRes val messageRes: Int) {
    Network(R.string.catalog_error_network),
    SignedOut(R.string.catalog_error_signed_out),
    NotFound(R.string.catalog_error_not_found),
    Unavailable(R.string.catalog_error_unavailable),
    Server(R.string.catalog_error_server),

    /** Adresse du serveur absente de cette compilation de l'app. */
    NotConfigured(R.string.catalog_error_not_configured),

    /** La bibliothèque native n'a pas pu être chargée. */
    CoreUnavailable(R.string.catalog_error_core_unavailable),
    Unknown(R.string.catalog_error_unknown),

    /** Recherche avec l'IA : Claude n'est pas réglé par l'administrateur, ou sa clé est refusée. */
    AssistantOff(R.string.ask_error_off),

    /** Recherche avec l'IA : Claude ne répond pas pour l'instant. */
    AssistantBusy(R.string.ask_error_busy),

    /** Recherche avec l'IA : limite du jour atteinte. */
    AskLimitReached(R.string.ask_error_limit),
}

class CatalogFailureException(val failure: CatalogFailure, cause: Throwable? = null) :
    Exception(failure.name, cause)

/**
 * Frontière entre l'interface et le catalogue du cœur Rust. Chaque méthode
 * s'exécute hors du fil principal et lève [CatalogFailureException]. Les pages
 * se comptent à partir de 1.
 */
interface CatalogGateway {
    suspend fun shelf(shelf: Shelf, page: Int): TitlePage

    /** Genres de films ou de séries, en français. */
    suspend fun genres(kind: MediaKind): List<Genre>

    /**
     * Première page d'une liste telle qu'elle est gardée sur l'appareil, sans
     * appel réseau : affichée tout de suite ; [shelf] la met à jour pour la prochaine ouverture.
     * `null` : rien de gardé. Jamais d'échec.
     */
    suspend fun cachedShelf(shelf: Shelf): TitlePage?

    /** Comme [cachedShelf], pour les genres. */
    suspend fun cachedGenres(kind: MediaKind): List<Genre>?

    /** Comme [cachedShelf], pour [recentlyAdded]. */
    suspend fun cachedRecentlyAdded(): TitlePage?

    /** Comme [cachedShelf], pour [forYou] : le dernier lu pour le compte connecté. */
    suspend fun cachedForYou(): ForYou?

    /** Titres d'un genre, du plus populaire au moins populaire. */
    suspend fun byGenre(kind: MediaKind, genreId: Int, page: Int): TitlePage

    /** Une requête vide rend une page vide sans appel réseau. */
    suspend fun search(query: String, page: Int): TitlePage

    /** Titres proposés au compte (watchlist, historique Plex) ; vide s'il n'y a rien à proposer. */
    suspend fun forYou(): ForYou

    /** Derniers titres arrivés sur Plex, du plus récent au plus ancien. */
    suspend fun recentlyAdded(): TitlePage

    suspend fun detail(kind: MediaKind, id: Long): TitleDetail

    suspend fun season(tvId: Long, number: Int): SeasonDetail

    /**
     * Recherche avec l'IA : titres proposés par Claude pour une phrase libre.
     * Échecs propres : [CatalogFailure.AssistantOff], [CatalogFailure.AssistantBusy],
     * [CatalogFailure.AskLimitReached].
     */
    suspend fun ask(query: String): TitlePage

    /** Liens qui ouvrent un titre présent sur Plex ; `null` s'il n'y en a pas. Jamais d'échec. */
    suspend fun plexLink(kind: MediaKind, id: Long): PlexLinks?
}

/**
 * Liens « Ouvrir dans Plex » : [app], lien `plex:` de l'app Plex, essayé
 * d'abord ; [web] (app.plex.tv, dans le navigateur) si l'app n'est pas là.
 */
data class PlexLinks(val web: String, val app: String?)

/** Résultat d'une lecture : la valeur, ou la cause de l'échec. */
sealed interface CatalogResult<out T> {
    data class Success<out T>(val value: T) : CatalogResult<T>

    data class Failure(val failure: CatalogFailure) : CatalogResult<Nothing>
}

/**
 * Exécute [block] et range son échec dans un [CatalogResult]. Une erreur
 * imprévue devient [CatalogFailure.Unknown] : un défaut du cœur ne doit pas
 * faire tomber l'écran. L'annulation, elle, passe toujours.
 */
suspend fun <T> attempt(block: suspend () -> T): CatalogResult<T> = try {
    CatalogResult.Success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: CatalogFailureException) {
    CatalogResult.Failure(error.failure)
} catch (error: Exception) {
    CatalogResult.Failure(CatalogFailure.Unknown)
}
