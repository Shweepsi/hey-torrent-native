package app.heywatchlist.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.core.Genre
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.Title
import app.heywatchlist.ui.components.BottomFade
import app.heywatchlist.ui.components.BottomFadeHeight
import app.heywatchlist.ui.components.ErrorPanel
import app.heywatchlist.ui.components.FloatingTopBar
import app.heywatchlist.ui.components.HeyIconButton
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeySpinner
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.LargeTitle
import app.heywatchlist.ui.components.LocalHazeState
import app.heywatchlist.ui.components.LocalPosterMarks
import app.heywatchlist.ui.components.LocalSkeletonPulse
import app.heywatchlist.ui.components.StaleBanner
import app.heywatchlist.ui.components.TitleCard
import app.heywatchlist.ui.components.TitleCardSkeleton
import app.heywatchlist.ui.components.barsPadding
import app.heywatchlist.ui.components.navigationBarHeight
import app.heywatchlist.ui.components.rememberSkeletonPulse
import app.heywatchlist.ui.components.scrolledFraction
import app.heywatchlist.ui.components.underBars
import app.heywatchlist.ui.components.unseen
import app.heywatchlist.ui.theme.HeyTheme

private val MinCardWidth = 104.dp
private const val SKELETON_CARDS = 9

/** Les titres d'un genre, en films ou en séries, dans une grille qui se prolonge au défilement. */
@Composable
fun GenreScreen(genre: Genre, viewModel: GenreViewModel, onBack: () -> Unit, onOpenTitle: (Title) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    GenreContent(
        genre = genre,
        state = state,
        onBack = onBack,
        onSelect = viewModel::select,
        onRetry = viewModel::retry,
        onLoadMore = viewModel::loadMore,
        onOpenTitle = onOpenTitle,
    )
}

@Composable
internal fun GenreContent(
    genre: Genre,
    state: GenreUiState,
    onBack: () -> Unit,
    onSelect: (MediaKind) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenTitle: (Title) -> Unit,
) {
    val pulse = rememberSkeletonPulse(active = state.list is GenreListState.Loading)
    // Films ou séries : chaque liste repart du haut.
    val gridState = rememberSaveable(state.kind, saver = LazyGridState.Saver) { LazyGridState() }
    val haze = LocalHazeState.current
    val list = state.list
    val marks = LocalPosterMarks.current
    val unseenTitles = remember(list, marks) { (list as? GenreListState.Loaded)?.titles.orEmpty().unseen(marks) }
    val loading = stringResource(R.string.status_loading)
    CompositionLocalProvider(LocalSkeletonPulse provides pulse) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (list is GenreListState.Loaded) {
                NearEndEffect(gridState = gridState, key = list.titles.size, onNearEnd = onLoadMore)
            }
            // Comme les onglets et la fiche : le grand titre et le choix Films / Séries sont en tête
            // de la grille et défilent avec elle ; seul le retour flotte, sur un fondu de verre.
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = MinCardWidth),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .underBars(haze)
                    .then(if (list is GenreListState.Loading) Modifier.semantics { contentDescription = loading } else Modifier),
                contentPadding = barsPadding(horizontal = 16.dp, bottom = 16.dp, topBar = true),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                userScrollEnabled = list is GenreListState.Loaded,
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    GenreHeader(genre = genre, kind = state.kind, onSelect = onSelect)
                }
                when (list) {
                    GenreListState.Loading -> items(count = SKELETON_CARDS) {
                        TitleCardSkeleton(modifier = Modifier.fillMaxWidth())
                    }

                    is GenreListState.Failed -> item(key = "failed", span = { GridItemSpan(maxLineSpan) }) {
                        ErrorPanel(list.failure, onRetry)
                    }

                    is GenreListState.Loaded -> if (list.titles.isEmpty()) {
                        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                            // Côté séries, une page vide est aussi un genre qui n'a pas d'équivalent.
                            val message = if (state.kind == MediaKind.Tv) R.string.genre_no_series else R.string.genre_no_titles
                            HeyText(
                                text = stringResource(message),
                                color = HeyTheme.colors.onBackgroundMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            )
                        }
                    } else {
                        // Les titres déjà vus ne sont pas proposés ; la page suivante vient quand même.
                        loadedItems(list, unseenTitles, onLoadMore, onOpenTitle)
                    }
                }
            }
            BottomFade(
                height = navigationBarHeight() + BottomFadeHeight,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            FloatingTopBar(
                revealed = { gridState.scrolledFraction() },
                navigation = {
                    HeyIconButton(
                        icon = HeyIcons.Back,
                        contentDescription = stringResource(R.string.action_back),
                        onClick = onBack,
                    )
                },
            )
        }
    }
}

/** Grand titre du genre et choix Films / Séries, en tête de la grille. */
@Composable
private fun GenreHeader(genre: Genre, kind: MediaKind, onSelect: (MediaKind) -> Unit) {
    val kinds = listOf(MediaKind.Movie, MediaKind.Tv)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LargeTitle(title = genre.name)
        HeySegmented(
            options = listOf(stringResource(R.string.kind_movies), stringResource(R.string.kind_series_plural)),
            selectedIndex = kinds.indexOf(kind),
            onSelect = { onSelect(kinds[it]) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun LazyGridScope.loadedItems(
    list: GenreListState.Loaded,
    titles: List<Title>,
    onLoadMore: () -> Unit,
    onOpenTitle: (Title) -> Unit,
) {
    if (list.stale) {
        item(key = "stale", span = { GridItemSpan(maxLineSpan) }) { StaleBanner() }
    }
    items(titles, key = { it.key }) { title ->
        TitleCard(
            title = title,
            onClick = { onOpenTitle(title) },
            modifier = Modifier.fillMaxWidth(),
            caption = title.year?.toString(),
        )
    }
    if (list.loadingMore) {
        item(key = "loading-more", span = { GridItemSpan(maxLineSpan) }) {
            Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                HeySpinner(description = stringResource(R.string.status_loading))
            }
        }
    }
    list.moreFailure?.let { failure ->
        item(key = "more-failure", span = { GridItemSpan(maxLineSpan) }) {
            ErrorPanel(failure = failure, onRetry = onLoadMore)
        }
    }
}
