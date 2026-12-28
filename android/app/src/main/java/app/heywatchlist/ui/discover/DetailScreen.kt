package app.heywatchlist.ui.discover

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.core.CastMember
import app.heywatchlist.core.Episode
import app.heywatchlist.core.MediaKind
import app.heywatchlist.core.PlexLinks
import app.heywatchlist.core.SeasonSummary
import app.heywatchlist.core.Title
import app.heywatchlist.core.TitleDetail
import app.heywatchlist.core.Video
import app.heywatchlist.core.WatchOptions
import app.heywatchlist.core.WatchProvider
import app.heywatchlist.core.WatchlistEntry
import app.heywatchlist.ui.components.BottomFade
import app.heywatchlist.ui.components.BottomFadeHeight
import app.heywatchlist.ui.components.ErrorPanel
import app.heywatchlist.ui.components.FloatingTopBar
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIconButton
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.LocalHazeState
import app.heywatchlist.ui.components.LocalSkeletonPulse
import app.heywatchlist.ui.components.POSTER_ASPECT_RATIO
import app.heywatchlist.ui.components.Skeleton
import app.heywatchlist.ui.components.StaleBanner
import app.heywatchlist.ui.components.TitleCard
import app.heywatchlist.ui.components.TopBarHeight
import app.heywatchlist.ui.components.navigationBarHeight
import app.heywatchlist.ui.components.pressScale
import app.heywatchlist.ui.components.rememberPress
import app.heywatchlist.ui.components.rememberSkeletonPulse
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.DetailStatePill
import app.heywatchlist.ui.watchlist.SeasonSheet
import app.heywatchlist.ui.watchlist.WatchlistPanel
import app.heywatchlist.ui.watchlist.WatchlistUiState
import app.heywatchlist.ui.watchlist.WatchlistViewModel
import app.heywatchlist.ui.watchlist.watchlistKey
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val BackdropHeight = 300.dp
private val BackdropHeightWithoutImage = 190.dp
private val PosterWidth = 112.dp
private val SectionGap = 24.dp
private val CardWidth = 124.dp
private val AmbientBlur = 72.dp
private const val PARALLAX = 0.45f

/**
 * Masque du fond du titre : opaque en haut, puis un fondu en courbe douce
 * jusqu'à transparent en bas, où la fiche reprend sur le fond d'ambiance. Un
 * fondu linéaire à deux points laissait voir une marche.
 */
private val BackdropMask = Brush.verticalGradient(
    0f to Color.Black,
    0.42f to Color.Black,
    0.58f to Color.Black.copy(alpha = 0.86f),
    0.72f to Color.Black.copy(alpha = 0.58f),
    0.85f to Color.Black.copy(alpha = 0.27f),
    0.94f to Color.Black.copy(alpha = 0.08f),
    1f to Color.Transparent,
)
private const val EXPANDED_CHEVRON_DEGREES = 180f

/**
 * Fiche plein écran d'un film ou d'une série, dans le thème du téléphone : le
 * fond du titre se fond dans le fond d'ambiance (l'affiche floutée), sous le
 * texte. Une barre flottante (retour, puis nom du titre) apparaît en verre
 * quand la fiche défile sous elle.
 */
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    watchlist: WatchlistViewModel,
    onBack: () -> Unit,
    onOpenTitle: (Title) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val watchlistState by watchlist.uiState.collectAsStateWithLifecycle()
    DetailContent(
        state = state,
        watchlist = watchlistState,
        onBack = onBack,
        onOpenTitle = onOpenTitle,
        onRetry = viewModel::retry,
        onToggleSeason = viewModel::toggleSeason,
        onRetrySeason = viewModel::retrySeason,
        onAddToWatchlist = { seasons -> watchlist.add(state.preview, seasons) },
        onRemoveFromWatchlist = { watchlist.remove(state.preview.kind, state.preview.id) },
        onSetWatched = { watched -> watchlist.setWatched(state.preview, watched) },
        onMarkSeasonsSeen = { watchlist.markSeasonsSeen(state.preview.id) },
    )
}

