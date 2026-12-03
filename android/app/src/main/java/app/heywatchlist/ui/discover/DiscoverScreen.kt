package app.heywatchlist.ui.discover

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.core.Genre
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.Shelf
import app.heywatchlist.core.Title
import app.heywatchlist.ui.components.ErrorPanel
import app.heywatchlist.ui.components.FloatingTopBar
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyChip
import app.heywatchlist.ui.components.HeyIconButton
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeySearchEntry
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.LargeTitle
import app.heywatchlist.ui.components.LocalHazeState
import app.heywatchlist.ui.components.LocalPosterMarks
import app.heywatchlist.ui.components.LocalSkeletonPulse
import app.heywatchlist.ui.components.OnScrim
import app.heywatchlist.ui.components.PosterBadges
import app.heywatchlist.ui.components.Scrim
import app.heywatchlist.ui.components.Skeleton
import app.heywatchlist.ui.components.StaleBanner
import app.heywatchlist.ui.components.TitleCard
import app.heywatchlist.ui.components.TitleCardSkeleton
import app.heywatchlist.ui.components.barsPadding
import app.heywatchlist.ui.components.pressScale
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.components.rememberPress
import app.heywatchlist.ui.components.rememberSkeletonPulse
import app.heywatchlist.ui.components.scrolledFraction
import app.heywatchlist.ui.components.statusBarHeight
import app.heywatchlist.ui.components.underBars
import app.heywatchlist.ui.components.unseen
import app.heywatchlist.ui.theme.HeyTheme
import kotlin.math.abs
import kotlinx.coroutines.delay

private val CardWidth = 124.dp
private const val HERO_COUNT = 6
private const val HERO_ASPECT_RATIO = 16f / 10f
private const val SKELETON_CARDS = 6

/**
 * Onglet Découvrir : recherche, carrousel des tendances, genres, puis les
 * rangées du catalogue. Les données viennent du [viewModel], qui survit au
 * changement d'onglet.
 */
@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    emptyWatchlist: Boolean,
    onOpenTitle: (Title) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenGenre: (Genre) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DiscoverContent(
        state = state,
        emptyWatchlist = emptyWatchlist,
        onRefresh = viewModel::refresh,
        onRetryShelf = viewModel::retry,
        onRetryGenres = viewModel::retryGenres,
        onOpenTitle = onOpenTitle,
        onOpenSearch = onOpenSearch,
        onOpenGenre = onOpenGenre,
    )
}

@Composable
internal fun DiscoverContent(
    state: DiscoverUiState,
    onRefresh: () -> Unit,
    onRetryShelf: (Shelf) -> Unit,
    onRetryGenres: () -> Unit,
    onOpenTitle: (Title) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenGenre: (Genre) -> Unit,
    emptyWatchlist: Boolean = false,
) {
    val loading = state.genres is GenresState.Loading || state.shelves.values.any { it is ShelfState.Loading }
    val pulse = rememberSkeletonPulse(active = loading)
    val listState = rememberLazyListState()
    val haze = LocalHazeState.current
    CompositionLocalProvider(LocalSkeletonPulse provides pulse) {
        // Bord à bord : la liste passe sous la barre du haut et sous la barre d'onglets, qui la floutent.
        Box(modifier = Modifier.fillMaxSize()) {
            HeyPullToRefresh(
                refreshing = state.refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
                indicatorTop = statusBarHeight() + 8.dp,
            ) {
                DiscoverList(
                    state = state,
                    emptyWatchlist = emptyWatchlist,
                    listState = listState,
                    onRefresh = onRefresh,
                    onRetryShelf = onRetryShelf,
                    onRetryGenres = onRetryGenres,
                    onOpenTitle = onOpenTitle,
                    onOpenSearch = onOpenSearch,
                    onOpenGenre = onOpenGenre,
                    modifier = Modifier.underBars(haze),
                )
            }
            // La recherche n'apparaît dans la barre qu'une fois le champ de l'en-tête passé dessous : jamais deux à la fois.
            val headerGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
            val animations = rememberAnimationsEnabled()
            FloatingTopBar(
                revealed = { listState.scrolledFraction() },
                actions = {
                    // Animations coupées dans l'accessibilité : la loupe apparaît d'un coup.
                    AnimatedVisibility(
                        visible = headerGone,
                        enter = if (animations) fadeIn() + scaleIn() else EnterTransition.None,
                        exit = if (animations) fadeOut() + scaleOut() else ExitTransition.None,
                    ) {
                        HeyIconButton(
                            icon = HeyIcons.Search,
                            contentDescription = stringResource(R.string.search_label),
                            onClick = onOpenSearch,
                        )
                    }
                },
            )
        }
    }
}

