package app.heywatchlist.admin

import androidx.annotation.StringRes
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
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
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyRow
import app.heywatchlist.ui.components.HeyRowDivider
import app.heywatchlist.ui.components.HeyRowGroup
import app.heywatchlist.ui.components.HeyTag
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.HeyTextField
import app.heywatchlist.ui.components.IconBadge
import app.heywatchlist.ui.components.POSTER_ASPECT_RATIO
import app.heywatchlist.ui.components.RowChevron
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import uniffi.heywatchlist_core.AdminRequest
import uniffi.heywatchlist_core.MediaType
import uniffi.heywatchlist_core.Release
import uniffi.heywatchlist_core.RequestStatus
import uniffi.heywatchlist_core.SourceReport

/**
 * Fiche d'une demande : un seul gros bouton, l'envoi de la version conseillée ;
 * autres versions, recherche, « Déjà sur Plex » et refus en lignes dessous.
 * Sans version conseillée, la liste complète suit. [onChanged] reçoit la
 * demande à jour après chaque action.
 */
@Composable
fun RequestScreen(viewModel: RequestViewModel, onBack: () -> Unit, onChanged: (AdminRequest) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val request = state.request
    LaunchedEffect(request) { onChanged(request) }
    val working = state.action == RequestAction.Working
    var searching by rememberSaveable { mutableStateOf(false) }
    var showOthers by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = request.title, onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            item { RequestSummary(request) }
            if (state.action != RequestAction.Idle) {
                item { ActionFeedback(state.action, onRetryStatus = viewModel::retryStatus) }
            }
            // Torrent parti mais statut non enregistré : seule la nouvelle tentative compte.
            if (state.action is RequestAction.NotSaved) return@LazyColumn

            val advised = state.advised
            if (request.status != RequestStatus.AVAILABLE) {
                if (advised != null) {
                    item(key = "advised") { AdvisedCard(advised, enabled = !working, onSend = { viewModel.choose(advised.release) }) }
                } else {
                    searchStatus(state)
                }
                if (state.needsSearch) {
                    item(key = "search-first") {
                        HeyButton(
                            text = stringResource(R.string.admin_search_first),
                            onClick = viewModel::search,
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                val others = state.releases.filter { it.id != advised?.release?.id }
                item(key = "versions") {
                    VersionRows(
                        others = others.size.takeIf { advised != null && it > 0 },
                        expanded = showOthers,
                        onToggleOthers = { showOthers = !showOthers },
                        onSearch = { searching = true },
                    )
                }
                if (advised != null && showOthers) releaseRows(others, enabled = !working, onChoose = viewModel::choose)
            }
            item(key = "actions") {
                RequestActions(
                    status = request.status,
                    enabled = !working,
                    onMarkAvailable = viewModel::askMarkAvailable,
                    onReopen = viewModel::reopen,
                    onRefuse = viewModel::openRefusal,
                )
            }
            if (request.status != RequestStatus.AVAILABLE && advised == null) {
                releaseRows(state.releases, enabled = !working, onChoose = viewModel::choose)
            }
        }
    }

    if (searching) {
        SearchSheet(
            title = viewModel.searchTitle,
            onTitleChange = { viewModel.searchTitle = it },
            season = viewModel.season.takeIf { request.mediaType == MediaType.TV },
            onSeasonChange = { viewModel.season = it.filter(Char::isDigit).take(3) },
            onSearch = viewModel::search,
            onDismiss = { searching = false },
        )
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

    // Confirmation bien visible, même quand le haut de la fiche est hors de l'écran.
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
        request.releaseTitle?.takeIf { request.status == RequestStatus.IN_PROGRESS }?.let {
            HeyText(text = stringResource(R.string.admin_release_sent, it), style = HeyTheme.typography.caption)
        }
        request.refusalReason?.takeIf { request.status == RequestStatus.REFUSED }?.let {
            HeyText(text = stringResource(R.string.admin_refused_because, it), style = HeyTheme.typography.caption)
        }
    }
}

/** Où en est la dernière action. */
@Composable
private fun ActionFeedback(action: RequestAction, onRetryStatus: () -> Unit) {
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
    }
}