@Composable
internal fun DetailContent(
    state: DetailUiState,
    watchlist: WatchlistUiState,
    onBack: () -> Unit,
    onOpenTitle: (Title) -> Unit,
    onRetry: () -> Unit,
    onToggleSeason: (Int) -> Unit,
    onRetrySeason: (Int) -> Unit,
    onAddToWatchlist: (seasons: List<Int>?) -> Unit,
    onRemoveFromWatchlist: () -> Unit,
    onSetWatched: (watched: Boolean) -> Unit = {},
    onMarkSeasonsSeen: () -> Unit = {},
) {
    // Fond opaque : pas de décor à flouter derrière, le verre devient une surface sans flou.
    CompositionLocalProvider(LocalHazeState provides null) {
        val pulse = rememberSkeletonPulse(active = state is DetailUiState.Loading)
        CompositionLocalProvider(LocalSkeletonPulse provides pulse) {
            val listState = rememberLazyListState()
            // Flou propre à la fiche : la barre du haut floute le fond d'ambiance (plan 0) et la fiche (plan 1).
            val barHaze = rememberHazeState()
            val density = LocalDensity.current
            val revealStart = with(density) { (BackdropHeight - TopBarHeight * 2).toPx() }
            val revealLength = with(density) { TopBarHeight.toPx() }
            var picking by rememberSaveable(state.preview.key) { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxSize().background(HeyTheme.colors.background)) {
                AmbientArtwork(
                    url = state.posterUrl() ?: state.backdropUrl(),
                    modifier = Modifier.hazeSource(barHaze, zIndex = 0f),
                )
                DetailList(
                    state = state,
                    listState = listState,
                    modifier = Modifier.hazeSource(barHaze, zIndex = 1f),
                    watchlist = watchlist,
                    onOpenTitle = onOpenTitle,
                    onRetry = onRetry,
                    onToggleSeason = onToggleSeason,
                    onRetrySeason = onRetrySeason,
                    onAddToWatchlist = onAddToWatchlist,
                    onRemoveFromWatchlist = onRemoveFromWatchlist,
                    onChooseSeasons = { picking = true },
                    onSetWatched = onSetWatched,
                    onMarkSeasonsSeen = onMarkSeasonsSeen,
                )
                // Le verre n'apparaît qu'une fois le fond du titre passé sous la barre.
                val revealed = {
                    if (listState.firstVisibleItemIndex > 0) {
                        1f
                    } else {
                        ((listState.firstVisibleItemScrollOffset - revealStart) / revealLength).coerceIn(0f, 1f)
                    }
                }
                BottomFade(
                    height = navigationBarHeight() + BottomFadeHeight,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    hazeState = barHaze,
                )
                FloatingTopBar(
                    revealed = revealed,
                    hazeState = barHaze,
                    navigation = {
                        HeyIconButton(
                            icon = HeyIcons.Back,
                            contentDescription = stringResource(R.string.action_back),
                            onClick = onBack,
                        )
                    },
                )
            }
            val seasons = state.seasonChoices().orEmpty()
            if (picking && seasons.isNotEmpty()) {
                val key = watchlistKey(state.preview.kind, state.preview.id)
                SeasonSheet(
                    seasons = seasons,
                    initial = watchlist.entryFor(state.preview.kind, state.preview.id)?.seasons,
                    busy = key in watchlist.busy,
                    onSubmit = onAddToWatchlist,
                    onDismiss = { picking = false },
                )
            }
        }
    }
}

/** Saisons à choisir : `null` pendant le chargement ; en échec, aucune (la série se demande entière). */
private fun DetailUiState.seasonChoices(): List<SeasonSummary>? = when (this) {
    is DetailUiState.Loaded -> detail.seasons.distinctBy { it.number }
    is DetailUiState.Failed -> emptyList()
    is DetailUiState.Loading -> null
}

/**
 * Fond de toute la fiche : l'affiche du titre, très floutée et voilée, qui
 * teinte la page à ses couleurs. Elle ne défile pas : le flou n'est calculé
 * qu'une fois, pas à chaque image du défilement.
 *
 * Avant Android 12, `blur` ne fait rien : l'affiche nette gênerait la lecture,
 * la fiche garde le fond uni.
 */
