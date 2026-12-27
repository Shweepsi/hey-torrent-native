package app.heywatchlist.admin

import android.net.Uri
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.components.AiMark
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcon
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeySegmented
import app.heywatchlist.ui.components.HeySpinner
import app.heywatchlist.ui.components.HeyStatusLine
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.HeyTextField
import app.heywatchlist.ui.components.StatusKind
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.components.glassEdge
import app.heywatchlist.ui.theme.HeyTheme
import uniffi.heywatchlist_core.AdminStats
import uniffi.heywatchlist_core.AssistantStatus
import uniffi.heywatchlist_core.AutomationStatus
import uniffi.heywatchlist_core.MonitoredService
import uniffi.heywatchlist_core.PlexStatus
import uniffi.heywatchlist_core.ServiceHealth

/** Ce que montre la feuille d'édition ouverte. */
private sealed interface Editing {
    val key: String

    data class Source(val id: String) : Editing {
        override val key = "source:$id"
    }

    data object Qbit : Editing {
        override val key = "qbit"
    }

    data object Sources : Editing {
        override val key = "sources"
    }

    data object Assistant : Editing {
        override val key = "assistant"
    }

    data object Plex : Editing {
        override val key = "plex"
    }

    companion object {
        fun from(key: String?): Editing? = when {
            key == null -> null
            key == Qbit.key -> Qbit
            key == Sources.key -> Sources
            key == Assistant.key -> Assistant
            key == Plex.key -> Plex
            key.startsWith("source:") -> Source(key.removePrefix("source:"))
            else -> null
        }
    }
}

/**
 * Réglages de l'espace admin : comptes et statistiques, puis une ligne par
 * service avec un seul état (test fait d'ici et surveillance du serveur
 * réunis, voir [ServiceLevel]) et une feuille pour ses champs. Rien n'est
 * préconfiguré. [plexNotifications], l'adresse des webhooks, est dans la
 * feuille de Plex.
 */
@Composable
fun SettingsScreen(
    viewModel: ServersViewModel,
    stats: StatsViewModel,
    onOpenAccounts: () -> Unit,
    onOpenStats: () -> Unit,
    plexNotifications: @Composable () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val statsState by stats.uiState.collectAsStateWithLifecycle()
    val form = viewModel.form
    var editingKey by rememberSaveable { mutableStateOf<String?>(null) }
    val close = { editingKey = null }

    LaunchedEffect(state.loading) {
        if (!state.loading) viewModel.testUntested()
    }
    LaunchedEffect(stats) { stats.refresh() }

    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_tab_settings))
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            item(key = "pages") { Pages(statsState.stats, onOpenAccounts, onOpenStats) }
            if (state.loading) item { LoadingRow(stringResource(R.string.admin_servers_syncing)) }
            state.syncFailure?.let { failure ->
                item {
                    AdminCard {
                        FailureText(failure)
                        HeyText(text = stringResource(R.string.admin_servers_local_copy), style = HeyTheme.typography.caption)
                    }
                }
            }
            state.saveFailure?.let { item { FailureText(it) } }
            if (state.saved) {
                item { HeyStatusLine(text = stringResource(R.string.admin_servers_saved), kind = StatusKind.Success) }
            }
            item { SectionLabel(stringResource(R.string.admin_settings_services)) }
            item(key = "services") {
                Services(form, state, statsState.stats?.services.orEmpty(), onOpen = { editingKey = it.key })
            }
            item(key = "clear") { ClearRequests(state.clear, onAsk = viewModel::askClearRequests) }
        }
    }

    val save = {
        viewModel.save()
        close()
    }
    if (state.clear == ClearState.Confirming) {
        ClearRequestsSheet(onConfirm = viewModel::clearRequests, onDismiss = viewModel::cancelClearRequests)
    }
    when (val editing = Editing.from(editingKey)) {
        null -> Unit
        is Editing.Source -> {
            val source = form.sources.firstOrNull { it.id == editing.id }
            if (source == null) {
                close()
            } else {
                SourceSheet(
                    source = source,
                    test = state.sourceTests[source.id],
                    saving = state.saving,
                    onChange = { change -> viewModel.editSource(source.id, change) },
                    onTest = { viewModel.testSource(source.id) },
                    onRemove = {
                        viewModel.removeSource(source.id)
                        close()
                    },
                    onSave = save,
                    onDismiss = close,
                )
            }
        }
        Editing.Qbit -> QbitSheet(
            form = form,
            test = state.qbitTest,
            saving = state.saving,
            onChange = viewModel::edit,
            onTest = viewModel::testQbittorrent,
            onSave = save,
            onDismiss = close,
        )
        Editing.Sources -> SourcesSheet(
            form = form,
            tests = state.sourceTests,
            automation = state.automation,
            onOpen = { editingKey = Editing.Source(it).key },
            onAdd = { editingKey = Editing.Source(viewModel.addSource()).key },
            onDismiss = close,
        )
        Editing.Assistant -> AssistantSheet(
            form = form,
            automation = state.automation,
            saving = state.saving,
            onChange = viewModel::edit,
            onSave = save,
            onDismiss = close,
        )
        Editing.Plex -> PlexSheet(
            form = form,
            test = state.plexTest,
            automation = state.automation,
            saving = state.saving,
            onChange = viewModel::edit,
            onTest = viewModel::testPlex,
            onSave = save,
            onDismiss = close,
            notifications = plexNotifications,
        )
    }
}

