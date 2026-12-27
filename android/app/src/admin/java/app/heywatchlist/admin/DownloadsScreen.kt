package app.heywatchlist.admin

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeySearchField
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.glassEdge
import app.heywatchlist.ui.components.rememberAnimationsEnabled
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.theme.concentricRadius
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uniffi.heywatchlist_core.Download
import uniffi.heywatchlist_core.DownloadState
import uniffi.heywatchlist_core.DynamicRange
import uniffi.heywatchlist_core.Resolution

/**
 * Suivi des téléchargements de qBittorrent, relu toutes les 5 secondes tant
 * que l'écran est visible : une ligne par téléchargement (affiche, titre
 * lisible, qualité, taille), « En cours » puis les terminés rangés par jour.
 * Supprimer : glisser la ligne vers la gauche, ou appui long.
 */
@Composable
fun DownloadsScreen(viewModel: DownloadsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(DownloadsViewModel.POLL_MILLIS)
                viewModel.refresh(quiet = true)
            }
        }
    }
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    val inProgress = state.inProgress
    val completed = state.completed
    val groups = remember(completed, today) { groupCompleted(completed, today, zone) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            AdminHeader(title = stringResource(R.string.admin_tab_downloads))
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HeySearchField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = stringResource(R.string.admin_downloads_search),
                    label = stringResource(R.string.admin_downloads_search),
                    clearLabel = stringResource(R.string.admin_downloads_search_clear),
                )
                HeySegmented(
                    options = listOf(
                        stringResource(R.string.admin_downloads_kind_all),
                        stringResource(R.string.admin_downloads_kind_movies),
                        stringResource(R.string.admin_downloads_kind_series),
                    ),
                    selectedIndex = state.kind.ordinal,
                    onSelect = { viewModel.setKind(DownloadKind.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            HeyPullToRefresh(
                refreshing = state.loading && state.downloads.isNotEmpty(),
                onRefresh = { viewModel.refresh() },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    state.actionFailure?.let { failure ->
                        item(key = "action-failure") { AdminCard(modifier = Modifier.padding(bottom = 12.dp)) { FailureText(failure) } }
                    }
                    val failure = state.failure
                    when {
                        failure != null -> item(key = "failure") { FailurePanel(failure, onRetry = { viewModel.refresh() }) }
                        state.loading && state.downloads.isEmpty() -> item(key = "loading") { LoadingRow(stringResource(R.string.status_loading)) }
                        state.downloads.isEmpty() -> item(key = "none") { EmptyText(stringResource(R.string.admin_downloads_none)) }
                        inProgress.isEmpty() && completed.isEmpty() -> item(key = "no-match") {
                            EmptyText(stringResource(R.string.admin_downloads_no_match))
                        }
                    }
                    if (inProgress.isNotEmpty()) {
                        item(key = "in-progress") {
                            SectionTitle(text = stringResource(R.string.admin_downloads_in_progress_title), count = inProgress.size)
                        }
                        downloadRows(inProgress, hasMore = false, state, viewModel, today, zone)
                    }
                    if (completed.isNotEmpty()) {
                        item(key = "completed") {
                            SectionTitle(
                                text = stringResource(R.string.admin_downloads_completed_title),
                                count = completed.size,
                                total = bytesLabel(completed.sumOf { it.sizeBytes.toLong() }),
                            )
                        }
                        groups.forEach { group ->
                            item(key = "group-${group.period}") {
                                GroupTitle(group)
                            }
                            val visible = group.visible(expanded = group.period in state.expanded)
                            val hidden = group.downloads.size - visible.size
                            downloadRows(visible, hasMore = hidden > 0, state, viewModel, today, zone)
                            if (hidden > 0) {
                                item(key = "more-${group.period}") {
                                    MoreRow(hidden = hidden, onClick = { viewModel.expand(group.period) })
                                }
                            }
                        }
                    }
                }
            }
        }
        state.notice?.let { notice ->
            NoticeBar(
                notice = notice,
                onDismiss = viewModel::dismissNotice,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
    }

    state.deleting?.let { download -> DeleteSheet(download, viewModel) }
    state.moving?.let { download -> MoveSheet(download, state, viewModel) }
}

/** Lignes d'un groupe, posées sur un même verre : coins arrondis en haut et en bas du groupe. */
private fun LazyListScope.downloadRows(
    downloads: List<Download>,
    hasMore: Boolean,
    state: DownloadsUiState,
    viewModel: DownloadsViewModel,
    today: LocalDate,
    zone: ZoneId,
) {
    itemsIndexed(downloads, key = { _, download -> download.hash }) { index, download ->
        GroupedCell(first = index == 0, last = index == downloads.lastIndex && !hasMore) {
            SwipeActions(
                revealed = state.revealed == download.hash,
                enabled = download.hash !in state.busy,
                onReveal = { open -> viewModel.reveal(if (open) download.hash else null) },
                onMove = { viewModel.askMove(download) },
                onDelete = { viewModel.askDelete(download) },
            ) {
                DownloadRow(
                    download = download,
                    first = index == 0,
                    last = index == downloads.lastIndex && !hasMore,
                    busy = download.hash in state.busy,
                    today = today,
                    zone = zone,
                    onPause = { viewModel.pause(download) },
                    onResume = { viewModel.resume(download) },
                )
            }
        }
    }
}

/** « En cours 3 » ou « Terminés 354 ……… 1,42 To ». */
@Composable
private fun SectionTitle(text: String, count: Int, total: String? = null) {
    val colors = HeyTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HeyText(text = text, style = HeyTheme.typography.title, modifier = Modifier.semantics { heading() })
        HeyText(text = count.toString(), style = HeyTheme.typography.caption, color = colors.onBackgroundMuted, modifier = Modifier.padding(bottom = 3.dp))
        Box(modifier = Modifier.weight(1f))
        total?.let {
            HeyText(text = it, style = HeyTheme.typography.caption, color = colors.onBackgroundMuted, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

/** « AUJOURD'HUI ……… 3 · 12,8 Go ». */
@Composable
private fun GroupTitle(group: DownloadGroup) {
    val colors = HeyTheme.colors
    val label = when (group.period) {
        DownloadPeriod.Today -> R.string.admin_downloads_today
        DownloadPeriod.ThisWeek -> R.string.admin_downloads_this_week
        DownloadPeriod.Older -> R.string.admin_downloads_older
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeyText(
            text = stringResource(label).uppercase(Locale.FRANCE),
            style = HeyTheme.typography.caption.copy(letterSpacing = 0.8.sp),
            color = colors.onBackgroundMuted,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        HeyText(
            text = stringResource(R.string.admin_downloads_group_total, group.downloads.size, bytesLabel(group.totalBytes)),
            style = HeyTheme.typography.caption,
            color = colors.onBackgroundMuted,
        )
    }
}

/**
 * Cellule d'un groupe : teinte translucide sans flou (liste qui défile), coins
 * arrondis en tête et en fin de groupe, filet entre deux lignes.
 */
@Composable
internal fun GroupedCell(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val colors = HeyTheme.colors
    val shape = RoundedCornerShape(
        topStart = if (first) GroupRadius else 0.dp,
        topEnd = if (first) GroupRadius else 0.dp,
        bottomStart = if (last) GroupRadius else 0.dp,
        bottomEnd = if (last) GroupRadius else 0.dp,
    )
    Column(modifier = Modifier.fillMaxWidth().clip(shape).background(colors.glassFill)) {
        if (!first) {
            Box(modifier = Modifier.fillMaxWidth().padding(start = 66.dp).height(1.dp).background(colors.glassBorder))
        }
        content()
    }
}

/** Rayon des coins d'un groupe de lignes. */
private val GroupRadius = 22.dp

/** Marge verticale d'une ligne : l'affiche suit le coin du groupe qu'elle touche. */
private val RowPaddingV = 10.dp

/** Rayon d'une affiche loin des coins du groupe. */
private val PosterRadius = 8.dp

/**
 * Affiche de la première ou de la dernière ligne : du côté du coin arrondi du
 * groupe, rayon concentrique (rayon du groupe moins la marge) ; ailleurs, 8 dp.
 */
internal fun posterShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val near = concentricRadius(GroupRadius, RowPaddingV)
    val top = if (first) near else PosterRadius
    val bottom = if (last) near else PosterRadius
    return RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
}

/** Largeur de l'action « Supprimer » révélée en glissant. */
private val ActionWidth = 96.dp

/**
 * Ligne qu'on glisse vers la gauche (ou qu'on touche) pour faire apparaître
 * « Catégorie » et « Supprimer ». Un appui long ouvre directement la
 * confirmation de suppression ; les lecteurs d'écran ont les deux actions
 * dans celles de la ligne.
 */
@Composable
private fun SwipeActions(
    revealed: Boolean,
    enabled: Boolean,
    onReveal: (Boolean) -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = HeyTheme.colors
    val density = LocalDensity.current
    val revealPx = with(density) { (ActionWidth * 2).toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val animations = rememberAnimationsEnabled()
    val deleteLabel = stringResource(R.string.admin_delete)
    val moveLabel = stringResource(R.string.admin_downloads_move)

    suspend fun settle(open: Boolean) {
        val target = if (open) -revealPx else 0f
        if (animations) offset.animateTo(target) else offset.snapTo(target)
    }
    LaunchedEffect(revealed) { settle(revealed) }

    Box(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        val shownWidth = with(density) { (-offset.value).coerceAtLeast(0f).toDp() }
        if (shownWidth > 0.dp) {
            Row(modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(shownWidth)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(colors.glassFill)
                        .clickable(enabled = enabled, role = Role.Button, onClick = onMove),
                    contentAlignment = Alignment.Center,
                ) {
                    HeyText(text = moveLabel, style = HeyTheme.typography.label, color = colors.primary, maxLines = 1)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(colors.error.copy(alpha = 0.16f))
                        .clickable(enabled = enabled, role = Role.Button, onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    HeyText(text = deleteLabel, style = HeyTheme.typography.label, color = colors.error, maxLines = 1)
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = enabled,
                    state = rememberDraggableState { delta ->
                        scope.launch { offset.snapTo((offset.value + delta).coerceIn(-revealPx, 0f)) }
                    },
                    onDragStopped = { velocity ->
                        val open = velocity < -FLING_VELOCITY || (velocity <= FLING_VELOCITY && offset.value < -revealPx / 2)
                        onReveal(open)
                        settle(open)
                    },
                )
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = LocalIndication.current,
                    enabled = enabled,
                    onLongClickLabel = deleteLabel,
                    // Le retour haptique de l'appui long est celui de combinedClickable.
                    onLongClick = onDelete,
                    // Un toucher montre ou cache les actions, pour qui ne pense pas à glisser.
                    onClick = { onReveal(!revealed) },
                )
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(moveLabel) { onMove(); true },
                        CustomAccessibilityAction(deleteLabel) { onDelete(); true },
                    )
                },
        ) {
            content()
        }
    }
}

/** Vitesse (px/s) au-delà de laquelle un glissé ouvre ou ferme quelle que soit la distance. */
private const val FLING_VELOCITY = 1_000f

/**
 * Une ligne : affiche, titre et repère (année ou saison-épisode), étiquettes de
 * qualité et taille ; en cours, la barre d'avancement et le bouton pause,
 * reprise ou nouvel essai.
 */
@Composable
private fun DownloadRow(
    download: Download,
    first: Boolean,
    last: Boolean,
    busy: Boolean,
    today: LocalDate,
    zone: ZoneId,
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val colors = HeyTheme.colors
    val completed = download.state == DownloadState.COMPLETED
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = RowPaddingV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeyPoster(
            url = download.posterUrl,
            modifier = Modifier.size(width = 42.dp, height = 62.dp),
            shape = posterShape(first, last),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HeyText(
                    text = download.title,
                    style = HeyTheme.typography.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                marker(download)?.let {
                    HeyText(text = it, style = HeyTheme.typography.caption, color = colors.onBackgroundMuted, maxLines = 1)
                }
            }
            if (completed) {
                QualityLine(download)
            } else {
                ProgressBar(progress = download.progress.toFloat(), tone = download.state)
                HeyText(
                    text = progressDetails(download),
                    style = HeyTheme.typography.caption,
                    color = if (download.state == DownloadState.ERROR) colors.error else colors.onBackgroundMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (completed) {
            HeyText(
                text = finishedLabel(download.finishedAt, today, zone),
                style = HeyTheme.typography.caption,
                color = colors.onBackgroundMuted,
                maxLines = 1,
            )
        } else {
            RowAction(download.state, busy, onPause, onResume)
        }
    }
}

/** « 2026 », « S5 · É6 », « S1 » : de quoi distinguer deux lignes au même titre. */
@Composable
private fun marker(download: Download): String? {
    val season = download.season
    val episode = download.episode
    return when {
        season != null && episode != null -> stringResource(R.string.admin_downloads_episode, season.toInt(), episode.toInt())
        season != null -> stringResource(R.string.admin_downloads_season, season.toInt())
        else -> download.year?.toString()
    }
}

/** Étiquettes « 4K », « DV » puis la taille. */
@Composable
private fun QualityLine(download: Download) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val resolution = when (download.resolution) {
            Resolution.UHD -> R.string.admin_quality_4k
            Resolution.FULL_HD -> R.string.admin_tag_1080p
            Resolution.HD -> R.string.admin_tag_720p
            Resolution.SD -> R.string.admin_tag_sd
            Resolution.UNKNOWN -> null
        }
        resolution?.let { QualityTag(stringResource(it), accent = download.resolution == Resolution.UHD) }
        when (download.dynamicRange) {
            DynamicRange.DOLBY_VISION -> QualityTag(stringResource(R.string.admin_quality_dv))
            DynamicRange.HDR -> QualityTag(stringResource(R.string.admin_tag_hdr))
            DynamicRange.STANDARD -> Unit
        }
        HeyText(
            text = stringResource(R.string.admin_downloads_size_category, bytesLabel(download.sizeBytes.toLong()), download.category),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Petite étiquette cerclée ; la 4K en bleu pour repérer les gros fichiers. */
@Composable
private fun QualityTag(text: String, accent: Boolean = false) {
    val colors = HeyTheme.colors
    val tint = if (accent) colors.primary else colors.onBackground
    val shape = RoundedCornerShape(5.dp)
    HeyText(
        text = text,
        style = HeyTheme.typography.caption.copy(fontSize = 10.sp, lineHeight = 12.sp),
        color = tint,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, if (accent) colors.primary else colors.glassBorder, shape)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

/** Barre d'avancement fine, lue comme telle par les lecteurs d'écran : rouge en erreur, grise en pause. */
@Composable
private fun ProgressBar(progress: Float, tone: DownloadState) {
    val colors = HeyTheme.colors
    val value = progress.coerceIn(0f, 1f)
    val fill = when (tone) {
        DownloadState.ERROR, DownloadState.UNKNOWN -> colors.error
        DownloadState.PAUSED -> colors.onBackgroundMuted
        else -> colors.primary
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .height(4.dp)
            .clip(CircleShape)
            .background(colors.glassBorder)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f) },
    ) {
        Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(value).background(fill))
    }
}

/** « 64 % · 8,2 Mo/s · reste 6 min · Films », « 31 % · En pause · Séries », « Erreur · Films ». */
@Composable
private fun progressDetails(download: Download): String {
    val parts = mutableListOf<String>()
    if (download.state != DownloadState.ERROR) {
        parts += stringResource(R.string.admin_percent, (download.progress * 100).toInt().coerceIn(0, 100))
    }
    if (download.state == DownloadState.DOWNLOADING) {
        if (download.downloadSpeed > 0u) {
            parts += stringResource(R.string.admin_speed, bytesLabel(download.downloadSpeed.toLong()))
        }
        download.etaSeconds?.let { eta ->
            val minutes = ((eta.toLong() + 59) / 60).coerceAtLeast(1)
            parts += if (minutes < 60) {
                stringResource(R.string.admin_eta_minutes, minutes)
            } else {
                stringResource(R.string.admin_eta_hours, minutes / 60, minutes % 60)
            }
        }
    } else {
        parts += stringResource(download.state.labelRes())
    }
    parts += download.category
    return parts.joinToString(" · ")
}

/** Bouton rond : pause tant que ça avance, reprise en pause, nouvel essai en erreur. */
@Composable
private fun RowAction(state: DownloadState, busy: Boolean, onPause: () -> Unit, onResume: () -> Unit) {
    val colors = HeyTheme.colors
    val (icon, label, action) = when {
        state == DownloadState.ERROR -> Triple(RetryIcon, R.string.admin_downloads_retry, onResume)
        state.isActive() -> Triple(PauseIcon, R.string.admin_pause, onPause)
        else -> Triple(HeyIcons.Play, R.string.admin_resume, onResume)
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(colors.glassFill)
            .border(1.dp, glassEdge(colors), CircleShape)
            .clickable(enabled = !busy, role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        HeyIcon(
            icon = icon,
            contentDescription = stringResource(label),
            tint = if (state == DownloadState.ERROR) colors.error else colors.onBackground,
            iconSize = 20.dp,
        )
    }
}

/** « Afficher les 337 autres », dernière ligne d'un groupe replié. */
@Composable
private fun MoreRow(hidden: Int, onClick: () -> Unit) {
    GroupedCell(first = false, last = true) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            HeyText(
                text = stringResource(R.string.admin_downloads_show_more, hidden),
                style = HeyTheme.typography.label,
                color = HeyTheme.colors.primary,
            )
        }
    }
}

/** Heure si c'est aujourd'hui, « hier », le jour de la semaine, puis la date. */
@Composable
private fun finishedLabel(epochSeconds: Long, today: LocalDate, zone: ZoneId): String {
    val moment = Instant.ofEpochSecond(epochSeconds).atZone(zone)
    val day = moment.toLocalDate()
    return when {
        !day.isBefore(today) -> moment.format(TIME)
        day == today.minusDays(1) -> stringResource(R.string.admin_downloads_yesterday)
        !day.isBefore(today.minusDays(6)) -> moment.format(WEEKDAY)
        day.year == today.year -> moment.format(DAY_MONTH)
        else -> moment.format(FULL_DATE)
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE)
private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.FRANCE)
private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE)
private val FULL_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRANCE)

/**
 * Confirmation : titre lisible, nom du fichier tel que qBittorrent le montre,
 * et les deux façons de supprimer. Effacer les fichiers ne s'annule pas.
 */
@Composable
private fun DeleteSheet(download: Download, viewModel: DownloadsViewModel) {
    val colors = HeyTheme.colors
    AdminDialog(
        title = stringResource(R.string.admin_delete_title),
        body = download.title,
        onDismiss = viewModel::cancelDelete,
    ) { sheet ->
        HeyText(
            text = download.name,
            style = HeyTheme.typography.caption.copy(fontFamily = FontFamily.Monospace),
            color = colors.onBackgroundMuted,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.glassFill)
                .border(1.dp, colors.glassBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
        HeyButton(
            text = stringResource(R.string.admin_delete_keep_files),
            onClick = { viewModel.delete(deleteFiles = false) },
            kind = HeyButtonKind.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
        HeyButton(
            text = stringResource(R.string.admin_delete_with_files_size, bytesLabel(download.sizeBytes.toLong())),
            onClick = { viewModel.delete(deleteFiles = true) },
            kind = HeyButtonKind.Danger,
            modifier = Modifier.fillMaxWidth(),
        )
        HeyButton(
            text = stringResource(R.string.admin_cancel),
            onClick = { sheet.close() },
            kind = HeyButtonKind.Link,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Choix de la nouvelle catégorie parmi celles de qBittorrent ; l'actuelle est
 * marquée. qBittorrent déplace les fichiers si la catégorie a son dossier.
 */
@Composable
private fun MoveSheet(download: Download, state: DownloadsUiState, viewModel: DownloadsViewModel) {
    AdminDialog(
        title = stringResource(R.string.admin_downloads_move_title),
        body = download.title,
        onDismiss = viewModel::cancelMove,
    ) { sheet ->
        val categories = state.categories
        val failure = state.categoriesFailure
        when {
            failure != null -> FailureText(failure)
            categories == null -> LoadingRow(stringResource(R.string.status_loading))
            categories.isEmpty() -> EmptyText(stringResource(R.string.admin_downloads_move_none))
            else -> categories.forEach { category ->
                val current = category == download.category
                HeyButton(
                    text = if (current) stringResource(R.string.admin_downloads_move_current, category) else category,
                    onClick = { viewModel.move(category) },
                    kind = if (current) HeyButtonKind.Primary else HeyButtonKind.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        HeyButton(
            text = stringResource(R.string.admin_cancel),
            onClick = { sheet.close() },
            kind = HeyButtonKind.Link,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Message après une suppression, au-dessus de la barre d'onglets ; disparaît seul. */
@Composable
private fun NoticeBar(notice: DeleteNotice, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = HeyTheme.colors
    val shape = RoundedCornerShape(20.dp)
    LaunchedEffect(notice) {
        delay(NOTICE_MILLIS)
        onDismiss()
    }
    val text = notice.freedBytes?.let { stringResource(R.string.admin_downloads_deleted_freed, notice.title, bytesLabel(it)) }
        ?: stringResource(R.string.admin_downloads_removed, notice.title)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFillFallback)
            .border(1.dp, glassEdge(colors), shape)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        HeyText(text = text, style = HeyTheme.typography.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private const val NOTICE_MILLIS = 4_000L

/** Deux barres verticales. */
private val PauseIcon: ImageVector by lazy {
    strokedIcon("Pause") {
        moveTo(9f, 6f)
        lineTo(9f, 18f)
        moveTo(15f, 6f)
        lineTo(15f, 18f)
    }
}

/** Flèche qui tourne : réessayer. */
private val RetryIcon: ImageVector by lazy {
    strokedIcon("Retry") {
        moveTo(19f, 12f)
        arcTo(7f, 7f, 0f, true, true, 16.95f, 7.05f)
        moveTo(19f, 4.5f)
        lineTo(19f, 8f)
        lineTo(15.5f, 8f)
    }
}

private fun strokedIcon(
    name: String,
    pathBuilder: PathBuilder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).path(
    stroke = SolidColor(Color.Black),
    strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
    pathBuilder = pathBuilder,
).build()