@Composable
private fun AmbientArtwork(url: String?, modifier: Modifier = Modifier) {
    val background = HeyTheme.colors.background
    Box(modifier = modifier.fillMaxSize()) {
        if (url != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            HeyPoster(
                url = url,
                modifier = Modifier.fillMaxSize().blur(AmbientBlur, BlurredEdgeTreatment.Rectangle),
                shape = RectangleShape,
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to background.copy(alpha = 0.5f),
                    0.5f to background.copy(alpha = 0.7f),
                    1f to background.copy(alpha = 0.86f),
                ),
            ),
        )
    }
}

@Composable
private fun DetailList(
    state: DetailUiState,
    listState: LazyListState,
    modifier: Modifier,
    watchlist: WatchlistUiState,
    onOpenTitle: (Title) -> Unit,
    onRetry: () -> Unit,
    onToggleSeason: (Int) -> Unit,
    onRetrySeason: (Int) -> Unit,
    onAddToWatchlist: (seasons: List<Int>?) -> Unit,
    onRemoveFromWatchlist: () -> Unit,
    onChooseSeasons: () -> Unit,
    onSetWatched: (watched: Boolean) -> Unit,
    onMarkSeasonsSeen: () -> Unit,
) {
    val entry = watchlist.entryFor(state.preview.kind, state.preview.id)
    val busy = watchlistKey(state.preview.kind, state.preview.id) in watchlist.busy
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomInset + SectionGap),
    ) {
        item(key = "header") {
            DetailHeader(
                title = state.preview,
                detail = (state as? DetailUiState.Loaded)?.detail,
                posterUrl = state.posterUrl(),
                backdropUrl = state.backdropUrl(),
                loading = state is DetailUiState.Loading,
                entry = entry,
                // Lu au dessin seulement : le défilement ne recompose pas l'en-tête.
                scrollOffset = { if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset else 0 },
            )
        }
        item(key = "watchlist") {
            WatchlistPanel(
                title = state.preview,
                entry = entry,
                seasons = state.seasonChoices(),
                busy = busy,
                onAdd = onAddToWatchlist,
                onRemove = onRemoveFromWatchlist,
                onChooseSeasons = onChooseSeasons,
                modifier = Modifier.screenPadding().padding(top = SectionGap),
                onSetWatched = onSetWatched,
                onMarkSeasonsSeen = onMarkSeasonsSeen,
            )
        }
        when (state) {
            is DetailUiState.Loading -> item(key = "loading") { DetailSkeleton() }
            is DetailUiState.Failed -> item(key = "failed") {
                ErrorPanel(state.failure, onRetry, Modifier.screenPadding().padding(top = SectionGap))
            }

            is DetailUiState.Loaded -> loadedSections(
                state = state,
                onOpenTitle = onOpenTitle,
                onToggleSeason = onToggleSeason,
                onRetrySeason = onRetrySeason,
                // Série à voir : ses saisons se changent à côté de leur liste.
                onEditSeasons = { if (!busy) onChooseSeasons() }.takeIf { entry != null && !entry.watched },
            )
        }
    }
}

private fun LazyListScope.loadedSections(
    state: DetailUiState.Loaded,
    onOpenTitle: (Title) -> Unit,
    onToggleSeason: (Int) -> Unit,
    onRetrySeason: (Int) -> Unit,
    onEditSeasons: (() -> Unit)?,
) {
    val detail = state.detail
    if (detail.stale) {
        item(key = "stale") { StaleBanner(Modifier.screenPadding().padding(top = SectionGap)) }
    }
    item(key = "overview") { OverviewSection(detail, Modifier.padding(top = SectionGap)) }
    // Plateformes : compte libre seulement (le cœur ne les donne pas en mode Plex).
    val plexLink = state.plexLink.takeIf { detail.summary.onPlex }
    if (detail.watch != null || detail.trailer != null || plexLink != null) {
        item(key = "watch") {
            WatchSection(detail.watch, detail.trailer, plexLink, Modifier.padding(top = SectionGap))
        }
    }

    val seasons = detail.seasons.distinctBy { it.number }
    if (detail.summary.kind == MediaKind.Tv && seasons.isNotEmpty()) {
        item(key = "seasons-title") { SeasonsTitle(onEditSeasons) }
        seasons.forEach { season -> seasonItems(season, state, onToggleSeason, onRetrySeason) }
    }

    if (detail.cast.isNotEmpty()) {
        item(key = "cast") { CastSection(detail.cast, Modifier.padding(top = SectionGap)) }
    }
    if (detail.collection.isNotEmpty()) {
        item(key = "collection") {
            TitlesSection(R.string.detail_collection, detail.collection, onOpenTitle, Modifier.padding(top = SectionGap))
        }
    }
    if (detail.similar.isNotEmpty()) {
        item(key = "similar") {
            TitlesSection(R.string.detail_similar, detail.similar, onOpenTitle, Modifier.padding(top = SectionGap))
        }
    }
}

