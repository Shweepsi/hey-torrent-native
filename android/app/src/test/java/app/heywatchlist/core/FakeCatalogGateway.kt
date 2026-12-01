package app.heywatchlist.core

/**
 * Catalogue simulé pour les tests : chaque lecture appelle la fonction `on…`
 * correspondante (qui peut suspendre ou lever [CatalogFailureException]) et
 * garde la trace de ses appels.
 */
class FakeCatalogGateway : CatalogGateway {
    var onShelf: suspend (Shelf, Int) -> TitlePage = { _, _ -> pageOf() }
    var onGenres: suspend (MediaKind) -> List<Genre> = { emptyList() }
    var onByGenre: suspend (MediaKind, Int, Int) -> TitlePage = { _, _, _ -> pageOf() }
    var onSearch: suspend (String, Int) -> TitlePage = { _, _ -> pageOf() }
    var onForYou: suspend () -> TitlePage = { pageOf() }
    var onRecentlyAdded: suspend () -> TitlePage = { pageOf() }
    var onDetail: suspend (MediaKind, Long) -> TitleDetail = { kind, id -> detailOf(titleOf(id, kind)) }
    var onSeason: suspend (Long, Int) -> SeasonDetail = { _, number -> seasonOf(number) }
    var onAsk: suspend (String) -> TitlePage = { pageOf() }
    var plexLinks: Map<Pair<MediaKind, Long>, PlexLinks> = emptyMap()
    var onPlexLink: suspend (MediaKind, Long) -> PlexLinks? = { kind, id -> plexLinks[kind to id] }

    /** Copies gardées sur l'appareil ; rien par défaut. */
    var keptShelves: Map<Shelf, TitlePage> = emptyMap()
    var keptGenres: List<Genre>? = null
    var keptRecentlyAdded: TitlePage? = null
    var keptForYou: ForYou? = null

    val shelfCalls = mutableListOf<Pair<Shelf, Int>>()
    val genreCalls = mutableListOf<MediaKind>()
    val byGenreCalls = mutableListOf<Triple<MediaKind, Int, Int>>()
    val searchCalls = mutableListOf<Pair<String, Int>>()
    var forYouByAssistant = false
    var forYouCalls = 0
    var recentlyAddedCalls = 0
    val detailCalls = mutableListOf<Pair<MediaKind, Long>>()
    val seasonCalls = mutableListOf<Pair<Long, Int>>()
    val askCalls = mutableListOf<String>()

    override suspend fun shelf(shelf: Shelf, page: Int): TitlePage {
        shelfCalls += shelf to page
        return onShelf(shelf, page)
    }

    override suspend fun genres(kind: MediaKind): List<Genre> {
        genreCalls += kind
        return onGenres(kind)
    }

    override suspend fun cachedShelf(shelf: Shelf): TitlePage? = keptShelves[shelf]

    override suspend fun cachedGenres(kind: MediaKind): List<Genre>? = keptGenres

    override suspend fun cachedRecentlyAdded(): TitlePage? = keptRecentlyAdded

    override suspend fun cachedForYou(): ForYou? = keptForYou

    override suspend fun byGenre(kind: MediaKind, genreId: Int, page: Int): TitlePage {
        byGenreCalls += Triple(kind, genreId, page)
        return onByGenre(kind, genreId, page)
    }

    override suspend fun search(query: String, page: Int): TitlePage {
        searchCalls += query to page
        return onSearch(query, page)
    }

    override suspend fun forYou(): ForYou {
        forYouCalls += 1
        return ForYou(onForYou(), forYouByAssistant)
    }

    override suspend fun recentlyAdded(): TitlePage {
        recentlyAddedCalls += 1
        return onRecentlyAdded()
    }

    override suspend fun detail(kind: MediaKind, id: Long): TitleDetail {
        detailCalls += kind to id
        return onDetail(kind, id)
    }

    override suspend fun season(tvId: Long, number: Int): SeasonDetail {
        seasonCalls += tvId to number
        return onSeason(tvId, number)
    }

    override suspend fun ask(query: String): TitlePage {
        askCalls += query
        return onAsk(query)
    }

    override suspend fun plexLink(kind: MediaKind, id: Long): PlexLinks? = onPlexLink(kind, id)
}

fun titleOf(id: Long, kind: MediaKind = MediaKind.Movie, title: String = "Titre $id") = Title(
    id = id,
    kind = kind,
    title = title,
    year = 2024,
    releaseDate = "2024-03-12",
    overview = "Résumé",
    posterUrl = null,
    backdropUrl = null,
    rating = 7.5,
    voteCount = 100,
    genreIds = emptyList(),
)

fun pageOf(
    vararg items: Title,
    page: Int = 1,
    totalPages: Int = 1,
    stale: Boolean = false,
) = TitlePage(items.toList(), page, totalPages, stale)

fun detailOf(summary: Title, seasons: List<SeasonSummary> = emptyList()) = TitleDetail(
    summary = summary,
    tagline = null,
    genres = emptyList(),
    runtimeMinutes = 120,
    seasonsCount = seasons.size.takeIf { it > 0 },
    seasons = seasons,
    cast = emptyList(),
    directors = emptyList(),
    videos = emptyList(),
    similar = emptyList(),
    stale = false,
)

fun seasonOf(number: Int) = SeasonDetail(
    number = number,
    name = "Saison $number",
    overview = "",
    episodes = listOf(Episode(1, "Épisode 1", "", null, 42, null)),
    stale = false,
)

fun failing(failure: CatalogFailure): Nothing = throw CatalogFailureException(failure)
