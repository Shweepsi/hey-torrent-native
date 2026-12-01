package app.heywatchlist.admin

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import kotlinx.coroutines.delay
import uniffi.heywatchlist_core.Download
import uniffi.heywatchlist_core.DownloadState

/** Téléchargements en cours dans qBittorrent, relus toutes les 5 secondes tant que l'écran est visible. */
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

    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_tab_downloads))
        HeyPullToRefresh(
            refreshing = state.loading && state.downloads.isNotEmpty(),
            onRefresh = { viewModel.refresh() },
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                state.actionFailure?.let { failure -> item { AdminCard { FailureText(failure) } } }
                val failure = state.failure
                when {
                    failure != null -> item { FailurePanel(failure, onRetry = { viewModel.refresh() }) }
                    state.loading && state.downloads.isEmpty() -> item { LoadingRow(stringResource(R.string.status_loading)) }
                    state.downloads.isEmpty() -> item { EmptyText(stringResource(R.string.admin_downloads_none)) }
                }
                downloadSection(R.string.admin_downloads_in_progress, state.inProgress, state, viewModel)
                downloadSection(R.string.admin_downloads_completed, state.completed, state, viewModel)
            }
        }
    }

    state.deleting?.let { download ->
        AdminDialog(
            title = stringResource(R.string.admin_delete_title),
            body = download.name,
            onDismiss = viewModel::cancelDelete,
        ) {
            HeyButton(
                text = stringResource(R.string.admin_delete_keep_files),
                onClick = { viewModel.delete(deleteFiles = false) },
                kind = HeyButtonKind.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            HeyButton(
                text = stringResource(R.string.admin_delete_with_files),
                onClick = { viewModel.delete(deleteFiles = true) },
                kind = HeyButtonKind.Danger,
                modifier = Modifier.fillMaxWidth(),
            )
            HeyButton(
                text = stringResource(R.string.admin_cancel),
                onClick = viewModel::cancelDelete,
                kind = HeyButtonKind.Link,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Une section (« En cours » ou « Terminés ») avec son nombre ; rien si elle est vide. */
private fun LazyListScope.downloadSection(
    @StringRes titleRes: Int,
    downloads: List<Download>,
    state: DownloadsUiState,
    viewModel: DownloadsViewModel,
) {
    if (downloads.isEmpty()) return
    item(key = "section-$titleRes") {
        HeyText(
            text = stringResource(titleRes, downloads.size),
            style = HeyTheme.typography.title,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp).semantics { heading() },
        )
    }
    items(downloads, key = { it.hash }) { download ->
        DownloadRow(
            download = download,
            busy = download.hash in state.busy,
            onPause = { viewModel.pause(download) },
            onResume = { viewModel.resume(download) },
            onDelete = { viewModel.askDelete(download) },
        )
    }
}

/**
 * Un téléchargement : nom, puis état et avancement sur une ligne, la barre
 * tant qu'il n'est pas fini, et une ligne de détails courte. Terminé : nom,
 * taille et seulement « Supprimer ».
 */
@Composable
private fun DownloadRow(download: Download, busy: Boolean, onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit) {
    val completed = download.state == DownloadState.COMPLETED
    AdminCard {
        HeyText(text = download.name, style = HeyTheme.typography.label, maxLines = 2)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            StatusPill(stringResource(download.state.labelRes()), download.state.tone())
            Spacer(modifier = Modifier.weight(1f))
            if (!completed) {
                HeyText(
                    text = stringResource(R.string.admin_percent, (download.progress * 100).toInt().coerceIn(0, 100)),
                    style = HeyTheme.typography.label,
                )
            }
        }
        if (!completed) ProgressBar(progress = download.progress.toFloat())
        HeyText(text = downloadDetails(download), style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted)
        if (completed) {
            HeyButton(
                text = stringResource(R.string.admin_delete),
                onClick = onDelete,
                kind = HeyButtonKind.Link,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            ButtonRow { cell ->
                if (download.state.isActive()) {
                    HeyButton(
                        text = stringResource(R.string.admin_pause),
                        onClick = onPause,
                        kind = HeyButtonKind.Secondary,
                        enabled = !busy,
                        modifier = cell,
                    )
                } else {
                    HeyButton(
                        text = stringResource(R.string.admin_resume),
                        onClick = onResume,
                        kind = HeyButtonKind.Secondary,
                        enabled = !busy,
                        modifier = cell,
                    )
                }
                HeyButton(
                    text = stringResource(R.string.admin_delete),
                    onClick = onDelete,
                    kind = HeyButtonKind.Danger,
                    enabled = !busy,
                    modifier = cell,
                )
            }
        }
    }
}

/** Teinte de l'état : vert fini, rouge en erreur, bleu en cours, neutre sinon. */
private fun DownloadState.tone(): StatusTone = when (this) {
    DownloadState.COMPLETED -> StatusTone.Success
    DownloadState.ERROR, DownloadState.UNKNOWN -> StatusTone.Danger
    DownloadState.DOWNLOADING, DownloadState.CHECKING -> StatusTone.Info
    DownloadState.STALLED, DownloadState.QUEUED -> StatusTone.Progress
    DownloadState.PAUSED -> StatusTone.Neutral
}

/** Barre d'avancement fine, lue comme telle par les lecteurs d'écran. */
@Composable
private fun ProgressBar(progress: Float) {
    val value = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(HeyTheme.colors.glassBorder)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f) },
    ) {
        Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(value).background(HeyTheme.colors.primary))
    }
}

/** « 3,1 Mo/s · reste 12 min · 4,2 Go » en téléchargement ; sinon la taille seule. */
@Composable
private fun downloadDetails(download: Download): String {
    val parts = mutableListOf<String>()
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
    }
    parts += bytesLabel(download.sizeBytes.toLong())
    return parts.joinToString(" · ")
}