/** « Saisons », et « Modifier » à droite quand la série est dans la watchlist ([onEdit]). */
@Composable
private fun SeasonsTitle(onEdit: (() -> Unit)?) {
    if (onEdit == null) {
        SectionTitle(
            text = stringResource(R.string.detail_seasons_title),
            modifier = Modifier.screenPadding().padding(top = SectionGap, bottom = 4.dp),
        )
        return
    }
    val label = stringResource(R.string.watchlist_edit_seasons)
    // Le bouton, plus haut que le titre, prend sur l'écart entre sections.
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ScreenPadding, top = SectionGap / 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(text = stringResource(R.string.detail_seasons_title), modifier = Modifier.weight(1f))
        HeyButton(
            text = stringResource(R.string.watchlist_edit),
            kind = HeyButtonKind.Link,
            compact = true,
            modifier = Modifier.semantics { contentDescription = label },
            onClick = onEdit,
        )
    }
}

/** Une saison, et ses épisodes si elle est ouverte. */
private fun LazyListScope.seasonItems(
    season: SeasonSummary,
    state: DetailUiState.Loaded,
    onToggleSeason: (Int) -> Unit,
    onRetrySeason: (Int) -> Unit,
) {
    val expanded = state.expandedSeason == season.number
    val prefix = "season-${season.number}"
    item(key = prefix) { SeasonRow(season, expanded, onClick = { onToggleSeason(season.number) }) }
    if (!expanded) return
    when (val episodes = state.seasons[season.number]) {
        null, SeasonState.Loading -> item(key = "$prefix-loading") { EpisodesSkeleton() }
        is SeasonState.Failed -> item(key = "$prefix-failed") {
            ErrorPanel(episodes.failure, { onRetrySeason(season.number) }, Modifier.screenPadding().padding(vertical = 8.dp))
        }

        is SeasonState.Loaded -> {
            if (episodes.season.stale) {
                item(key = "$prefix-stale") { StaleBanner(Modifier.screenPadding().padding(vertical = 8.dp)) }
            }
            val overview = episodes.season.overview
            if (overview.isNotBlank()) {
                item(key = "$prefix-overview") {
                    HeyText(
                        text = overview,
                        color = HeyTheme.colors.onBackgroundMuted,
                        modifier = Modifier.screenPadding().padding(vertical = 8.dp),
                    )
                }
            }
            if (episodes.season.episodes.isEmpty()) {
                item(key = "$prefix-empty") {
                    HeyText(
                        text = stringResource(R.string.detail_no_episodes),
                        color = HeyTheme.colors.onBackgroundMuted,
                        modifier = Modifier.screenPadding().padding(vertical = 8.dp),
                    )
                }
            } else {
                itemsIndexed(episodes.season.episodes, key = { index, _ -> "$prefix-episode-$index" }) { _, episode ->
                    EpisodeRow(episode)
                }
            }
        }
    }
}

/**
 * Fond du titre, qui défile moins vite que la page (parallaxe) et s'efface vers
 * le bas dans le fond de la fiche, avec l'affiche, le nom, l'année, la durée
 * (film) ou les saisons (série), les genres et la note.
 */