/** La version conseillée par Claude, sa raison, et le bouton d'envoi. */
@Composable
private fun AdvisedCard(advised: AdvisedRelease, enabled: Boolean, onSend: () -> Unit) {
    val release = advised.release
    AdminCard {
        StatusPill(
            text = stringResource(if (advised.advice.automatic) R.string.admin_advice_found else R.string.admin_advice_badge),
            tone = StatusTone.Success,
            aiMark = true,
        )
        if (advised.advice.reason.isNotBlank()) HeyText(text = advised.advice.reason, style = HeyTheme.typography.label)
        // Le nom brut et la source sont dans la feuille d'envoi.
        ReleaseSummary(release, brief = true)
        HeyButton(
            text = stringResource(R.string.admin_send),
            onClick = onSend,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** [others] : nombre d'autres versions, `null` s'il n'y a pas lieu de les montrer à part. */
@Composable
private fun VersionRows(others: Int?, expanded: Boolean, onToggleOthers: () -> Unit, onSearch: () -> Unit) {
    HeyRowGroup {
        if (others != null) {
            HeyRow(
                title = stringResource(R.string.admin_other_versions),
                subtitle = pluralStringResource(R.plurals.admin_other_versions_count, others, others),
                badge = { IconBadge(HeyIcons.Film) },
                status = { RowChevron(expanded = expanded) },
                onClick = onToggleOthers,
            )
            HeyRowDivider()
        }
        HeyRow(
            title = stringResource(R.string.admin_search_other_title),
            subtitle = null,
            badge = { IconBadge(HeyIcons.Search) },
            status = { RowChevron() },
            onClick = onSearch,
        )
    }
}

/** Ce qu'on peut décider sans envoyer de version. */
@Composable
private fun RequestActions(
    status: RequestStatus,
    enabled: Boolean,
    onMarkAvailable: () -> Unit,
    onReopen: () -> Unit,
    onRefuse: () -> Unit,
) {
    val rows = buildList<@Composable () -> Unit> {
        // Titre déjà sur Plex avant les webhooks, ou arrivée qu'ils n'ont pas vue.
        if (status != RequestStatus.AVAILABLE) {
            add { ActionRow(R.string.admin_mark_available, HeyIcons.Play, enabled, onMarkAvailable) }
        }
        // « Sur Plex » posé par erreur : on peut revenir à « Demandé ».
        if (status != RequestStatus.REQUESTED) add { ActionRow(R.string.admin_reopen, HeyIcons.Clock, enabled, onReopen) }
        if (status.isOpen()) add { ActionRow(R.string.admin_refuse, HeyIcons.Close, enabled, onRefuse, danger = true) }
    }
    HeyRowGroup {
        rows.forEachIndexed { index, row ->
            if (index > 0) HeyRowDivider()
            row()
        }
    }
}

@Composable
private fun ActionRow(@StringRes title: Int, icon: ImageVector, enabled: Boolean, onClick: () -> Unit, danger: Boolean = false) {
    val colors = HeyTheme.colors
    HeyRow(
        title = stringResource(title),
        subtitle = null,
        badge = { IconBadge(icon, tint = if (danger) colors.error else colors.primary) },
        status = {},
        onClick = onClick,
        enabled = enabled,
        titleColor = if (danger) colors.error else colors.onBackground,
    )
}

/** Recherche avec un autre titre (titre original, sans l'année…) ou une autre saison. */
@Composable
private fun SearchSheet(
    title: String,
    onTitleChange: (String) -> Unit,
    season: String?,
    onSeasonChange: (String) -> Unit,
    onSearch: () -> Unit,
    onDismiss: () -> Unit,
) {
    AdminDialog(title = stringResource(R.string.admin_search_other_title), onDismiss = onDismiss) { sheet ->
        val submit = {
            if (title.isNotBlank()) {
                onSearch()
                sheet.close()
            }
        }
        HeyTextField(
            value = title,
            onValueChange = onTitleChange,
            placeholder = stringResource(R.string.admin_search_placeholder),
            label = stringResource(R.string.admin_search_label),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
        )
        if (season != null) {
            HeyTextField(
                value = season,
                onValueChange = onSeasonChange,
                placeholder = stringResource(R.string.admin_season_placeholder),
                label = stringResource(R.string.admin_season_label),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
            )
        }
        HeyButton(
            text = stringResource(R.string.admin_search),
            onClick = submit,
            enabled = title.isNotBlank(),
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

/** Où en sont la recherche et l'avis de Claude, tant qu'aucune version n'est conseillée. */
private fun LazyListScope.searchStatus(state: RequestUiState) {
    when (val search = state.search) {
        ReleaseSearch.Idle -> return
        is ReleaseSearch.Failed -> item { AdminCard { FailureText(search.failure) } }
        is ReleaseSearch.Running -> item { SearchStatus(search.reports, pending = search.pending, count = search.releases.size) }
        is ReleaseSearch.Done -> item { SearchStatus(search.reports, pending = null, count = search.releases.size) }
    }
    when (val advice = state.advice) {
        Advice.None -> Unit
        Advice.Thinking -> item { LoadingRow(stringResource(R.string.admin_advice_thinking)) }
        is Advice.Failed -> item { FailureText(advice.failure) }
        is Advice.Ready -> if (advice.reason.isNotBlank()) item { AdviceNone(advice.reason) }
    }
}

private fun LazyListScope.releaseRows(releases: List<Release>, enabled: Boolean, onChoose: (Release) -> Unit) {
    items(releases, key = { it.id }) { release ->
        AdminCard(onClick = { onChoose(release) }.takeIf { enabled }) { ReleaseSummary(release) }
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

/**
 * Une release, dans la liste comme dans la feuille d'envoi : la qualité en
 * pastilles, les chiffres, puis le nom brut en petit (sans pastille, il passe
 * en tête pour rester repérable). [brief] : sans la source, la date ni le nom,
 * sauf s'il est seul à décrire la release.
 */
@Composable
private fun ReleaseSummary(release: Release, brief: Boolean = false) {
    val hasTags = release.info.tags().isNotEmpty()
    ReleaseTags(release)
    HeyText(text = releaseDetails(release, brief), style = HeyTheme.typography.label)
    if (brief && hasTags) return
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
private fun releaseDetails(release: Release, brief: Boolean): String {
    val parts = mutableListOf<String>()
    release.sizeBytes?.let { parts += bytesLabel(it.toLong()) }
    release.seeders?.let { parts += pluralStringResource(R.plurals.admin_seeders, it.toInt(), it.toInt()) }
    if (!brief) {
        parts += release.indexer?.takeIf { it.isNotBlank() } ?: release.sourceName
        release.publishedAt?.let { parts += formatDate(it) }
    }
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
