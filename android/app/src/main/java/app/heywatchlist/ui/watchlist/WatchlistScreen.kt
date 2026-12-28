package app.heywatchlist.ui.watchlist

import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.Title
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.FloatingTopBar
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIconButton
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.LargeTitle
import app.heywatchlist.ui.components.LocalPosterMarks
import app.heywatchlist.ui.components.LocalSkeletonPulse
import app.heywatchlist.ui.components.LocalHazeState
import app.heywatchlist.ui.components.POSTER_ASPECT_RATIO
import app.heywatchlist.ui.components.PosterMarks
import app.heywatchlist.ui.components.Skeleton
import app.heywatchlist.ui.components.StaleBanner
import app.heywatchlist.ui.components.TitleCard
import app.heywatchlist.ui.components.barsPadding
import app.heywatchlist.ui.components.glassEdge
import app.heywatchlist.ui.components.pressScale
import app.heywatchlist.ui.components.rememberPress
import app.heywatchlist.ui.components.rememberSkeletonPulse
import app.heywatchlist.ui.components.scrolledFraction
import app.heywatchlist.ui.components.statusBarHeight
import app.heywatchlist.ui.components.underBars
import app.heywatchlist.ui.discover.SectionTitle
import app.heywatchlist.ui.theme.CardRadius
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.theme.concentric

private val ThumbWidth = 64.dp

/** Largeur minimale d'une affiche des « Vus », comme dans un genre. */
private val MinCardWidth = 100.dp

/** Marge intérieure d'une ligne : l'affiche suit le coin de la carte ([concentric]). */
private val RowPadding = 10.dp
private const val META_SEPARATOR = " · "
private const val SKELETON_ROWS = 3

/** Les deux listes de l'onglet, au choix en tête. */
internal enum class WatchlistTab { ToWatch, Watched }

/**
 * Onglet Watchlist : « À voir », ou « Vus » en grille d'affiches. En mode Plex,
 * « À voir » sépare ce qui se regarde déjà (« Prêts à regarder ») de ce qui
 * attend. Seul un titre qui se regarde se marque « Vu » d'un geste ; pour un
 * titre en attente, cela se fait depuis sa fiche.
 */
@Composable
fun WatchlistScreen(viewModel: WatchlistViewModel, onOpenTitle: (Title) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    WatchlistContent(
        state = state,
        onRefresh = viewModel::refresh,
        onOpenTitle = onOpenTitle,
        onMarkWatched = { entry -> viewModel.setWatched(entry.toTitle(), watched = true) },
        onMarkSeasonsSeen = { entry -> viewModel.markSeasonsSeen(entry.id) },
    )
}

@Composable
internal fun WatchlistContent(
    state: WatchlistUiState,
    onRefresh: () -> Unit,
    onOpenTitle: (Title) -> Unit,
    onMarkWatched: (WatchlistEntry) -> Unit = {},
    onMarkSeasonsSeen: (WatchlistEntry) -> Unit = {},
    initialTab: WatchlistTab = WatchlistTab.ToWatch,
) {
    val gridState = rememberLazyGridState()
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    // Bord à bord : la liste passe sous la barre du haut et sous la barre d'onglets, qui la floutent.
    Box(modifier = Modifier.fillMaxSize()) {
        WatchlistGrid(state, tab, { tab = it }, gridState, onRefresh, onOpenTitle, onMarkWatched, onMarkSeasonsSeen)
        FloatingTopBar(revealed = { gridState.scrolledFraction() })
    }
}

@Composable
private fun WatchlistGrid(
    state: WatchlistUiState,
    tab: WatchlistTab,
    onSelectTab: (WatchlistTab) -> Unit,
    gridState: LazyGridState,
    onRefresh: () -> Unit,
    onOpenTitle: (Title) -> Unit,
    onMarkWatched: (WatchlistEntry) -> Unit,
    onMarkSeasonsSeen: (WatchlistEntry) -> Unit,
) {
    val (watched, toWatch) = state.entries.partition { it.watched }
    val pulse = rememberSkeletonPulse(active = !state.loaded)
    val onMarkSeen = { entry: WatchlistEntry ->
        if (entry.hasSeasonsToSee) onMarkSeasonsSeen(entry) else onMarkWatched(entry)
    }
    CompositionLocalProvider(LocalSkeletonPulse provides pulse) {
        HeyPullToRefresh(
            refreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
            indicatorTop = statusBarHeight() + 8.dp,
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = MinCardWidth),
                state = gridState,
                modifier = Modifier.fillMaxSize().underBars(LocalHazeState.current),
                contentPadding = barsPadding(horizontal = 16.dp, top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row(key = "title") {
                    LargeTitle(
                        title = stringResource(R.string.tab_watchlist),
                        refreshLabel = stringResource(R.string.action_refresh),
                        onRefresh = onRefresh,
                    )
                }
                if (state.offline) {
                    row(key = "offline") { StaleBanner(textRes = R.string.watchlist_offline) }
                }
                if (!state.loaded) {
                    row(key = "loading") { LoadingRows() }
                    return@LazyVerticalGrid
                }
                if (state.entries.isEmpty()) {
                    row(key = "empty") {
                        EmptyWatchlist(stringResource(if (state.plexMode) R.string.watchlist_empty else R.string.watchlist_empty_personal))
                    }
                    return@LazyVerticalGrid
                }
                row(key = "tabs") {
                    HeySegmented(
                        options = listOf(stringResource(R.string.watchlist_tab_to_watch), stringResource(R.string.watchlist_tab_watched)),
                        selectedIndex = tab.ordinal,
                        onSelect = { onSelectTab(WatchlistTab.entries[it]) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    )
                }
                when {
                    tab == WatchlistTab.Watched && watched.isEmpty() ->
                        row(key = "no-watched") { EmptyWatchlist(stringResource(R.string.watchlist_empty_watched)) }

                    tab == WatchlistTab.Watched -> items(watched, key = { it.key }) { entry -> WatchedCard(entry, onOpenTitle) }

                    toWatch.isEmpty() ->
                        row(key = "none-to-watch") { EmptyWatchlist(stringResource(R.string.watchlist_empty_to_watch)) }

                    state.plexMode -> {
                        val (ready, waiting) = toWatch.partition { it.readyToWatch }
                        section(R.string.watchlist_section_ready, ready, state.busy, onOpenTitle, onMarkSeen)
                        section(R.string.watchlist_section_waiting, waiting, state.busy, onOpenTitle, onMarkSeen = null)
                    }

                    else -> entryRows(toWatch, state.busy, onOpenTitle, onMarkSeen)
                }
            }
        }
    }
}

