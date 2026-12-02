package app.heywatchlist.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeySpinner
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import java.util.Locale
import uniffi.heywatchlist_core.AdminStats
import uniffi.heywatchlist_core.AiUse
import uniffi.heywatchlist_core.MonitoredService
import uniffi.heywatchlist_core.PeriodStats
import uniffi.heywatchlist_core.ServiceHealth
import uniffi.heywatchlist_core.ServiceState
import uniffi.heywatchlist_core.TopTitle

/**
 * Statistiques : l'état des services d'abord (ce qui coince se voit tout de
 * suite), puis les demandes de la période, la file, le cercle, les titres les
 * plus suivis et le coût de Claude du mois.
 */
@Composable
fun StatsScreen(viewModel: StatsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val stats = state.stats
    LaunchedEffect(viewModel) { viewModel.refresh() }
    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_stats_title))
        HeyPullToRefresh(
            refreshing = state.loading && stats != null,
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
                    state.loading && stats == null -> item { LoadingRow(stringResource(R.string.status_loading)) }
                }
                if (stats != null) {
                    item { StatsSection(stringResource(R.string.admin_stats_services)) }
                    item(key = "services") { Services(stats.services, state.qbit) }
                    item(key = "period") {
                        HeySegmented(
                            options = listOf(
                                stringResource(R.string.admin_stats_period_30_days),
                                stringResource(R.string.admin_stats_period_all_time),
                            ),
                            selectedIndex = state.period.ordinal,
                            onSelect = { viewModel.selectPeriod(StatsPeriod.entries[it]) },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                    state.periodStats?.let { period ->
                        item { StatsSection(stringResource(R.string.admin_stats_requests)) }
                        item(key = "requests") { Requests(period) }
                        item { StatsSection(stringResource(R.string.admin_stats_top)) }
                        item(key = "top") { Top(period.top) }
                    }
                    item { StatsSection(stringResource(R.string.admin_stats_queue)) }
                    item(key = "queue") { Queue(stats) }
                    item { StatsSection(stringResource(R.string.admin_stats_circle)) }
                    item(key = "circle") { Circle(stats) }
                    item { StatsSection(stringResource(R.string.admin_stats_ai)) }
                    item(key = "ai") { Ai(stats) }
                }
            }
        }
    }
}

@Composable
private fun StatsSection(text: String) {
    HeyText(
        text = text,
        style = HeyTheme.typography.title,
        modifier = Modifier.padding(top = 8.dp, start = 4.dp).semantics { heading() },
    )
}

/** Un chiffre et ce qu'il compte, côte à côte avec d'autres. */
@Composable
private fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        HeyText(text = value, style = HeyTheme.typography.headline, maxLines = 1)
        HeyText(text = label, style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted, maxLines = 2)
    }
}

/** Trois chiffres par ligne, de même largeur. */
@Composable
private fun Figures(vararg figures: Pair<String, String>) {
    AdminCard {
        figures.toList().chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { (value, label) -> Figure(value, label, Modifier.weight(1f)) }
                repeat(3 - row.size) { Column(Modifier.weight(1f)) {} }
            }
        }
    }
}