/** Grand titre de l'onglet et champ de recherche, en tête de la liste. */
@Composable
private fun DiscoverHeader(onRefresh: () -> Unit, onOpenSearch: () -> Unit) {
    Column(modifier = Modifier.screenPadding(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LargeTitle(
            title = stringResource(R.string.tab_discover),
            subtitle = stringResource(R.string.discover_subtitle),
            refreshLabel = stringResource(R.string.action_refresh),
            onRefresh = onRefresh,
        )
        HeySearchEntry(text = stringResource(R.string.search_placeholder), onClick = onOpenSearch)
    }
}

@Composable
private fun DiscoverList(
    state: DiscoverUiState,
    emptyWatchlist: Boolean,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onRetryShelf: (Shelf) -> Unit,
    onRetryGenres: () -> Unit,
    onOpenTitle: (Title) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenGenre: (Genre) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Les titres déjà vus ne sont pas proposés : ils restent trouvables par la recherche.
    val marks = LocalPosterMarks.current
    val shelfStates = remember(state.shelves, marks) {
        DiscoverShelves.associateWith { shelf ->
            when (val shelfState = state.shelf(shelf)) {
                is ShelfState.Loaded -> shelfState.copy(titles = shelfState.titles.unseen(marks))
                else -> shelfState
            }
        }
    }
    val personalTitles = remember(state.personal, marks) {
        PersonalRow.entries.associateWith { state.personal[it].orEmpty().unseen(marks) }
    }
    val trending = shelfStates.getValue(Shelf.TrendingWeek)
    val heroes = remember(trending) {
        (trending as? ShelfState.Loaded)?.titles.orEmpty().filter { it.backdropUrl != null }.take(HERO_COUNT)
    }
    // Une rangée lue mais vide (rien de lisible, ou tout vu) disparaît au lieu d'afficher un titre sans rien dessous.
    val personal = PersonalRow.entries.filter { personalTitles.getValue(it).isNotEmpty() }
    val shelves = DiscoverShelves.filter { (shelfStates.getValue(it) as? ShelfState.Loaded)?.titles?.isEmpty() != true }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = barsPadding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "header") { DiscoverHeader(onRefresh, onOpenSearch) }
        if (state.isStale) {
            item(key = "stale") { StaleBanner(modifier = Modifier.screenPadding()) }
        }
        if (trending is ShelfState.Loading || heroes.isNotEmpty()) {
            item(key = "hero") {
                if (heroes.isEmpty()) HeroSkeleton() else HeroCarousel(heroes, onOpenTitle)
            }
        }
        item(key = "genres") { GenresSection(state.genres, onOpenGenre, onRetryGenres) }
        if (state.forYouPending && PersonalRow.ForYou !in personal) {
            item(key = PersonalRow.ForYou.name) {
                ShelfRow(heading = stringResource(R.string.shelf_for_you), state = ShelfState.Loading, onOpen = onOpenTitle, onRetry = {}, caption = ::mixedCaption)
            }
        }
        // Rien à proposer faute de watchlist : la place des rangées personnelles explique comment en avoir.
        if (emptyWatchlist && !state.forYouPending && PersonalRow.ForYou !in personal) {
            item(key = "start") { StartCard(modifier = Modifier.screenPadding()) }
        }
        items(personal, key = { it.name }) { row ->
            ShelfRow(
                heading = stringResource(personalTitleRes(row)),
                state = ShelfState.Loaded(personalTitles.getValue(row), stale = false),
                onOpen = onOpenTitle,
                onRetry = {},
                caption = ::mixedCaption,
            )
        }
        items(shelves, key = { it.name }) { shelf ->
            ShelfRow(
                heading = stringResource(shelfTitleRes(shelf)),
                state = shelfStates.getValue(shelf),
                onOpen = onOpenTitle,
                onRetry = { onRetryShelf(shelf) },
                caption = { title, kind -> shelfCaption(shelf, title, kind) },
            )
        }
    }
}