/** Élément sur toute la largeur de la grille. */
private fun LazyGridScope.row(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

/** Titre de section et ses lignes ; rien si elle est vide. */
private fun LazyGridScope.section(
    @StringRes heading: Int,
    entries: List<WatchlistEntry>,
    busy: Set<String>,
    onOpenTitle: (Title) -> Unit,
    onMarkSeen: ((WatchlistEntry) -> Unit)?,
) {
    if (entries.isEmpty()) return
    row(key = "section-$heading") {
        SectionTitle(text = stringResource(heading), modifier = Modifier.padding(top = 8.dp))
    }
    entryRows(entries, busy, onOpenTitle, onMarkSeen)
}

private fun LazyGridScope.entryRows(
    entries: List<WatchlistEntry>,
    busy: Set<String>,
    onOpenTitle: (Title) -> Unit,
    onMarkSeen: ((WatchlistEntry) -> Unit)?,
) {
    items(entries, key = { it.key }, span = { GridItemSpan(maxLineSpan) }) { entry ->
        EntryRow(
            entry = entry,
            busy = entry.key in busy,
            onClick = { onOpenTitle(entry.toTitle()) },
            onMarkWatched = onMarkSeen?.let { { it(entry) } },
        )
    }
}

/** Un titre vu : son affiche et le jour. Tout est vu ici : pas de pastille « Vu ». */
@Composable
private fun WatchedCard(entry: WatchlistEntry, onOpenTitle: (Title) -> Unit) {
    CompositionLocalProvider(LocalPosterMarks provides PosterMarks()) {
        TitleCard(
            title = entry.toTitle(),
            onClick = { onOpenTitle(entry.toTitle()) },
            caption = entry.watchedAt?.let { formatDay(it) },
        )
    }
}

/** Lignes squelettes aux mesures des vraies : rien ne saute à l'arrivée des titres. */
@Composable
private fun LoadingRows() {
    val loading = stringResource(R.string.status_loading)
    Column(
        modifier = Modifier.clearAndSetSemantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(SKELETON_ROWS) { EntryRowSkeleton() }
    }
}

@Composable
private fun EmptyWatchlist(text: String) {
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeyIcon(icon = HeyIcons.Bookmark, contentDescription = null, tint = HeyTheme.colors.primary, iconSize = 32.dp)
            HeyText(text = text, color = HeyTheme.colors.onBackgroundMuted, textAlign = TextAlign.Center)
        }
    }
}

/** Squelette d'une [EntryRow], à ses mesures (même carte, même vignette). */
@Composable
private fun EntryRowSkeleton() {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    val bar = HeyTheme.shapes.pill
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, glassEdge(colors), shape)
            .padding(RowPadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Skeleton(
            modifier = Modifier.width(ThumbWidth).aspectRatio(POSTER_ASPECT_RATIO),
            shape = concentric(CardRadius, RowPadding),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Skeleton(modifier = Modifier.fillMaxWidth(0.7f).height(14.dp), shape = bar)
            Skeleton(modifier = Modifier.fillMaxWidth(0.45f).height(12.dp), shape = bar)
            Skeleton(modifier = Modifier.width(88.dp).height(24.dp), shape = bar)
        }
    }
}

/**
 * Une ligne : vignette, titre, année et type, saisons, état de la demande.
 * Teinte translucide sans flou : la ligne se répète dans une liste qui défile.
 * [onMarkWatched] : bouton « Vu » à droite (titre qui se regarde).
 */
@Composable
private fun EntryRow(entry: WatchlistEntry, busy: Boolean, onClick: () -> Unit, onMarkWatched: (() -> Unit)?) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    val press = rememberPress()
    val kind = stringResource(if (entry.kind == MediaKind.Movie) R.string.kind_movie else R.string.kind_series)
    val meta = listOfNotNull(kind, entry.year?.toString(), seasonsLabel(entry)).joinToString(META_SEPARATOR)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(press)
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, glassEdge(colors), shape)
            .clickable(interactionSource = press.interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(RowPadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeyPoster(
            url = entry.posterUrl,
            modifier = Modifier.width(ThumbWidth).aspectRatio(POSTER_ASPECT_RATIO),
            shape = concentric(CardRadius, RowPadding),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HeyText(
                text = entry.title,
                style = HeyTheme.typography.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HeyText(
                text = meta,
                style = HeyTheme.typography.caption,
                color = colors.onBackgroundMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            StatePill(entry)
        }
        if (onMarkWatched != null) {
            HeyIconButton(
                icon = HeyIcons.Eye,
                contentDescription = stringResource(R.string.watchlist_mark_watched_title, entry.title),
                onClick = onMarkWatched,
                enabled = !busy,
            )
        }
    }
}