/** Services du serveur, avec qBittorrent juste après Plex ; `qbit` nul : test en cours. */
@Composable
private fun Services(services: List<ServiceHealth>, qbit: ServiceHealth?) {
    val afterPlex = services.indexOfFirst { it.service == MonitoredService.PLEX } + 1
    val rows: List<ServiceHealth?> = services.take(afterPlex) + listOf(qbit) + services.drop(afterPlex)
    ServiceGroup {
        rows.forEachIndexed { index, health ->
            if (index > 0) RowDivider()
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val service = health?.service ?: MonitoredService.QBITTORRENT
                val icon = serviceIcon(service)
                if (icon != null) IconBadge(icon) else AiBadge()
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    HeyText(text = serviceName(service), style = HeyTheme.typography.label, maxLines = 1)
                    health?.let { serviceDetail(it) }?.let {
                        HeyText(
                            text = it,
                            style = HeyTheme.typography.caption,
                            color = HeyTheme.colors.onBackgroundMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (health == null) HeySpinner(description = stringResource(R.string.admin_testing)) else ServicePill(health.state)
            }
        }
    }
}

private fun serviceIcon(service: MonitoredService) = when (service) {
    MonitoredService.PLEX -> HeyIcons.Film
    MonitoredService.QBITTORRENT -> HeyIcons.Download
    MonitoredService.SOURCES -> HeyIcons.Search
    MonitoredService.ASSISTANT -> null // le libellé « IA », pas une icône
    MonitoredService.TASKS -> HeyIcons.Clock
}

@Composable
private fun serviceName(service: MonitoredService): String = stringResource(
    when (service) {
        MonitoredService.PLEX -> R.string.admin_stats_service_plex
        MonitoredService.QBITTORRENT -> R.string.admin_stats_service_qbit
        MonitoredService.SOURCES -> R.string.admin_stats_service_sources
        MonitoredService.ASSISTANT -> R.string.admin_stats_service_assistant
        MonitoredService.TASKS -> R.string.admin_stats_service_tasks
    },
)

/** « En panne depuis le 1 déc., 14:05 », ou « Vérifié le … ». */
@Composable
private fun serviceDetail(health: ServiceHealth): String? {
    val since = health.since
    val checked = health.checkedAt
    return when {
        health.state == ServiceState.OFF -> stringResource(R.string.admin_stats_service_off_detail)
        since != null -> stringResource(R.string.admin_stats_service_since, formatDateTime(since))
        checked != null -> stringResource(R.string.admin_stats_service_checked, formatDateTime(checked))
        else -> null
    }
}

@Composable
private fun ServicePill(state: ServiceState) {
    when (state) {
        ServiceState.OK -> StatusPill(stringResource(R.string.admin_stats_state_ok), StatusTone.Success, icon = HeyIcons.Check)
        ServiceState.WARNING -> StatusPill(stringResource(R.string.admin_stats_state_warning), StatusTone.Progress, icon = HeyIcons.Alert)
        ServiceState.DOWN -> StatusPill(stringResource(R.string.admin_stats_state_down), StatusTone.Danger, icon = HeyIcons.Alert)
        ServiceState.UNKNOWN -> StatusPill(stringResource(R.string.admin_stats_state_unknown), StatusTone.Neutral)
        ServiceState.OFF -> StatusPill(stringResource(R.string.admin_stats_state_off), StatusTone.Neutral)
    }
}

@Composable
private fun Requests(period: PeriodStats) {
    Figures(
        period.added.toString() to stringResource(R.string.admin_stats_added),
        period.available.toString() to stringResource(R.string.admin_stats_available),
        delayLabel(period.medianDelaySeconds) to stringResource(R.string.admin_stats_median_delay),
        period.addedMovies.toString() to stringResource(R.string.admin_stats_movies),
        period.addedSeries.toString() to stringResource(R.string.admin_stats_series),
        period.refused.toString() to stringResource(R.string.admin_stats_refused),
    )
}

/** « 3 j », « 5 h », « < 1 h » ; « – » sans arrivée sur la période. */
@Composable
private fun delayLabel(seconds: Long?): String = when {
    seconds == null -> stringResource(R.string.admin_stats_none)
    seconds < 3_600 -> stringResource(R.string.admin_stats_delay_under_hour)
    seconds < 48 * 3_600 -> stringResource(R.string.admin_stats_delay_hours, (seconds / 3_600).toInt())
    else -> stringResource(R.string.admin_stats_delay_days, ((seconds + 43_200) / 86_400).toInt())
}

@Composable
private fun Top(titles: List<TopTitle>) {
    if (titles.isEmpty()) {
        EmptyText(stringResource(R.string.admin_stats_top_none))
        return
    }
    ServiceGroup {
        titles.forEachIndexed { index, title ->
            if (index > 0) RowDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HeyText(
                    text = (index + 1).toString(),
                    style = HeyTheme.typography.label,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
                HeyText(
                    text = title.year?.let { stringResource(R.string.admin_stats_title_year, title.title, it.toInt()) } ?: title.title,
                    style = HeyTheme.typography.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val followers = title.followers.toInt()
                HeyText(
                    text = pluralStringResource(R.plurals.admin_stats_followers, followers, followers),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
            }
        }
    }
}

@Composable
private fun Queue(stats: AdminStats) {
    val queue = stats.queue
    Figures(
        queue.waiting.toString() to stringResource(R.string.admin_stats_waiting),
        queue.inProgress.toString() to stringResource(R.string.admin_stats_in_progress),
        queue.waitingLong.toString() to stringResource(R.string.admin_stats_waiting_long),
        queue.withoutRelease.toString() to stringResource(R.string.admin_stats_without_release),
        queue.searchFailed.toString() to stringResource(R.string.admin_stats_search_failed),
    )
}

@Composable
private fun Circle(stats: AdminStats) {
    val circle = stats.circle
    Figures(
        circle.members.toString() to stringResource(R.string.admin_stats_members),
        circle.associated.toString() to stringResource(R.string.admin_stats_associated),
        circle.free.toString() to stringResource(R.string.admin_stats_free),
        circle.active7Days.toString() to stringResource(R.string.admin_stats_active_7_days),
        circle.active30Days.toString() to stringResource(R.string.admin_stats_active_30_days),
        circle.new30Days.toString() to stringResource(R.string.admin_stats_new_30_days),
        stringResource(R.string.admin_stats_platforms_value, circle.android.toInt(), circle.ios.toInt()) to
            stringResource(R.string.admin_stats_platforms),
    )
}

/** « 18,40 $ ». */
@Composable
private fun dollars(cents: UInt): String =
    stringResource(R.string.admin_stats_cost, String.format(Locale.FRANCE, "%.2f", cents.toLong() / 100.0))

@Composable
private fun Ai(stats: AdminStats) {
    val ai = stats.ai
    AdminCard {
        Figure(
            value = dollars(ai.costCents),
            label = pluralStringResource(R.plurals.admin_stats_ai_calls, ai.calls.toInt(), ai.calls.toInt()),
        )
        ai.uses.forEach { use ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                HeyText(
                    text = stringResource(
                        when (use.usage) {
                            AiUse.RECOMMEND -> R.string.admin_stats_ai_recommend
                            AiUse.PICKS -> R.string.admin_stats_ai_picks
                            AiUse.ASK -> R.string.admin_stats_ai_ask
                        },
                    ),
                    modifier = Modifier.weight(1f),
                )
                HeyText(
                    text = pluralStringResource(R.plurals.admin_stats_ai_calls, use.calls.toInt(), use.calls.toInt()),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
                HeyText(text = dollars(use.costCents), style = HeyTheme.typography.label)
            }
        }
        HeyText(
            text = stringResource(R.string.admin_stats_ai_note),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
        )
    }
}