/** Watchlist vide : comment recevoir des suggestions. */
@Composable
private fun StartCard(modifier: Modifier = Modifier) {
    GlassSurface(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HeyText(text = stringResource(R.string.discover_start_title), style = HeyTheme.typography.label)
            HeyText(text = stringResource(R.string.discover_start_body), color = HeyTheme.colors.onBackgroundMuted)
        }
    }
}

@Composable
private fun HeroSkeleton() {
    Skeleton(
        modifier = Modifier.screenPadding().fillMaxWidth().aspectRatio(HERO_ASPECT_RATIO),
        shape = HeyTheme.shapes.card,
    )
}

@Composable
private fun HeroCarousel(titles: List<Title>, onOpen: (Title) -> Unit) {
    val pagerState = rememberPagerState(pageCount = { titles.size })
    // Le carrousel avance seul toutes les HERO_AUTO_SCROLL_MS ; il s'arrête au toucher (le délai repart
    // de zéro quand on le lâche) et n'avance pas sans animations système.
    val dragged by pagerState.interactionSource.collectIsDraggedAsState()
    val animations = rememberAnimationsEnabled()
    LaunchedEffect(titles.size, dragged, animations) {
        if (titles.size < 2 || dragged || !animations) return@LaunchedEffect
        while (true) {
            delay(HERO_AUTO_SCROLL_MS)
            pagerState.animateScrollToPage((pagerState.currentPage + 1) % titles.size)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            pageSpacing = 12.dp,
            key = { titles.getOrNull(it)?.key ?: it },
        ) { page ->
            HeroCard(
                title = titles[page],
                onOpen = onOpen,
                // Les affiches voisines reculent un peu : lu au dessin, sans recomposer.
                modifier = Modifier.graphicsLayer {
                    val distance = abs(pagerState.getOffsetDistanceInPages(page)).coerceAtMost(1f)
                    val scale = 1f - HERO_SIDE_SHRINK * distance
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - 0.35f * distance
                },
            )
        }
        if (titles.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                titles.indices.forEach { index ->
                    val current = index == pagerState.currentPage
                    // La page affichée s'allonge en pastille.
                    val width by animateDpAsState(
                        targetValue = if (current) 20.dp else 6.dp,
                        animationSpec = if (animations) spring<Dp>(stiffness = Spring.StiffnessMediumLow) else snap<Dp>(),
                        label = "hero-dot",
                    )
                    Box(
                        modifier = Modifier
                            .size(width = width, height = 6.dp)
                            .clip(CircleShape)
                            .background(if (current) HeyTheme.colors.primary else HeyTheme.colors.onBackgroundMuted.copy(alpha = 0.5f)),
                    )
                }
            }
        }
    }
}

/** Fond du titre, avec son nom et sa note sur un dégradé sombre (jamais directement sur l'image). */
@Composable
private fun HeroCard(title: Title, onOpen: (Title) -> Unit, modifier: Modifier = Modifier) {
    val meta = listOfNotNull(kindLabel(title.kind), title.year?.toString()).joinToString(META_SEPARATOR)
    val shape = HeyTheme.shapes.card
    val press = rememberPress()
    Box(
        modifier = modifier
            .pressScale(press)
            .fillMaxWidth()
            .aspectRatio(HERO_ASPECT_RATIO)
            .clip(shape)
            .clickable(
                interactionSource = press.interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = { onOpen(title) },
            ),
    ) {
        HeyPoster(url = title.backdropUrl, modifier = Modifier.fillMaxSize(), shape = RectangleShape)
        Scrim(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(HERO_SCRIM_HEIGHT))
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HeyText(
                text = title.title,
                style = HeyTheme.typography.headline,
                color = OnScrim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeyText(text = meta, style = HeyTheme.typography.caption, color = OnScrim)
                RatingBadge(rating = title.rating, voteCount = title.voteCount, color = OnScrim)
            }
        }
        // Mêmes pastilles que sur les affiches.
        PosterBadges(title, modifier = Modifier.align(Alignment.TopStart).padding(16.dp))
        // Reflet du verre sur le bord de la carte, par-dessus l'image.
        Box(modifier = Modifier.matchParentSize().border(1.dp, HeroEdge, shape))
    }
}