@Composable
private fun DetailHeader(
    title: Title,
    detail: TitleDetail?,
    posterUrl: String?,
    backdropUrl: String?,
    loading: Boolean,
    entry: WatchlistEntry?,
    scrollOffset: () -> Int,
) {
    val colors = HeyTheme.colors
    val meta = buildList {
        add(kindLabel(title.kind))
        title.year?.let { add(it.toString()) }
        detail?.seasonsCount?.takeIf { it > 0 && title.kind == MediaKind.Tv }
            ?.let { add(pluralString(R.plurals.detail_seasons, it, it)) }
        detail?.runtimeMinutes?.takeIf { it > 0 && title.kind == MediaKind.Movie }?.let { add(runtimeLabel(it)) }
    }.joinToString(META_SEPARATOR)
    Column {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // Hauteur gardée pendant le chargement : la fiche peut apporter le fond qui manquait à la liste.
                    .height(if (backdropUrl != null || loading) BackdropHeight else BackdropHeightWithoutImage),
            ) {
                // Sans adresse (fiche ouverte depuis la Watchlist, qui n'a que l'affiche), rien :
                // un pictogramme puis l'image clignotait.
                if (backdropUrl != null) {
                    HeyPoster(
                        url = backdropUrl,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationY = scrollOffset() * PARALLAX
                                // Rendu à part pour que le masque ne touche que l'image.
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(brush = BackdropMask, blendMode = BlendMode.DstIn)
                            },
                        shape = RectangleShape,
                    )
                }
                // Voile du haut seulement, sous la barre d'état et la barre flottante. Rien en
                // bas : un voile qui s'arrêtait au bord du fond y dessinait une ligne nette.
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to colors.background.copy(alpha = 0.55f),
                            0.3f to Color.Transparent,
                        ),
                    ),
                )
            }
            Row(
                modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                HeyPoster(
                    url = posterUrl,
                    modifier = Modifier
                        .width(PosterWidth)
                        .aspectRatio(POSTER_ASPECT_RATIO)
                        // Ombre douce : le filet du thème, posé par HeyPoster, détache déjà l'affiche.
                        .shadow(elevation = 8.dp, shape = HeyTheme.shapes.poster),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeyText(
                        text = title.title,
                        style = HeyTheme.typography.headline,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    HeyText(text = meta, style = HeyTheme.typography.caption, color = colors.onBackgroundMuted)
                    if (loading) {
                        GenresSkeleton()
                    } else if (detail != null && detail.genres.isNotEmpty()) {
                        HeyText(
                            text = genresLine(detail.genres.map { it.name }),
                            style = HeyTheme.typography.caption,
                            color = colors.onBackgroundMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    RatingBadge(rating = title.rating, voteCount = title.voteCount, outOfTen = false)
                    DetailStatePill(entry = entry, onPlex = title.onPlex)
                }
            }
        }
    }
}

/** Place des genres pendant le chargement, à la hauteur d'une ligne : rien ne bouge ensuite. */
@Composable
private fun GenresSkeleton() {
    val line = with(LocalDensity.current) { HeyTheme.typography.caption.lineHeight.toDp() }
    Box(modifier = Modifier.height(line), contentAlignment = Alignment.CenterStart) {
        Skeleton(modifier = Modifier.width(120.dp).height(12.dp), shape = HeyTheme.shapes.button)
    }
}

/** Images de la fiche : celles de la liste d'où l'on vient, sinon celles de la fiche. */
private fun DetailUiState.posterUrl(): String? = artwork.posterUrl ?: preview.posterUrl

private fun DetailUiState.backdropUrl(): String? = artwork.backdropUrl ?: preview.backdropUrl

/**
 * Ouvre le titre dans l'app Plex (lien `plex:`, adressé à l'app Plex) ; sans
 * l'app, ou si elle refuse le lien, Plex dans le navigateur.
 */
@Composable
private fun OpenInPlexButton(link: PlexLinks, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.settings_privacy_unavailable)
    HeyButton(
        text = stringResource(R.string.detail_open_in_plex),
        icon = HeyIcons.Play,
        kind = HeyButtonKind.Secondary,
        modifier = modifier,
        onClick = {
            val inApp = link.app?.let { app ->
                Intent(Intent.ACTION_VIEW, Uri.parse(app)).setPackage(PLEX_PACKAGE)
            }
            val opened = inApp != null && context.tryStart(inApp)
            if (!opened && !context.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(link.web)))) {
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            }
        },
    )
}

/** Lance [intent] ; faux si aucune app ne le prend. */
private fun Context.tryStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Paquet de l'app Plex pour Android. */
private const val PLEX_PACKAGE = "com.plexapp.android"