/** Les deux écrans rangés sous Réglages, avec le chiffre qui les résume. */
@Composable
private fun Pages(stats: AdminStats?, onOpenAccounts: () -> Unit, onOpenStats: () -> Unit) {
    ServiceGroup {
        ServiceRow(
            title = stringResource(R.string.admin_accounts_title),
            subtitle = stats?.circle?.let {
                val members = it.members.toInt()
                pluralStringResource(R.plurals.admin_accounts_summary, members, members, it.active30Days.toInt())
            },
            badge = { IconBadge(HeyIcons.People) },
            status = { RowChevron() },
            onClick = onOpenAccounts,
        )
        RowDivider()
        ServiceRow(
            title = stringResource(R.string.admin_stats_title),
            subtitle = stats?.last30Days?.available?.toInt()?.let { pluralStringResource(R.plurals.admin_stats_summary, it, it) },
            badge = { IconBadge(HeyIcons.Chart) },
            status = { RowChevron() },
            onClick = onOpenStats,
        )
    }
}

/** Une ligne par service ; la tâche horaire du serveur n'apparaît que si elle a un problème. */
@Composable
private fun Services(form: ServerForm, state: ServersUiState, health: List<ServiceHealth>, onOpen: (Editing) -> Unit) {
    fun of(service: MonitoredService) = health.firstOrNull { it.service == service }
    val sources = form.sources.filter { it.enabled }
    ServiceGroup {
        val plex = of(MonitoredService.PLEX)
        MonitoredRow(
            title = stringResource(R.string.admin_plex_title),
            subtitle = stringResource(if (form.plexUrl.isBlank()) R.string.admin_plex_webhooks_only else R.string.admin_plex_summary),
            badge = { IconBadge(HeyIcons.Play) },
            level = serviceLevel(form.plexSettings() != null, state.plexTest, plex),
            health = plex,
            onClick = { onOpen(Editing.Plex) },
        )
        RowDivider()
        MonitoredRow(
            title = stringResource(R.string.admin_qbit_title),
            subtitle = stringResource(if (form.qbitUrl.isBlank()) R.string.admin_not_configured else R.string.admin_qbit_summary),
            badge = { IconBadge(HeyIcons.Download) },
            level = serviceLevel(form.qbitSettings() != null, state.qbitTest, health = null),
            health = null,
            onClick = { onOpen(Editing.Qbit) },
        )
        RowDivider()
        val search = of(MonitoredService.SOURCES)
        MonitoredRow(
            title = stringResource(R.string.admin_sources_title),
            subtitle = if (sources.isEmpty()) {
                stringResource(R.string.admin_not_configured)
            } else {
                pluralStringResource(R.plurals.admin_sources_summary, sources.size, sources.size)
            },
            badge = { IconBadge(HeyIcons.Search) },
            level = sourcesLevel(sources.map { state.sourceTests[it.id] }, search),
            health = search,
            onClick = { onOpen(Editing.Sources) },
        )
        RowDivider()
        val assistant = of(MonitoredService.ASSISTANT)
        MonitoredRow(
            title = stringResource(R.string.admin_assistant_title),
            subtitle = stringResource(
                when {
                    form.anthropicKey.isBlank() -> R.string.admin_not_configured
                    !form.automationReady -> R.string.admin_assistant_needs_source
                    else -> R.string.admin_assistant_summary
                },
            ),
            badge = { AiBadge() },
            level = serviceLevel(form.automationReady, test = null, health = assistant),
            health = assistant,
            onClick = { onOpen(Editing.Assistant) },
        )
        val tasks = of(MonitoredService.TASKS)
        val tasksLevel = serviceLevel(configured = true, test = null, health = tasks)
        if (tasksLevel == ServiceLevel.Down || tasksLevel == ServiceLevel.Partial) {
            RowDivider()
            MonitoredRow(
                title = stringResource(R.string.admin_service_tasks),
                subtitle = null,
                badge = { IconBadge(HeyIcons.Clock) },
                level = tasksLevel,
                health = tasks,
                onClick = null,
            )
        }
    }
}

