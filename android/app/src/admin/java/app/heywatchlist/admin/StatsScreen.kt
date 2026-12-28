package app.heywatchlist.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeyRowDivider
import app.heywatchlist.ui.components.HeyRowGroup
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.theme.HeyTheme
import java.util.Locale
import uniffi.heywatchlist_core.AdminStats
import uniffi.heywatchlist_core.AiUse
import uniffi.heywatchlist_core.PeriodStats
import uniffi.heywatchlist_core.TopTitle

/**
 * Statistiques : les demandes de la période, les titres les plus suivis et le
 * coût de Claude du mois. L'état des services est dans Réglages.
 */
@Composable
fun StatsScreen(viewModel: StatsViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val stats = state.stats
    // Déjà lues par Réglages, sauf si le système a recréé l'app sur cet écran.
    LaunchedEffect(viewModel) { viewModel.ensureLoaded() }
    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_stats_title), onBack = onBack)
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
                    item(key = "period") {
                        HeySegmented(
                            options = listOf(
                                stringResource(R.string.admin_stats_period_30_days),
                                stringResource(R.string.admin_stats_period_all_time),
                            ),
                            selectedIndex = state.period.ordinal,
                            onSelect = { viewModel.selectPeriod(StatsPeriod.entries[it]) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    state.periodStats?.let { period ->
                        item(key = "requests") { Requests(period) }
                        item { StatsSection(stringResource(R.string.admin_stats_top)) }
                        item(key = "top") { Top(period.top.take(TOP_TITLES)) }
                    }
                    item { StatsSection(stringResource(R.string.admin_stats_ai)) }
                    item(key = "ai") { Ai(stats) }
                }
            }
        }
    }
}

/** Titres les plus suivis affichés. */
private const val TOP_TITLES = 3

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

/** Demandes de la période : ajoutées, arrivées, délai. */
@Composable
private fun Requests(period: PeriodStats) {
    AdminCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Figure(period.added.toString(), stringResource(R.string.admin_stats_added), Modifier.weight(1f))
            Figure(period.available.toString(), stringResource(R.string.admin_stats_available), Modifier.weight(1f))
            Figure(delayLabel(period.medianDelaySeconds), stringResource(R.string.admin_stats_median_delay), Modifier.weight(1f))
        }
    }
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
    HeyRowGroup {
        titles.forEachIndexed { index, title ->
            if (index > 0) HeyRowDivider()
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
