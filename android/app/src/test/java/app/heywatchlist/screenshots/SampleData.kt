package app.heywatchlist.screenshots

import app.heywatchlist.core.CastMember
import app.heywatchlist.core.Genre
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.RequestState
import app.heywatchlist.core.SeasonProgress
import app.heywatchlist.core.SeasonSummary
import app.heywatchlist.core.Title
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.Video
import app.heywatchlist.core.VideoKind
import app.heywatchlist.core.WatchOptions
import app.heywatchlist.core.WatchProvider
import app.heywatchlist.core.WatchlistEntry

/** Catalogue inventé pour les captures : titres fictifs, images factices (`fake://`). */
object SampleData {
    private val names = listOf(
        "Les Veilleurs du phare" to MediaKind.Movie,
        "Neige sur Valparaíso" to MediaKind.Movie,
        "La Ligne bleue" to MediaKind.Tv,
        "Orages d'été" to MediaKind.Movie,
        "Le Dernier Quai" to MediaKind.Movie,
        "Station Méridienne" to MediaKind.Tv,
        "Comme un battement d'ailes" to MediaKind.Movie,
        "Les Cartographes" to MediaKind.Tv,
        "Minuit à Tanger" to MediaKind.Movie,
        "Le Jardin des machines" to MediaKind.Movie,
    )

    /** Synopsis inventés, dans l'ordre de [names]. */
    private val overviews = listOf(
        "Deux gardiens de phare isolés par la tempête découvrent qu'un navire fantôme appelle à l'aide chaque nuit.",
        "Un hiver inattendu recouvre Valparaíso de neige ; une famille dispersée se retrouve coincée sous le même toit.",
        "À la frontière, une douanière découvre que son frère dirige le réseau qu'elle traque depuis trois ans.",
        "Un été caniculaire dans la Beauce : un orage révèle un secret que tout un village voulait oublier.",
        "Le dernier train de la nuit, deux inconnus et une valise qui n'appartient à personne.",
        "À bord d'une station en orbite, l'équipage perd le contact avec la Terre. Puis quelqu'un frappe à la porte.",
        "Une pianiste qui perd la mémoire réapprend sa vie grâce aux lettres qu'elle s'est écrites.",
        "Trois cartographes partent dresser la carte d'une île qui n'apparaît sur aucun relevé.",
        "Une nuit à Tanger, un musicien croise la femme qu'il cherche depuis vingt ans.",
        "Dans un jardin abandonné, une enfant répare des automates qui semblent se souvenir de tout.",
    )

    fun title(index: Int, offset: Int = 0): Title {
        val (name, kind) = names[(index + offset) % names.size]
        val id = (index + offset + 1).toLong()
        return Title(
            id = id,
            kind = kind,
            title = name,
            year = 2018 + (id % 8).toInt(),
            releaseDate = "2026-0${1 + id % 9}-1${id % 9}",
            overview = overviews[(index + offset) % overviews.size],
            posterUrl = "fake://poster/$id",
            backdropUrl = "fake://backdrop/$id",
            rating = 6.2 + (id % 7) * 0.4,
            voteCount = 1200 + id.toInt() * 37,
            genreIds = listOf(18),
        )
    }

    fun titles(count: Int, offset: Int = 0): List<Title> = List(count) { title(it, offset) }

    val genres = listOf("Action", "Animation", "Comédie", "Drame", "Science-fiction", "Thriller")
        .mapIndexed { i, name -> Genre(id = i + 1, name = name) }

    /** Fiche d'une série, avec saisons, distribution et titres similaires. */
    val seriesDetail: TitleDetail
        get() {
            val summary = title(2)
            return TitleDetail(
                summary = summary,
                tagline = "Chaque frontière a son prix.",
                genres = listOf(Genre(18, "Drame"), Genre(80, "Crime"), Genre(9648, "Mystère")),
                runtimeMinutes = 52,
                seasonsCount = 3,
                seasons = (1..3).map { n ->
                    SeasonSummary(number = n, name = "Saison $n", episodeCount = 8, airDate = "202${n + 1}-03-01", posterUrl = "fake://poster/s$n")
                },
                cast = listOf("Camille Roux" to "Inès", "Malik Benali" to "Yanis", "Jeanne Morel" to "Lucie", "Hugo Lambert" to "Paul")
                    .mapIndexed { i, (name, role) -> CastMember(name = name, character = role, profileUrl = "fake://profile/$i") },
                directors = listOf("Sarah Lenoir"),
                videos = listOf(Video(youtubeKey = "exemple", kind = VideoKind.Trailer)),
                similar = titles(6, offset = 4),
                stale = false,
            )
        }