/** Ligne d'un service : ce qu'il fait, ou depuis quand il est en panne, et son état. */
@Composable
private fun MonitoredRow(
    title: String,
    subtitle: String?,
    badge: @Composable () -> Unit,
    level: ServiceLevel,
    health: ServiceHealth?,
    onClick: (() -> Unit)?,
) {
    val since = health?.since?.takeIf { level == ServiceLevel.Down }
    ServiceRow(
        title = title,
        subtitle = since?.let { stringResource(R.string.admin_service_since, formatDateTime(it)) } ?: subtitle,
        badge = badge,
        status = { LevelPill(level) },
        onClick = onClick,
    )
}

/** Rien pour un service pas réglé (la ligne le dit) ou pas encore vu. */
@Composable
private fun LevelPill(level: ServiceLevel) {
    when (level) {
        ServiceLevel.Off, ServiceLevel.Unknown -> Unit
        ServiceLevel.Checking -> HeySpinner(description = stringResource(R.string.admin_testing))
        ServiceLevel.Ok -> StatusPill(stringResource(R.string.admin_service_ok), StatusTone.Success, icon = HeyIcons.Check)
        ServiceLevel.Partial -> StatusPill(stringResource(R.string.admin_service_partial), StatusTone.Progress, icon = HeyIcons.Alert)
        ServiceLevel.Down -> StatusPill(stringResource(R.string.admin_service_down), StatusTone.Danger, icon = HeyIcons.Alert)
    }
}

/** Titre d'un groupe de lignes. */
@Composable
private fun SectionLabel(text: String) {
    HeyText(
        text = text,
        style = HeyTheme.typography.label,
        color = HeyTheme.colors.onBackgroundMuted,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() },
    )
}

/** Groupe de lignes sur une même surface de verre (sans flou : la liste défile). */
@Composable
internal fun ServiceGroup(content: @Composable () -> Unit) {
    val colors = HeyTheme.colors
    val shape = HeyTheme.shapes.card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glassFill)
            .border(1.dp, glassEdge(colors), shape)
            .padding(vertical = 4.dp),
    ) { content() }
}