private const val HERO_AUTO_SCROLL_MS = 5_000L
private const val HERO_SCRIM_HEIGHT = 0.7f
private const val HERO_SIDE_SHRINK = 0.06f
private val HeroEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.06f)))

@Composable
private fun GenresSection(state: GenresState, onOpenGenre: (Genre) -> Unit, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(text = stringResource(R.string.discover_genres), modifier = Modifier.screenPadding())
        when (state) {
            GenresState.Loading -> {
                val loading = stringResource(R.string.status_loading)
                Row(
                    modifier = Modifier.screenPadding().semantics { contentDescription = loading },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(3) { Skeleton(modifier = Modifier.size(width = 96.dp, height = 48.dp), shape = CircleShape) }
                }
            }

            is GenresState.Loaded -> LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.genres, key = { it.id }) { genre ->
                    HeyChip(text = genre.name, onClick = { onOpenGenre(genre) })
                }
            }

            is GenresState.Failed -> ErrorPanel(state.failure, onRetry, Modifier.screenPadding())
        }
    }
}

/** Une rangée de titres. [caption] : légende d'un titre, à partir de son type en toutes lettres. */
@Composable
private fun ShelfRow(
    heading: String,
    state: ShelfState,
    onOpen: (Title) -> Unit,
    onRetry: () -> Unit,
    caption: (Title, kindLabel: String) -> String?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(text = heading, modifier = Modifier.screenPadding())
        when (state) {
            ShelfState.Loading -> {
                val loading = stringResource(R.string.status_loading)
                LazyRow(
                    modifier = Modifier.semantics { contentDescription = loading },
                    contentPadding = PaddingValues(horizontal = ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    userScrollEnabled = false,
                ) {
                    items(count = SKELETON_CARDS) { TitleCardSkeleton(modifier = Modifier.width(CardWidth)) }
                }
            }

            is ShelfState.Loaded -> {
                val movieLabel = kindLabel(MediaKind.Movie)
                val seriesLabel = kindLabel(MediaKind.Tv)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.titles, key = { it.key }) { title ->
                        val kind = if (title.kind == MediaKind.Movie) movieLabel else seriesLabel
                        TitleCard(
                            title = title,
                            onClick = { onOpen(title) },
                            modifier = Modifier.width(CardWidth),
                            caption = caption(title, kind),
                        )
                    }
                }
            }

            is ShelfState.Failed -> ErrorPanel(state.failure, onRetry, Modifier.screenPadding())
        }
    }
}

/**
 * Légende sous l'affiche : la date de sortie pour « À venir », le type pour les
 * tendances (qui mêlent films et séries), sinon l'année.
 */
private fun shelfCaption(shelf: Shelf, title: Title, kindLabel: String): String? = when (shelf) {
    Shelf.UpcomingMovies -> formatDate(title.releaseDate) ?: title.year?.toString()
    Shelf.TrendingWeek -> mixedCaption(title, kindLabel)
    else -> title.year?.toString()
}

/** Légende d'une rangée qui mêle films et séries : le type, puis l'année. */
private fun mixedCaption(title: Title, kindLabel: String): String =
    listOfNotNull(kindLabel, title.year?.toString()).joinToString(META_SEPARATOR)

@StringRes
private fun personalTitleRes(row: PersonalRow): Int = when (row) {
    PersonalRow.ForYou -> R.string.shelf_for_you
    PersonalRow.RecentlyOnPlex -> R.string.shelf_recently_on_plex
}

@StringRes
private fun shelfTitleRes(shelf: Shelf): Int = when (shelf) {
    Shelf.TrendingWeek -> R.string.shelf_trending
    Shelf.NowPlayingMovies -> R.string.shelf_now_playing
    Shelf.UpcomingMovies -> R.string.shelf_upcoming
    Shelf.OnTheAirSeries -> R.string.shelf_on_the_air
    Shelf.TopRatedMovies -> R.string.shelf_top_rated_movies
    Shelf.TopRatedSeries -> R.string.shelf_top_rated_series
}
