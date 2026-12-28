package app.heywatchlist.admin

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeyRow
import app.heywatchlist.ui.components.HeyRowGroup
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.IconBadge
import app.heywatchlist.ui.components.POSTER_ASPECT_RATIO
import app.heywatchlist.ui.components.RowChevron
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.seasonNumbersLabel
import uniffi.heywatchlist_core.AdminRequest
import uniffi.heywatchlist_core.MediaType

/**
 * Demandes de tous les comptes : « À faire » (problèmes, puis versions à
 * valider), « Bientôt sur Plex », et la liste complète derrière une ligne.
 */
@Composable
fun RequestsScreen(viewModel: RequestsViewModel, onOpen: (AdminRequest) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val all = state.filter == RequestsFilter.All
    val showOpen = { viewModel.setFilter(RequestsFilter.Open) }
    BackHandler(enabled = all, onBack = showOpen)
    Column(modifier = Modifier.fillMaxSize()) {
        if (all) {
            AdminHeader(title = stringResource(R.string.admin_requests_all), onBack = showOpen)
        } else {
            AdminHeader(title = stringResource(R.string.admin_tab_requests))
        }
        HeyPullToRefresh(
            refreshing = state.loading && state.requests.isNotEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize()) {
                val failure = state.failure
                val ready = failure == null && !(state.loading && state.requests.isEmpty())
                when {
                    failure != null -> item { FailurePanel(failure, onRetry = viewModel::refresh) }
                    !ready -> item { LoadingRow(stringResource(R.string.status_loading)) }
                    all && state.requests.isEmpty() -> item { EmptyText(stringResource(R.string.admin_requests_none)) }
                    !all && state.toDo.isEmpty() -> item { EmptyText(stringResource(R.string.admin_requests_none_open)) }
                }
                if (all) {
                    requestRows(state.requests, onOpen) { RequestStatusPill(it, Modifier.padding(top = 4.dp)) }
                } else {
                    section(R.string.admin_requests_to_do, state.toDo, onOpen) { ActionPill(it) }
                    section(R.string.watchlist_state_in_progress, state.soon, onOpen)
                    if (ready) item(key = "all") { AllRequests(state.waiting, onClick = { viewModel.setFilter(RequestsFilter.All) }) }
                }
            }
        }
    }
}

/** Titre, nombre et lignes d'une section ; rien si elle est vide. */
private fun LazyListScope.section(
    @StringRes title: Int,
    requests: List<AdminRequest>,
    onOpen: (AdminRequest) -> Unit,
    status: (@Composable (AdminRequest) -> Unit)? = null,
) {
    if (requests.isEmpty()) return
    item(key = title) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeyText(
                text = stringResource(title),
                style = HeyTheme.typography.title,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            HeyText(text = requests.size.toString(), color = HeyTheme.colors.onBackgroundMuted)
        }
    }
    requestRows(requests, onOpen, trailing = status)
    item(key = "$title-end") { Spacer(modifier = Modifier.height(24.dp)) }
}

private fun LazyListScope.requestRows(
    requests: List<AdminRequest>,
    onOpen: (AdminRequest) -> Unit,
    trailing: (@Composable (AdminRequest) -> Unit)? = null,
    below: (@Composable (AdminRequest) -> Unit)? = null,
) {
    itemsIndexed(requests, key = { _, request -> request.id }) { index, request ->
        val first = index == 0
        val last = index == requests.lastIndex
        GroupedCell(first = first, last = last) {
            RequestRow(request, posterShape(first, last), onClick = { onOpen(request) }, trailing = trailing, below = below)
        }
    }
}

