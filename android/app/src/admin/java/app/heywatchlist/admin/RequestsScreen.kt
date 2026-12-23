package app.heywatchlist.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.core.toProgress
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPoster
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.POSTER_ASPECT_RATIO
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.watchlist.seasonProgressLabel
import uniffi.heywatchlist_core.AdminRequest
import uniffi.heywatchlist_core.MediaType
import uniffi.heywatchlist_core.RequestStatus

/** Demandes de tous les comptes, les plus anciennes d'abord. */
@Composable
fun RequestsScreen(viewModel: RequestsViewModel, onOpen: (AdminRequest) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_tab_requests))
        HeySegmented(
            options = listOf(stringResource(R.string.admin_requests_open), stringResource(R.string.admin_requests_all)),
            selectedIndex = state.filter.ordinal,
            onSelect = { viewModel.setFilter(RequestsFilter.entries[it]) },
            modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 280.dp),
        )
        HeyPullToRefresh(
            refreshing = state.loading && state.requests.isNotEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                val failure = state.failure
                when {
                    failure != null -> item { FailurePanel(failure, onRetry = viewModel::refresh) }
                    state.loading && state.requests.isEmpty() -> item { LoadingRow(stringResource(R.string.status_loading)) }
                    state.requests.isEmpty() -> item {
                        EmptyText(
                            stringResource(
                                if (state.filter == RequestsFilter.Open) R.string.admin_requests_none_open else R.string.admin_requests_none,
                            ),
                        )
                    }
                }
                items(state.requests, key = { it.id }) { request ->
                    RequestRow(request = request, onClick = { onOpen(request) })
                }
            }
        }
    }
}

@Composable
private fun RequestRow(request: AdminRequest, onClick: () -> Unit) {
    AdminCard(onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            HeyPoster(
                url = request.posterUrl,
                modifier = Modifier.width(64.dp).aspectRatio(POSTER_ASPECT_RATIO),
                shape = RoundedCornerShape(12.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HeyText(
                    text = request.title,
                    style = HeyTheme.typography.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                HeyText(
                    text = requestSubtitle(request),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                    maxLines = if (request.seasonProgress == null) 2 else 4,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FollowerAvatars(request)
                    HeyText(
                        text = followersLabel(request),
                        style = HeyTheme.typography.caption,
                        color = HeyTheme.colors.onBackgroundMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RequestStatusPill(request)
                    AutoSearchHint(request)
                }
            }
        }
    }
}

/** Recherche automatique : release trouvée, ou toujours rien. */
@Composable
private fun AutoSearchHint(request: AdminRequest) {
    if (request.status != RequestStatus.REQUESTED) return
    when {
        request.candidateTitle != null -> StatusPill(
            text = stringResource(R.string.admin_candidate_badge),
            tone = StatusTone.Success,
            icon = HeyIcons.Star,
        )
        request.autoCheckedAt != null -> HeyText(
            text = stringResource(R.string.admin_candidate_waiting),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Initiales des personnes qui suivent la demande (trois au plus), décoratives : le texte voisin les nomme. */
@Composable
private fun FollowerAvatars(request: AdminRequest) {
    val names = request.followers.mapNotNull { it.displayName?.takeIf(String::isNotBlank) }.take(3)
    if (names.isEmpty()) return
    // Les pastilles se chevauchent un peu.
    Box {
        names.forEachIndexed { index, name ->
            InitialAvatar(name = name, size = 22.dp, modifier = Modifier.padding(start = 16.dp * index))
        }
    }
}

/** « Film · 2001 », « Série · 2008 · saisons 1, 2 », ou le détail par saison d'une série envoyée en partie. */
@Composable
fun requestSubtitle(request: AdminRequest): String {
    val parts = mutableListOf(
        stringResource(if (request.mediaType == MediaType.MOVIE) R.string.kind_movie else R.string.kind_series),
    )
    request.year?.let { parts += it.toString() }
    if (request.mediaType == MediaType.TV) {
        val seasons = request.seasons
        val progress = request.seasonProgress
        parts += if (progress != null) {
            seasonProgressLabel(progress.toProgress())
        } else if (seasons.isNullOrEmpty()) {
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