@Composable
private fun TrailerButton(video: Video, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = stringResource(R.string.detail_trailer)
    val unavailable = stringResource(R.string.detail_trailer_unavailable)
    val open = {
        // YouTube s'ouvre dans l'app ou le navigateur du système.
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(youtubeUrl(video.youtubeKey)))
        try {
            context.startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        }
    }
    // L'action principale de la fiche est l'ajout à la watchlist : la bande-annonce reste
    // discrète, en verre neutre, mais garde son libellé.
    HeyButton(
        text = label,
        icon = HeyIcons.Play,
        kind = HeyButtonKind.Secondary,
        modifier = modifier,
        onClick = open,
    )
}

@Composable
private fun OverviewSection(detail: TitleDetail, modifier: Modifier = Modifier) {
    val colors = HeyTheme.colors
    val overview = detail.summary.overview
    Column(modifier = modifier.screenPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (overview.isBlank()) {
            HeyText(text = stringResource(R.string.detail_overview_empty), color = colors.onBackgroundMuted)
        } else {
            HeyText(text = overview)
        }
        if (detail.directors.isNotEmpty()) {
            val label = if (detail.summary.kind == MediaKind.Movie) R.string.detail_directed_by else R.string.detail_created_by
            HeyText(
                text = stringResource(label, detail.directors.joinToString(", ")),
                style = HeyTheme.typography.caption,
                color = colors.onBackgroundMuted,
            )
        }
    }
}

/**
 * « Regarder sur Plex » et la bande-annonce l'un sous l'autre, en pleine
 * largeur. Pour un compte libre, sous le titre « Où regarder », les plateformes
 * en France suivent : abonnement, gratuit, location ou achat. Simple affichage,
 * les logos ne s'ouvrent pas. TMDB impose la mention de JustWatch.
 */
@Composable
private fun WatchSection(watch: WatchOptions?, trailer: Video?, plexLink: PlexLinks?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (watch != null) {
            SectionTitle(text = stringResource(R.string.detail_watch_title), modifier = Modifier.screenPadding())
        }
        // L'un sous l'autre, en pleine largeur : côte à côte, « Regarder sur Plex » était coupé.
        if (trailer != null || plexLink != null) {
            Column(modifier = Modifier.screenPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                plexLink?.let { OpenInPlexButton(it, modifier = Modifier.fillMaxWidth()) }
                trailer?.let { TrailerButton(it, modifier = Modifier.fillMaxWidth()) }
            }
        }
        if (watch == null) return@Column
        if (watch.isEmpty) {
            HeyText(
                text = stringResource(R.string.detail_watch_none),
                color = HeyTheme.colors.onBackgroundMuted,
                modifier = Modifier.screenPadding(),
            )
        } else {
            WatchGroup(R.string.detail_watch_subscription, watch.subscription)
            WatchGroup(R.string.detail_watch_free, watch.free)
            WatchGroup(R.string.detail_watch_rent_or_buy, watch.rentOrBuy)
        }
        HeyText(
            text = stringResource(R.string.detail_watch_credit),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
            modifier = Modifier.screenPadding(),
        )
    }
}