/** Ligne compacte : affiche, titre, l'essentiel, et [trailing] ou un chevron. */
@Composable
private fun RequestRow(
    request: AdminRequest,
    shape: Shape,
    onClick: () -> Unit,
    trailing: (@Composable (AdminRequest) -> Unit)?,
    below: (@Composable (AdminRequest) -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(indication = LocalIndication.current, interactionSource = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeyPoster(url = request.posterUrl, modifier = Modifier.width(42.dp).aspectRatio(POSTER_ASPECT_RATIO), shape = shape)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            HeyText(text = request.title, style = HeyTheme.typography.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            HeyText(
                text = rowSubtitle(request),
                style = HeyTheme.typography.caption,
                color = HeyTheme.colors.onBackgroundMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            below?.invoke(request)
        }
        if (trailing != null) trailing(request) else RowChevron()
    }
}

/** Ce qu'il y a à faire sur une demande de « À faire ». */
@Composable
private fun ActionPill(request: AdminRequest) = when {
    request.problem != null -> StatusPill(stringResource(R.string.admin_status_problem), StatusTone.Danger, icon = HeyIcons.Alert)
    request.candidateTitle != null -> StatusPill(stringResource(R.string.admin_candidate_badge), StatusTone.Success, icon = HeyIcons.Star)
    else -> StatusPill(stringResource(R.string.admin_candidate_none), StatusTone.Info, icon = HeyIcons.Search)
}

@Composable
private fun AllRequests(waiting: Int?, onClick: () -> Unit) {
    HeyRowGroup {
        HeyRow(
            title = stringResource(R.string.admin_requests_all),
            subtitle = waiting?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.admin_requests_waiting, it, it) },
            badge = { IconBadge(HeyIcons.Inbox) },
            status = { RowChevron() },
            onClick = onClick,
        )
    }
}

/** « Film · Hugo », « Saisons 1, 2 · Léa et 1 autre », « Saison 2 · Téléchargement bloqué ». */
@Composable
private fun rowSubtitle(request: AdminRequest): String {
    val seasons = request.seasons.orEmpty()
    val what = when {
        request.mediaType == MediaType.MOVIE -> stringResource(R.string.kind_movie)
        seasons.isEmpty() -> stringResource(R.string.kind_series)
        else -> seasonNumbersLabel(seasons.map { it.toInt() }.sorted())
    }
    return listOfNotNull(what, request.problem?.let { stringResource(it.shortLabelRes()) } ?: followersShort(request)).joinToString(" · ")
}

/** « Léa », « Léa et 1 autre », « 3 personnes » ; `null` si plus personne ne suit. */
@Composable
private fun followersShort(request: AdminRequest): String? {
    val count = request.followers.size
    val first = request.followers.firstNotNullOfOrNull { it.displayName?.takeIf(String::isNotBlank) }
    return when {
        count == 0 -> null
        first == null -> pluralStringResource(R.plurals.admin_followers_count, count, count)
        count == 1 -> first
        else -> pluralStringResource(R.plurals.admin_followers_short, count - 1, first, count - 1)
    }
}

/** « Film · 2001 », « Série · 2008 · saisons 1, 2 ». */
@Composable
fun requestSubtitle(request: AdminRequest): String {
    val parts = mutableListOf(
        stringResource(if (request.mediaType == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series),
    )
    request.year?.let { parts += it.toString() }
    if (request.mediaType == MediaType.TV) {
        val seasons = request.seasons
        parts += if (seasons.isNullOrEmpty()) {
            stringResource(R.string.admin_seasons_all)
        } else {
            pluralStringResource(R.plurals.admin_seasons_some, seasons.size, seasons.sorted().joinToString(", "))
        }
    }
    return parts.joinToString(" · ")
}

/** « Demandé par Léa et 2 autres ». */
@Composable
fun followersLabel(request: AdminRequest): String {
    val names = request.followers.mapNotNull { it.displayName?.takeIf(String::isNotBlank) }
    val count = request.followers.size
    return when {
        count == 0 -> stringResource(R.string.admin_followers_none)
        names.isEmpty() -> pluralStringResource(R.plurals.admin_followers_anonymous, count, count)
        count == 1 -> stringResource(R.string.admin_followers_one, names.first())
        else -> pluralStringResource(R.plurals.admin_followers_many, count - 1, names.first(), count - 1)
    }
}
