package app.heywatchlist.screenshots

import app.heywatchlist.core.Genre
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.RequestState
import app.heywatchlist.core.SeasonSummary
import app.heywatchlist.core.Title
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.Video
import app.heywatchlist.core.VideoKind
import app.heywatchlist.core.WatchlistEntry

/**
 * Vrais titres des captures pour les stores, dans l'ordre de
 * `tools/store-images/tmdb.txt` : la CI y met leurs vraies affiches
 * (`fake://poster/1` = image 1). Synopsis écrits pour les captures, notes
 * arrondies. Rien de Plex.
 */
object StoreData {
    private class Entry(val name: String, val kind: MediaKind, val year: Int, val rating: Double, val overview: String)

    private val entries = listOf(
        Entry("Dune : Deuxième partie", MediaKind.Movie, 2024, 8.1, "Paul Atréides s'allie aux Fremen pour venger sa famille, au risque de déclencher la guerre qu'il redoute."),
        Entry("Le Comte de Monte-Cristo", MediaKind.Movie, 2024, 8.3, "Emprisonné à tort le jour de ses noces, Edmond Dantès revient des années plus tard sous un autre nom pour se venger."),
        Entry("The Last of Us", MediaKind.Tv, 2023, 8.6, "Vingt ans après l'effondrement du monde, Joel doit escorter Ellie, une adolescente qui pourrait tout changer, à travers des États-Unis dévastés."),
        Entry("Oppenheimer", MediaKind.Movie, 2023, 8.1, "Le physicien J. Robert Oppenheimer dirige la course à la bombe atomique, puis doit vivre avec ce qu'il a créé."),
        Entry("Anatomie d'une chute", MediaKind.Movie, 2023, 7.7, "Accusée de la mort de son mari, une romancière voit son couple disséqué au tribunal, sous les yeux de leur fils."),
        Entry("Severance", MediaKind.Tv, 2022, 8.4, "Des employés acceptent que leurs souvenirs de travail soient séparés de leur vie privée. Jusqu'à ce qu'ils veuillent savoir pourquoi."),
        Entry("Vice-Versa 2", MediaKind.Movie, 2024, 7.6, "Riley devient ado et de nouvelles émotions débarquent au quartier général, bien décidées à prendre les commandes."),
        Entry("The Bear", MediaKind.Tv, 2022, 8.2, "Un jeune chef étoilé reprend la sandwicherie familiale de Chicago et tente de la sauver, un service après l'autre."),
        Entry("Gladiator II", MediaKind.Movie, 2024, 6.8, "Des années après la mort de Maximus, Lucius est réduit en esclavage et doit combattre dans l'arène pour l'avenir de Rome."),
        Entry("Arcane", MediaKind.Tv, 2021, 8.8, "Deux sœurs que tout oppose se retrouvent de part et d'autre du conflit entre la cité de Piltover et les bas-fonds de Zaun."),
    )

    fun title(id: Int): Title {
        val entry = entries[(id - 1) % entries.size]
        return Title(
            id = id.toLong(),
            kind = entry.kind,
            title = entry.name,
            year = entry.year,
            releaseDate = "${entry.year}-03-01",
            overview = entry.overview,
            posterUrl = "fake://poster/$id",
            backdropUrl = "fake://backdrop/$id",
            rating = entry.rating,
            voteCount = 4_000 + id * 731,
            genreIds = listOf(18),
        )
    }

    /** [count] titres à partir de [first]. */
    fun titles(first: Int, count: Int = 8): List<Title> = (first until first + count).map(::title)

    val genres = listOf("Action", "Animation", "Comédie", "Drame", "Science-fiction", "Thriller")
        .mapIndexed { i, name -> Genre(id = i + 1, name = name) }

    /** Fiche de The Last of Us, pas encore demandée. Sans distribution : aucune photo de personne réelle. */
    val seriesDetail: TitleDetail
        get() = TitleDetail(
            summary = title(3),
            tagline = null,
            genres = listOf(Genre(18, "Drame"), Genre(10765, "Science-Fiction & Fantastique"), Genre(10759, "Action & Aventure")),
            runtimeMinutes = 55,
            seasonsCount = 2,
            seasons = listOf(
                SeasonSummary(number = 1, name = "Saison 1", episodeCount = 9, airDate = "2023-01-15", posterUrl = "fake://poster/s1"),
                SeasonSummary(number = 2, name = "Saison 2", episodeCount = 7, airDate = "2025-04-13", posterUrl = "fake://poster/s2"),
            ),
            cast = emptyList(),
            directors = listOf("Craig Mazin", "Neil Druckmann"),
            videos = listOf(Video(youtubeKey = "exemple", kind = VideoKind.Trailer)),
            similar = titles(4, count = 6),
            stale = false,
        )

    /** Watchlist sans « Disponible » (arrivé sur Plex). */
    val watchlist: List<WatchlistEntry> = listOf(
        6 to RequestState.InProgress,
        2 to RequestState.Requested,
        9 to RequestState.Refused,
        10 to RequestState.Requested,
    ).mapIndexed { i, (id, state) ->
        val title = title(id)
        WatchlistEntry(
            kind = title.kind,
            id = title.id,
            title = title.title,
            year = title.year,
            posterUrl = title.posterUrl,
            seasons = if (title.kind == MediaKind.Tv) listOf(1, 2) else null,
            addedAt = 1_790_000_000L - i * 86_400L,
            state = state,
            refusalReason = if (state == RequestState.Refused) "Pas encore sorti en vidéo" else null,
            pending = i == 3,
        )
    }
}