@Composable
private fun WatchGroup(@StringRes label: Int, providers: List<WatchProvider>) {
    if (providers.isEmpty()) return
    // Hauteur de légende fixe : la rangée ne saute pas selon les noms sur une ou deux lignes.
    val line = with(LocalDensity.current) { HeyTheme.typography.caption.lineHeight.toDp() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HeyText(
            text = stringResource(label),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
            modifier = Modifier.screenPadding(),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(providers, key = { it.id }) { provider ->
                Column(
                    modifier = Modifier.width(72.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HeyPoster(
                        url = provider.logoUrl,
                        modifier = Modifier.size(52.dp),
                        shape = HeyTheme.shapes.button,
                    )
                    HeyText(
                        text = provider.name,
                        style = HeyTheme.typography.caption,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.height(line * 2 + 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeasonRow(season: SeasonSummary, expanded: Boolean, onClick: () -> Unit) {
    val name = season.name.ifBlank { stringResource(R.string.detail_season_default, season.number) }
    val meta = listOfNotNull(
        pluralString(R.plurals.detail_episodes, season.episodeCount, season.episodeCount),
        yearOf(season.airDate)?.toString(),
    ).joinToString(META_SEPARATOR)
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val press = rememberPress()
    Row(
        modifier = Modifier
            .pressScale(press)
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(interactionSource = press.interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .semantics { stateDescription = state }
            .padding(horizontal = ScreenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeyPoster(url = season.posterUrl, modifier = Modifier.width(44.dp).aspectRatio(POSTER_ASPECT_RATIO))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            HeyText(text = name, style = HeyTheme.typography.label)
            HeyText(text = meta, style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted)
        }
        HeyIcon(
            icon = HeyIcons.ChevronDown,
            contentDescription = null,
            modifier = Modifier.rotate(if (expanded) EXPANDED_CHEVRON_DEGREES else 0f),
        )
    }
}

@Composable
private fun EpisodeRow(episode: Episode) {
    val name = episode.name.ifBlank { stringResource(R.string.detail_episode_default, episode.number) }
    val meta = listOfNotNull(episode.runtimeMinutes?.takeIf { it > 0 }?.let { runtimeLabel(it) }, formatDate(episode.airDate))
        .joinToString(META_SEPARATOR)
    Row(
        modifier = Modifier.fillMaxWidth().screenPadding().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeyPoster(url = episode.stillUrl, modifier = Modifier.width(120.dp).aspectRatio(STILL_ASPECT_RATIO))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            HeyText(text = "${episode.number}. $name", style = HeyTheme.typography.label)
            if (meta.isNotEmpty()) {
                HeyText(text = meta, style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted)
            }
            if (episode.overview.isNotBlank()) {
                HeyText(
                    text = episode.overview,
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val STILL_ASPECT_RATIO = 16f / 9f

@Composable
private fun CastSection(cast: List<CastMember>, modifier: Modifier = Modifier) {
    // Hauteur de légende fixe : la rangée ne saute pas selon les noms sur une ou deux lignes.
    val line = with(LocalDensity.current) { HeyTheme.typography.caption.lineHeight.toDp() }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(text = stringResource(R.string.detail_cast), modifier = Modifier.screenPadding())
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(cast) { member ->
                Column(
                    modifier = Modifier.width(88.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HeyPoster(
                        url = member.profileUrl,
                        modifier = Modifier.size(72.dp),
                        shape = CircleShape,
                        placeholderIcon = HeyIcons.Person,
                    )
                    // Nom puis rôle collés ; la place libre reste en bas.
                    Column(
                        modifier = Modifier.height(line * 4 + 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        HeyText(
                            text = member.name,
                            style = HeyTheme.typography.caption,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        member.character?.takeIf { it.isNotBlank() }?.let {
                            HeyText(
                                text = it,
                                style = HeyTheme.typography.caption,
                                color = HeyTheme.colors.onBackgroundMuted,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Rangée d'affiches de la fiche : la saga, les titres similaires. */
@Composable
private fun TitlesSection(
    @StringRes heading: Int,
    titles: List<Title>,
    onOpenTitle: (Title) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(text = stringResource(heading), modifier = Modifier.screenPadding())
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(titles.distinctBy { it.key }, key = { it.key }) { title ->
                TitleCard(
                    title = title,
                    onClick = { onOpenTitle(title) },
                    modifier = Modifier.width(CardWidth),
                    caption = title.year?.toString(),
                )
            }
        }
    }
}

@Composable
private fun DetailSkeleton() {
    val loading = stringResource(R.string.status_loading)
    Column(
        modifier = Modifier.screenPadding().padding(top = SectionGap).semantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Skeleton(modifier = Modifier.fillMaxWidth().height(16.dp), shape = HeyTheme.shapes.button)
        Skeleton(modifier = Modifier.fillMaxWidth().height(16.dp), shape = HeyTheme.shapes.button)
        Skeleton(modifier = Modifier.fillMaxWidth(0.6f).height(16.dp), shape = HeyTheme.shapes.button)
        Skeleton(modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp), shape = HeyTheme.shapes.pill)
    }
}

@Composable
private fun EpisodesSkeleton() {
    val loading = stringResource(R.string.status_loading)
    Column(
        modifier = Modifier.screenPadding().padding(vertical = 8.dp).semantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Skeleton(modifier = Modifier.width(120.dp).aspectRatio(STILL_ASPECT_RATIO))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(modifier = Modifier.fillMaxWidth(0.7f).height(14.dp), shape = HeyTheme.shapes.button)
                    Skeleton(modifier = Modifier.fillMaxWidth().height(12.dp), shape = HeyTheme.shapes.button)
                }
            }
        }
    }
}