    /** Fiche d'un film déjà sur Plex, avec sa saga et des titres similaires dont certains sur Plex. */
    val movieOnPlexDetail: TitleDetail
        get() = TitleDetail(
            summary = title(0).copy(onPlex = true),
            tagline = "La lumière ne dort jamais.",
            genres = listOf(Genre(18, "Drame"), Genre(12, "Aventure")),
            runtimeMinutes = 118,
            seasonsCount = null,
            seasons = emptyList(),
            cast = emptyList(),
            directors = listOf("Sarah Lenoir"),
            videos = listOf(Video(youtubeKey = "exemple", kind = VideoKind.Trailer)),
            similar = titles(6, offset = 4).mapIndexed { i, title -> title.copy(onPlex = i < 2) },
            stale = false,
            collection = listOf(title(3), title(4).copy(onPlex = true)),
        )

    /** Fiche d'un film pour un compte libre : rien de Plex, « Où regarder » rempli. */
    val freeMovieDetail: TitleDetail
        get() = movieOnPlexDetail.copy(
            summary = title(0),
            similar = titles(6, offset = 4),
            collection = listOf(title(3), title(4)),
            watch = WatchOptions(
                subscription = listOf("Ciné Plus", "Streamo").mapIndexed { i, name -> WatchProvider(i + 1L, name, "fake://logo/$i") },
                free = listOf(WatchProvider(3L, "Replay TV", "fake://logo/3")),
                rentOrBuy = listOf("Vidéo à la carte", "Boutique ciné", "Location+").mapIndexed { i, name ->
                    WatchProvider(10L + i, name, "fake://logo/1$i")
                },
            ),
        )

    /** Watchlist d'un compte libre : aucune demande. */
    val freeWatchlist: List<WatchlistEntry>
        get() = watchlist.map { it.copy(state = null, refusalReason = null) }

    /** Série (celle de la fiche) dont une saison est envoyée et l'autre encore en diffusion. */
    val partlySent: List<WatchlistEntry>
        get() = seriesInProgress(SeasonProgress(downloading = listOf(1), airing = listOf(2)))

    /** La même, une fois la première saison arrivée. */
    val partlyOnPlex: List<WatchlistEntry>
        get() = seriesInProgress(SeasonProgress(onPlex = listOf(1), airing = listOf(2)))

    /** Deux saisons sur Plex, la troisième tout juste demandée. */
    val nextSeasonRequested: List<WatchlistEntry>
        get() = seriesInProgress(SeasonProgress(onPlex = listOf(1, 2), waiting = listOf(3)))
            .mapIndexed { i, entry -> if (i == 0) entry.copy(state = RequestState.Requested, seasons = listOf(1, 2, 3)) else entry }

    /** La même, une fois les deux premières saisons vues. */
    val nextSeasonAfterSeen: List<WatchlistEntry>
        get() = seriesInProgress(SeasonProgress(onPlex = listOf(1, 2), seen = listOf(1, 2), waiting = listOf(3)))
            .mapIndexed { i, entry -> if (i == 0) entry.copy(state = RequestState.Requested, seasons = listOf(1, 2, 3)) else entry }

    private fun seriesInProgress(progress: SeasonProgress): List<WatchlistEntry> {
        val summary = seriesDetail.summary
        val entry = watchlist.first().copy(
            kind = summary.kind,
            id = summary.id,
            title = summary.title,
            year = summary.year,
            posterUrl = summary.posterUrl,
            seasons = listOf(1, 2),
            state = RequestState.InProgress,
            seasonProgress = progress,
        )
        return listOf(entry) + watchlist.filter { it.key != entry.key }
    }

    /** Titres vus, sans demande. */
    val watched: List<WatchlistEntry>
        get() = titles(7, offset = 6).mapIndexed { i, title ->
            WatchlistEntry(
                kind = title.kind,
                id = title.id,
                title = title.title,
                year = title.year,
                posterUrl = title.posterUrl,
                seasons = null,
                addedAt = 1_780_000_000L,
                state = null,
                refusalReason = null,
                pending = false,
                watchedAt = 1_790_000_000L - i * 5 * 86_400L,
            )
        }

    /** Watchlist : un titre dans chaque état. */
    val watchlist: List<WatchlistEntry> = listOf(
        RequestState.Available to null,
        RequestState.InProgress to null,
        RequestState.Requested to null,
        RequestState.Refused to "Pas encore sorti en France",
        RequestState.Requested to null,
    ).mapIndexed { i, (state, reason) ->
        val title = title(i, offset = 1)
        WatchlistEntry(
            kind = title.kind,
            id = title.id,
            title = title.title,
            year = title.year,
            posterUrl = title.posterUrl,
            seasons = if (title.kind == MediaKind.Tv) listOf(1, 2) else null,
            addedAt = 1_790_000_000L - i * 86_400L,
            state = state,
            refusalReason = reason,
            pending = i == 4,
        )
    }
}
