package app.heywatchlist.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.core.toProgress
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyTag
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.HeyTextField
import app.heywatchlist.ui.components.POSTER_ASPECT_RATIO
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import uniffi.heywatchlist_core.AdminRequest
import uniffi.heywatchlist_core.MediaType
import uniffi.heywatchlist_core.Release
import uniffi.heywatchlist_core.RequestStatus
import uniffi.heywatchlist_core.SourceReport

/**
 * Fiche d'une demande : qui la suit, recherche dans les sources, choix d'une
 * release envoyée à qBittorrent, refus ou réouverture. [onChanged] reçoit la
 * demande à jour après chaque action.
 */
@Composable
fun RequestScreen(viewModel: RequestViewModel, onBack: () -> Unit, onChanged: (AdminRequest) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val request = state.request
    LaunchedEffect(request) { onChanged(request) }
    val working = state.action == RequestAction.Working

    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = request.title, onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            item { RequestSummary(request) }
            item {
                ActionCard(
                    request = request,
                    action = state.action,
                    onRefuse = viewModel::openRefusal,
                    onReopen = viewModel::reopen,
                    onMarkAvailable = viewModel::askMarkAvailable,
                    onRetryStatus = viewModel::retryStatus,
                )
            }
            if (request.status != RequestStatus.AVAILABLE) {
                item {
                    SearchCard(
                        title = viewModel.searchTitle,
                        onTitleChange = { viewModel.searchTitle = it },
                        season = viewModel.season.takeIf { request.mediaType == MediaType.TV },
                        onSeasonChange = { viewModel.season = it.filter(Char::isDigit).take(3) },
                        running = state.search is ReleaseSearch.Running,
                        onSearch = viewModel::search,
                    )
                }
                searchResults(state.search, state.advice, enabled = !working, onChoose = viewModel::choose)
            }
        }
    }

    state.confirming?.let { release ->
        AdminDialog(
            title = stringResource(R.string.admin_send_title),
            onDismiss = viewModel::cancelChoice,
        ) { sheet ->
            ReleaseSummary(release)
            CategoryPicker(
                choice = state.categories,
                onSelect = viewModel::selectCategory,
                onRetry = viewModel::loadCategories,
            )
            HeyButton(
                text = stringResource(R.string.admin_send_confirm),
                onClick = viewModel::send,
                enabled = state.categories is CategoryChoice.Ready,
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

    // Confirmation bien visible : la carte d'action, en haut de la fiche, est souvent hors de l'écran.
    if (state.sentNotice) {
        AdminDialog(
            title = stringResource(R.string.admin_sent_title),
            body = stringResource(R.string.admin_sent_body, request.title),
            onDismiss = viewModel::dismissSentNotice,
        ) { sheet ->
            HeyButton(
                text = stringResource(R.string.admin_sent_ok),
                onClick = { sheet.close() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (state.confirmingAvailable) {
        AdminDialog(
            title = stringResource(R.string.admin_available_title),
            body = stringResource(R.string.admin_available_body, request.title),
            onDismiss = viewModel::cancelMarkAvailable,
        ) { sheet ->
            HeyButton(
                text = stringResource(R.string.admin_available_confirm),
                onClick = viewModel::markAvailable,
                modifier = Modifier.fillMaxWidth(),
            )
            HeyButton(
                text = stringResource(R.string.admin_cancel),
                onClick = { sheet.close() },
                kind = HeyButtonKind.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (state.refusing) {
        AdminDialog(
            title = stringResource(R.string.admin_refuse_title),
            body = stringResource(R.string.admin_refuse_body),
            onDismiss = viewModel::closeRefusal,
        ) { sheet ->
            HeyTextField(
                value = viewModel.refusalReason,
                onValueChange = { viewModel.refusalReason = it.take(RequestViewModel.MAX_REASON) },
                placeholder = stringResource(R.string.admin_refuse_placeholder),
                label = stringResource(R.string.admin_refuse_label),
            )
            HeyButton(
                text = stringResource(R.string.admin_refuse_confirm),
                onClick = viewModel::refuse,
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
}

@Composable
private fun RequestSummary(request: AdminRequest) {
    AdminCard {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            HeyPoster(url = request.posterUrl, modifier = Modifier.width(96.dp).aspectRatio(POSTER_ASPECT_RATIO))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RequestStatusPill(request)
                HeyText(text = requestSubtitle(request), color = HeyTheme.colors.onBackgroundMuted)
                HeyText(text = followersLabel(request))
                HeyText(
                    text = stringResource(R.string.admin_requested_on, formatDate(request.createdAt)),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
            }
        }
        request.problem?.let {
            HeyText(text = stringResource(it.labelRes()), style = HeyTheme.typography.caption, color = HeyTheme.colors.error)
        }
        request.seasonProgress?.let {
            HeyText(text = seasonDetail(it.toProgress()), style = HeyTheme.typography.caption)
        }
        request.candidateTitle?.takeIf { request.status == RequestStatus.REQUESTED }?.let {
            HeyText(text = stringResource(R.string.admin_candidate_found, softBreaks(it)), style = HeyTheme.typography.caption)
        }
        request.releaseTitle?.takeIf { request.status == RequestStatus.IN_PROGRESS }?.let {
            HeyText(text = stringResource(R.string.admin_release_sent, it), style = HeyTheme.typography.caption)
        }
        request.refusalReason?.takeIf { request.status == RequestStatus.REFUSED }?.let {
            HeyText(text = stringResource(R.string.admin_refused_because, it), style = HeyTheme.typography.caption)
        }
    }
}

@Composable
private fun ActionCard(
    request: AdminRequest,
    action: RequestAction,
    onRefuse: () -> Unit,
    onReopen: () -> Unit,
    onMarkAvailable: () -> Unit,
    onRetryStatus: () -> Unit,
) {
    val canRefuse = request.status == RequestStatus.REQUESTED || request.status == RequestStatus.IN_PROGRESS
    // « Disponible » posé par erreur : on peut revenir à « Demandé ».
    val canReopen = request.status != RequestStatus.REQUESTED
    val canMarkAvailable = request.status != RequestStatus.AVAILABLE
    val working = action == RequestAction.Working
    if (!canRefuse && !canReopen && !canMarkAvailable && action == RequestAction.Idle) return
    AdminCard {
        when (action) {
            RequestAction.Working -> LoadingRow(stringResource(R.string.admin_working))
            RequestAction.Sent -> HeyText(text = stringResource(R.string.admin_sent))
            RequestAction.Refused -> HeyText(text = stringResource(R.string.admin_refused))
            RequestAction.Reopened -> HeyText(text = stringResource(R.string.admin_reopened))
            RequestAction.MarkedAvailable -> HeyText(text = stringResource(R.string.admin_marked_available))
            is RequestAction.Failed -> FailureText(action.failure)
            is RequestAction.NotSaved -> {
                FailureText(AdminFailure.StatusNotSaved)
                action.retryFailure?.let { FailureText(it) }
                HeyButton(
                    text = stringResource(R.string.admin_retry_status),
                    onClick = onRetryStatus,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            RequestAction.Idle -> Unit
        }
        if (action !is RequestAction.NotSaved && (canRefuse || canReopen)) {
            ButtonRow { cell ->
                if (canReopen) {
                    HeyButton(
                        text = stringResource(R.string.admin_reopen),
                        onClick = onReopen,
                        kind = HeyButtonKind.Secondary,
                        enabled = !working,
                        modifier = cell,
                    )
                }
                if (canRefuse) {
                    HeyButton(
                        text = stringResource(R.string.admin_refuse),
                        onClick = onRefuse,
                        kind = HeyButtonKind.Danger,
                        enabled = !working,
                        modifier = cell,
                    )
                }
            }
        }
        if (action !is RequestAction.NotSaved && canMarkAvailable) {
            // Titre déjà sur Plex avant les webhooks, ou arrivée qu'ils n'ont pas vue.
            HeyButton(
                text = stringResource(R.string.admin_mark_available),
                onClick = onMarkAvailable,
                kind = HeyButtonKind.Secondary,
                enabled = !working,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SearchCard(
    title: String,
    onTitleChange: (String) -> Unit,
    season: String?,
    onSeasonChange: (String) -> Unit,
    running: Boolean,
    onSearch: () -> Unit,
) {
    AdminCard {
        HeyText(text = stringResource(R.string.admin_search_title), style = HeyTheme.typography.title)
        HeyTextField(
            value = title,
            onValueChange = onTitleChange,
            placeholder = stringResource(R.string.admin_search_placeholder),
            label = stringResource(R.string.admin_search_label),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )
        if (season != null) {
            HeyTextField(
                value = season,
                onValueChange = onSeasonChange,
                placeholder = stringResource(R.string.admin_season_placeholder),
                label = stringResource(R.string.admin_season_label),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
        }
        HeyButton(
            text = stringResource(if (running) R.string.admin_searching else R.string.admin_search),
            onClick = onSearch,
            enabled = !running && title.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Catégorie qBittorrent de l'envoi, parmi celles qui existent déjà. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPicker(choice: CategoryChoice, onSelect: (String) -> Unit, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HeyText(text = stringResource(R.string.admin_send_category), style = HeyTheme.typography.label)
        when (choice) {
            CategoryChoice.Loading -> LoadingRow(stringResource(R.string.admin_categories_loading))
            is CategoryChoice.Failed -> {
                FailureText(choice.failure)
                HeyButton(
                    text = stringResource(R.string.action_retry),
                    onClick = onRetry,
                    kind = HeyButtonKind.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is CategoryChoice.Ready -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                choice.options.forEach { option ->
                    CategoryChip(text = option, selected = option == choice.selected, onClick = { onSelect(option) })
                }
            }
        }
    }
}

private fun LazyListScope.searchResults(
    search: ReleaseSearch,
    advice: Advice,
    enabled: Boolean,
    onChoose: (Release) -> Unit,
) {
    val (releases, reports) = when (search) {
        ReleaseSearch.Idle -> return
        is ReleaseSearch.Failed -> {
            item { AdminCard { FailureText(search.failure) } }
            return
        }
        is ReleaseSearch.Running -> search.releases to search.reports
        is ReleaseSearch.Done -> search.releases to search.reports
    }
    item {
        SearchStatus(
            reports = reports,
            pending = (search as? ReleaseSearch.Running)?.pending,
            count = releases.size,
        )
    }
    // La release conseillée par Claude passe en tête, avec sa raison.
    val ready = advice as? Advice.Ready
    val advised = ready?.releaseId?.let { id -> releases.firstOrNull { it.id == id } }
    when {
        advice == Advice.Thinking -> item { LoadingRow(stringResource(R.string.admin_advice_thinking)) }
        advice is Advice.Failed -> item { FailureText(advice.failure) }
        ready != null && advised == null && ready.reason.isNotBlank() -> item { AdviceNone(ready.reason) }
    }
    if (advised != null && ready != null) {
        item(key = "advised:${advised.id}") {
            ReleaseRow(release = advised, enabled = enabled, onClick = { onChoose(advised) }, advice = ready)
        }
    }
    items(releases.filter { it.id != advised?.id }, key = { it.id }) { release ->
        ReleaseRow(release = release, enabled = enabled, onClick = { onChoose(release) })
    }
}

/** Claude n'a rien retenu : sa raison, en clair. */
@Composable
private fun AdviceNone(reason: String) {
    AdminCard {
        HeyText(text = stringResource(R.string.admin_advice_none_title), style = HeyTheme.typography.label)
        HeyText(text = reason, style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted)
    }
}

/** Avancement, nombre de résultats et sources en échec. */
@Composable
private fun SearchStatus(reports: List<SourceReport>, pending: Int?, count: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (pending != null) {
            LoadingRow(
                if (pending > 0) {
                    pluralStringResource(R.plurals.admin_search_pending, pending, pending)
                } else {
                    stringResource(R.string.admin_searching)
                },
            )
        } else {
            HeyText(
                text = if (count == 0) stringResource(R.string.admin_search_none) else pluralStringResource(R.plurals.admin_search_count, count, count),
                color = HeyTheme.colors.onBackgroundMuted,
            )
        }
        reports.forEach { report ->
            report.failure?.let { failure ->
                HeyText(
                    text = stringResource(R.string.admin_source_failed, report.sourceName, stringResource(failure.labelRes())),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.error,
                )
            }
        }
    }
}

@Composable
private fun ReleaseRow(release: Release, enabled: Boolean, onClick: () -> Unit, advice: Advice.Ready? = null) {
    AdminCard(onClick = onClick.takeIf { enabled }) {
        if (advice != null) {
            StatusPill(
                text = stringResource(if (advice.automatic) R.string.admin_advice_found else R.string.admin_advice_badge),
                tone = StatusTone.Success,
                aiMark = true,
            )
            if (advice.reason.isNotBlank()) HeyText(text = advice.reason, style = HeyTheme.typography.label)
        }
        ReleaseSummary(release)
    }
}

/**
 * Une release, dans la liste comme dans la feuille d'envoi : la qualité en
 * pastilles, les chiffres, puis le nom brut en petit (sans pastille, il passe
 * en tête pour rester repérable).
 */
@Composable
private fun ReleaseSummary(release: Release) {
    val hasTags = release.info.tags().isNotEmpty()
    ReleaseTags(release)
    HeyText(text = releaseDetails(release), style = HeyTheme.typography.label)
    HeyText(
        text = softBreaks(release.title),
        style = if (hasTags) HeyTheme.typography.caption else HeyTheme.typography.body,
        color = HeyTheme.colors.onBackgroundMuted,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseTags(release: Release) {
    val tags = release.info.tags()
    if (tags.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { HeyTag(text = stringResource(it)) }
    }
}

/**
 * Nom brut d'une release, coupable en fin de ligne après chaque point, tiret
 * ou soulignement (espace sans largeur) : sinon il se coupe au milieu d'un mot.
 */
internal fun softBreaks(name: String): String = buildString(name.length + name.length / 4) {
    name.forEach { char ->
        append(char)
        if (char == '.' || char == '-' || char == '_') append('\u200B')
    }
}

/** « 4,2 Go · 120 sources · Indexeur · 3 nov. 2026 ». */
@Composable
private fun releaseDetails(release: Release): String {
    val parts = mutableListOf<String>()
    release.sizeBytes?.let { parts += bytesLabel(it.toLong()) }
    release.seeders?.let { parts += pluralStringResource(R.plurals.admin_seeders, it.toInt(), it.toInt()) }
    parts += release.indexer?.takeIf { it.isNotBlank() } ?: release.sourceName
    release.publishedAt?.let { parts += formatDate(it) }
    return parts.joinToString(" · ")
}

/** Pastille de choix exclusif (radio), cible d'au moins 48 dp. */
@Composable
private fun CategoryChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = HeyTheme.colors
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) colors.primaryFill else colors.glassFill)
            .border(1.dp, if (selected) colors.primaryFill else colors.glassBorder, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        HeyText(
            text = text,
            style = HeyTheme.typography.label,
            color = if (selected) colors.onPrimary else colors.onBackground,
        )
    }
}