@Composable
internal fun RowDivider() {
    Box(
        modifier = Modifier
            .padding(start = 66.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(HeyTheme.colors.glassBorder),
    )
}

/** Une ligne : pastille, nom, détail, état ; toute la ligne se touche si [onClick] est donné. */
@Composable
internal fun ServiceRow(
    title: String,
    subtitle: String?,
    badge: @Composable () -> Unit,
    status: @Composable () -> Unit,
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    titleColor: Color = HeyTheme.colors.onBackground,
) {
    val touch = if (onClick != null) {
        Modifier.clickable(
            enabled = enabled,
            indication = LocalIndication.current,
            interactionSource = null,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(touch)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        badge()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            HeyText(text = title, style = HeyTheme.typography.label, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let {
                HeyText(
                    text = it,
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        status()
    }
}

@Composable
internal fun IconBadge(icon: ImageVector, tint: Color = HeyTheme.colors.primary) {
    BadgeTile(tint) { HeyIcon(icon = icon, contentDescription = null, tint = tint, iconSize = 20.dp) }
}

/** La pastille de l'assistant : le libellé « IA » à la place d'une icône. */
@Composable
internal fun AiBadge() {
    BadgeTile(HeyTheme.colors.primary) { AiMark(size = 15.sp) }
}

@Composable
private fun BadgeTile(tint: Color, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** État d'une connexion en pastille : rien tant qu'aucun test n'est parti. */
@Composable
private fun ConnectionPill(test: ConnectionTest?) {
    when (test) {
        null -> Unit
        ConnectionTest.Running -> HeySpinner(description = stringResource(R.string.admin_testing))
        is ConnectionTest.Passed -> StatusPill(
            text = test.detail.takeIf { it.isNotEmpty() } ?: stringResource(R.string.admin_status_ok),
            tone = StatusTone.Success,
            icon = HeyIcons.Check,
        )
        is ConnectionTest.SourceFailed, is ConnectionTest.Failed -> StatusPill(
            text = stringResource(R.string.admin_status_failed),
            tone = StatusTone.Danger,
            icon = HeyIcons.Alert,
        )
    }
}

/** L'hôte d'une adresse, pour la ligne : « qbit.example.com ». */
private fun hostOf(url: String): String = Uri.parse(url.trim()).host?.takeIf { it.isNotEmpty() } ?: url.trim()

/** « Vider les demandes » : le bouton, puis le résultat ; la confirmation est une feuille. */
@Composable
private fun ClearRequests(clear: ClearState, onAsk: () -> Unit) {
    Column(modifier = Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (clear) {
            is ClearState.Done -> HeyStatusLine(
                text = pluralStringResource(R.plurals.admin_clear_done, clear.requests, clear.requests),
                kind = StatusKind.Success,
            )
            is ClearState.Failed -> FailureText(clear.failure)
            ClearState.Working -> LoadingRow(stringResource(R.string.admin_working))
            ClearState.Idle, ClearState.Confirming -> Unit
        }
        HeyButton(
            text = stringResource(R.string.admin_clear_requests),
            onClick = onAsk,
            kind = HeyButtonKind.DangerLink,
            enabled = clear != ClearState.Working,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ClearRequestsSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AdminDialog(
        title = stringResource(R.string.admin_clear_title),
        body = stringResource(R.string.admin_clear_confirm_body),
        onDismiss = onDismiss,
    ) { sheet ->
        HeyButton(
            text = stringResource(R.string.admin_clear_confirm),
            onClick = onConfirm,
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

/** Champ précédé de son libellé, toujours visible (le texte d'exemple disparaît à la saisie). */
@Composable
private fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HeyText(text = label, style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted)
        HeyTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            label = label,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (secret) KeyboardType.Password else keyboardType,
                autoCorrectEnabled = false,
            ),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        )
    }
}

/** Bas commun des feuilles : résultat du test, puis « Tester » et « Enregistrer ». */
@Composable
private fun SheetActions(test: ConnectionTest?, canTest: Boolean, saving: Boolean, onTest: (() -> Unit)?, onSave: () -> Unit) {
    TestResult(test)
    ButtonRow { cell ->
        if (onTest != null) {
            HeyButton(
                text = stringResource(if (test == ConnectionTest.Running) R.string.admin_testing else R.string.admin_test),
                onClick = onTest,
                kind = HeyButtonKind.Secondary,
                enabled = test != ConnectionTest.Running && canTest,
                modifier = cell,
            )
        }
        HeyButton(
            text = stringResource(if (saving) R.string.admin_servers_saving else R.string.admin_servers_save),
            onClick = onSave,
            enabled = !saving,
            modifier = cell,
        )
    }
}

@Composable
private fun SourceSheet(
    source: SourceForm,
    test: ConnectionTest?,
    saving: Boolean,
    onChange: ((SourceForm) -> SourceForm) -> Unit,
    onTest: () -> Unit,
    onRemove: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AdminDialog(
        title = source.name.ifBlank { stringResource(R.string.admin_source_unnamed) },
        body = stringResource(R.string.admin_sources_body),
        onDismiss = onDismiss,
    ) {
        LabeledField(
            label = stringResource(R.string.admin_source_name),
            value = source.name,
            onValueChange = { value -> onChange { it.copy(name = value) } },
            placeholder = stringResource(R.string.admin_source_name_placeholder),
        )
        LabeledField(
            label = stringResource(R.string.admin_source_url),
            value = source.url,
            onValueChange = { value -> onChange { it.copy(url = value) } },
            placeholder = stringResource(R.string.admin_source_url_placeholder),
            keyboardType = KeyboardType.Uri,
        )
        LabeledField(
            label = stringResource(R.string.admin_source_key),
            value = source.apiKey,
            onValueChange = { value -> onChange { it.copy(apiKey = value) } },
            placeholder = stringResource(R.string.admin_source_key_placeholder),
            secret = true,
        )
        HeySegmented(
            options = listOf(stringResource(R.string.admin_enabled), stringResource(R.string.admin_disabled)),
            selectedIndex = if (source.enabled) 0 else 1,
            onSelect = { index -> onChange { it.copy(enabled = index == 0) } },
            modifier = Modifier.fillMaxWidth(),
        )
        SheetActions(test = test, canTest = source.url.isNotBlank(), saving = saving, onTest = onTest, onSave = onSave)
        HeyButton(
            text = stringResource(R.string.admin_source_remove),
            onClick = onRemove,
            kind = HeyButtonKind.DangerLink,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun QbitSheet(
    form: ServerForm,
    test: ConnectionTest?,
    saving: Boolean,
    onChange: ((ServerForm) -> ServerForm) -> Unit,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AdminDialog(
        title = stringResource(R.string.admin_qbit_title),
        body = stringResource(R.string.admin_qbit_body),
        onDismiss = onDismiss,
    ) {
        LabeledField(
            label = stringResource(R.string.admin_qbit_url),
            value = form.qbitUrl,
            onValueChange = { value -> onChange { it.copy(qbitUrl = value) } },
            placeholder = stringResource(R.string.admin_qbit_url_placeholder),
            keyboardType = KeyboardType.Uri,
        )
        HeySegmented(
            options = listOf(stringResource(R.string.admin_qbit_auth_password), stringResource(R.string.admin_qbit_auth_token)),
            selectedIndex = if (form.qbitUsesToken) 1 else 0,
            onSelect = { index -> onChange { it.copy(qbitUsesToken = index == 1) } },
            modifier = Modifier.fillMaxWidth(),
        )
        if (form.qbitUsesToken) {
            LabeledField(
                label = stringResource(R.string.admin_qbit_token),
                value = form.qbitToken,
                onValueChange = { value -> onChange { it.copy(qbitToken = value) } },
                placeholder = stringResource(R.string.admin_qbit_token_placeholder),
                secret = true,
            )
        } else {
            LabeledField(
                label = stringResource(R.string.admin_qbit_username),
                value = form.qbitUsername,
                onValueChange = { value -> onChange { it.copy(qbitUsername = value) } },
                placeholder = stringResource(R.string.admin_qbit_username_placeholder),
            )
            LabeledField(
                label = stringResource(R.string.admin_qbit_password),
                value = form.qbitPassword,
                onValueChange = { value -> onChange { it.copy(qbitPassword = value) } },
                placeholder = stringResource(R.string.admin_qbit_password_placeholder),
                secret = true,
            )
        }
        SheetActions(test = test, canTest = form.qbitUrl.isNotBlank(), saving = saving, onTest = onTest, onSave = onSave)
    }
}

/** Les sources, une ligne chacune, et ce que le serveur n'arrive pas à y lire. */
@Composable
private fun SourcesSheet(
    form: ServerForm,
    tests: Map<String, ConnectionTest>,
    automation: AutomationStatus?,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    AdminDialog(title = stringResource(R.string.admin_sources_title), onDismiss = onDismiss) {
        if (form.sources.isNotEmpty()) {
            ServiceGroup {
                form.sources.forEachIndexed { index, source ->
                    if (index > 0) RowDivider()
                    ServiceRow(
                        title = source.name.ifBlank { stringResource(R.string.admin_source_unnamed) },
                        subtitle = if (source.enabled) hostOf(source.url) else stringResource(R.string.admin_disabled),
                        badge = { InitialAvatar(name = source.name.ifBlank { "?" }, size = 36.dp) },
                        status = { if (source.enabled) ConnectionPill(tests[source.id]) },
                        onClick = { onOpen(source.id) },
                    )
                }
            }
        }
        automation?.sources.orEmpty().forEach { report ->
            val failure = report.failure ?: return@forEach
            val name = form.sources.firstOrNull { it.id == report.sourceId }?.name?.ifBlank { null } ?: return@forEach
            HeyStatusLine(
                text = stringResource(R.string.admin_assistant_source_blocked, name, stringResource(failure.labelRes())),
                kind = StatusKind.Failure,
            )
        }
        HeyButton(
            text = stringResource(R.string.admin_source_add),
            onClick = onAdd,
            kind = HeyButtonKind.Link,
            icon = HeyIcons.Plus,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Claude : clé d'API, règles de choix et termes exclus (qui valent aussi pour
 * les recherches faites d'ici), envoi automatique, puis le dernier passage de
 * la recherche automatique.
 */
@Composable
private fun AssistantSheet(
    form: ServerForm,
    automation: AutomationStatus?,
    saving: Boolean,
    onChange: ((ServerForm) -> ServerForm) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AdminDialog(
        title = stringResource(R.string.admin_assistant_title),
        body = stringResource(R.string.admin_assistant_body),
        onDismiss = onDismiss,
    ) {
        LabeledField(
            label = stringResource(R.string.admin_assistant_key),
            value = form.anthropicKey,
            onValueChange = { value -> onChange { it.copy(anthropicKey = value) } },
            placeholder = stringResource(R.string.admin_assistant_key_placeholder),
            secret = true,
        )
        LabeledField(
            label = stringResource(R.string.admin_assistant_rules),
            value = form.releaseRules,
            onValueChange = { value -> onChange { it.copy(releaseRules = value.take(ServerForm.MAX_RULES)) } },
            placeholder = stringResource(R.string.admin_assistant_rules_placeholder),
        )
        LabeledField(
            label = stringResource(R.string.admin_excluded_terms),
            value = form.excludedTerms,
            onValueChange = { value -> onChange { it.copy(excludedTerms = value) } },
            placeholder = stringResource(R.string.admin_excluded_terms_placeholder),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HeyText(
                text = stringResource(R.string.admin_assistant_auto_send),
                style = HeyTheme.typography.caption,
                color = HeyTheme.colors.onBackgroundMuted,
            )
            HeySegmented(
                options = listOf(stringResource(R.string.admin_auto_send_on), stringResource(R.string.admin_auto_send_off)),
                selectedIndex = if (form.autoSend) 0 else 1,
                onSelect = { index -> onChange { it.copy(autoSend = index == 0) } },
                modifier = Modifier.fillMaxWidth(),
            )
            if (form.autoSend && form.qbitUrl.isBlank()) {
                HeyText(text = stringResource(R.string.admin_assistant_auto_send_needs_qbit), style = HeyTheme.typography.caption)
            }
        }
        if (form.anthropicKey.isNotBlank() && !form.automationReady) {
            HeyText(text = stringResource(R.string.admin_assistant_needs_source), style = HeyTheme.typography.caption)
        }
        automation?.let { AutomationReport(it) }
        SheetActions(test = null, canTest = false, saving = saving, onTest = null, onSave = onSave)
    }
}

@Composable
private fun AutomationReport(automation: AutomationStatus) {
    val searchedAt = automation.searchedAt ?: return
    HeyText(
        text = stringResource(R.string.admin_assistant_last_run, formatDateTime(searchedAt)),
        style = HeyTheme.typography.caption,
        color = HeyTheme.colors.onBackgroundMuted,
    )
    when (automation.assistant) {
        AssistantStatus.AUTH_FAILED -> FailureText(AdminFailure.AssistantAuthFailed)
        AssistantStatus.UNAVAILABLE -> FailureText(AdminFailure.AssistantUnavailable)
        AssistantStatus.OK, null -> Unit
    }
}

/**
 * Connexion directe à Plex (facultative) : le serveur lit la bibliothèque
 * toutes les 6 h et passe « disponible » ce qui y est déjà. Les webhooks
 * ([notifications]), en dessous, restent la voie rapide.
 */
@Composable
private fun PlexSheet(
    form: ServerForm,
    test: ConnectionTest?,
    automation: AutomationStatus?,
    saving: Boolean,
    onChange: ((ServerForm) -> ServerForm) -> Unit,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    notifications: @Composable () -> Unit,
) {
    AdminDialog(
        title = stringResource(R.string.admin_plex_title),
        body = stringResource(R.string.admin_plex_body),
        onDismiss = onDismiss,
    ) {
        LabeledField(
            label = stringResource(R.string.admin_plex_url),
            value = form.plexUrl,
            onValueChange = { value -> onChange { it.copy(plexUrl = value) } },
            placeholder = stringResource(R.string.admin_plex_url_placeholder),
            keyboardType = KeyboardType.Uri,
        )
        LabeledField(
            label = stringResource(R.string.admin_plex_token),
            value = form.plexToken,
            onValueChange = { value -> onChange { it.copy(plexToken = value) } },
            placeholder = stringResource(R.string.admin_plex_token_placeholder),
            secret = true,
        )
        val syncedAt = automation?.plexSyncedAt
        if (automation != null && syncedAt != null) {
            val items = (automation.plexItems ?: 0u).toInt()
            when (automation.plex) {
                PlexStatus.OK -> HeyText(
                    text = pluralStringResource(R.plurals.admin_plex_synced, items, items, formatDateTime(syncedAt)),
                    style = HeyTheme.typography.caption,
                    color = HeyTheme.colors.onBackgroundMuted,
                )
                PlexStatus.AUTH_FAILED -> FailureText(AdminFailure.PlexAuthFailed)
                PlexStatus.UNREACHABLE, PlexStatus.INVALID_RESPONSE -> FailureText(AdminFailure.PlexUnreachable)
                null -> Unit
            }
        }
        SheetActions(
            test = test,
            canTest = form.plexUrl.isNotBlank() && form.plexToken.isNotBlank(),
            saving = saving,
            onTest = onTest,
            onSave = onSave,
        )
        // Hors du formulaire : l'adresse des webhooks s'enregistre seule.
        notifications()
    }
}

@Composable
private fun TestResult(test: ConnectionTest?) {
    when (test) {
        null, ConnectionTest.Running -> Unit
        is ConnectionTest.Passed -> HeyStatusLine(
            text = if (test.detail.isEmpty()) {
                stringResource(R.string.admin_test_passed)
            } else {
                stringResource(R.string.admin_test_passed_version, test.detail)
            },
            kind = StatusKind.Success,
        )
        is ConnectionTest.SourceFailed -> HeyStatusLine(text = stringResource(test.failure.labelRes()), kind = StatusKind.Failure)
        is ConnectionTest.Failed -> FailureText(test.failure)
    }
}
