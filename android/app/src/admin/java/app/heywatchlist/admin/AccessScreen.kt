package app.heywatchlist.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyButtonKind
import app.heywatchlist.ui.components.HeyIcons
import app.heywatchlist.ui.components.HeyPullToRefresh
import app.heywatchlist.ui.components.HeyRow
import app.heywatchlist.ui.components.HeyRowDivider
import app.heywatchlist.ui.components.HeyRowGroup
import app.heywatchlist.ui.components.HeySearchField
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.HeyTextField
import app.heywatchlist.ui.components.IconBadge
import app.heywatchlist.ui.components.RowChevron
import app.heywatchlist.ui.components.StatusPill
import app.heywatchlist.ui.components.StatusTone
import app.heywatchlist.ui.theme.HeyTheme
import uniffi.heywatchlist_core.AccessStatus
import uniffi.heywatchlist_core.AllowedEmail
import uniffi.heywatchlist_core.IdentityProvider
import uniffi.heywatchlist_core.Member
import uniffi.heywatchlist_core.PlexAccount
import uniffi.heywatchlist_core.PushPlatform

/**
 * Comptes : tout le monde peut créer un compte. En haut, les comptes associés
 * (mode Plex : leur watchlist fait des demandes) ; puis les comptes libres, à
 * associer en un geste ; enfin les adresses associées d'avance, dans leur
 * feuille. Celle d'un compte relie son compte Plex, l'associe ou le dissocie,
 * et le bloque.
 */
@Composable
fun AccessScreen(viewModel: AccessViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var linking by rememberSaveable { mutableStateOf<String?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var showEmails by rememberSaveable { mutableStateOf(false) }
    var dissociating by rememberSaveable { mutableStateOf<String?>(null) }
    val (circle, free) = state.members.partition { it.plexMode }
    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_accounts_title), onBack = onBack)
        HeyPullToRefresh(
            refreshing = state.loading && state.members.isNotEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "search") {
                    HeySearchField(
                        value = state.query,
                        onValueChange = viewModel::search,
                        placeholder = stringResource(R.string.admin_access_search),
                        label = stringResource(R.string.admin_access_search),
                        clearLabel = stringResource(R.string.admin_access_search_clear),
                    )
                }
                state.actionFailure?.let { failure -> item { AdminCard { FailureText(failure) } } }
                val failure = state.failure
                when {
                    failure != null -> item { FailurePanel(failure, onRetry = viewModel::refresh) }
                    state.loading && state.members.isEmpty() -> item { LoadingRow(stringResource(R.string.status_loading)) }
                }
                // Une ligne par compte, dans un seul bloc par section ; la ligne ouvre la feuille du compte.
                val searching = state.query.isNotBlank()
                if (searching && state.members.isEmpty() && !state.loading && failure == null) {
                    item { EmptyText(stringResource(R.string.admin_access_search_none)) }
                }
                item { SectionTitle(stringResource(R.string.admin_access_members_title)) }
                if (circle.isNotEmpty()) {
                    item(key = "circle") { MemberGroup(circle, onOpen = { opened = it.id }) }
                }
                item { SectionTitle(stringResource(R.string.admin_access_free_title)) }
                if (free.isEmpty() && !state.loading && !searching) {
                    item { EmptyText(stringResource(R.string.admin_access_free_none)) }
                }
                if (free.isNotEmpty()) {
                    item(key = "free") { MemberGroup(free, onOpen = { opened = it.id }) }
                }
                item(key = "emails") {
                    HeyRowGroup {
                        HeyRow(
                            title = stringResource(R.string.admin_access_emails_title),
                            subtitle = state.emails.size.let { count ->
                                if (count == 0) {
                                    stringResource(R.string.admin_access_emails_none)
                                } else {
                                    pluralStringResource(R.plurals.admin_access_emails_count, count, count)
                                }
                            },
                            badge = { IconBadge(HeyIcons.Plus) },
                            status = { RowChevron() },
                            onClick = { showEmails = true },
                        )
                    }
                }
            }
        }
    }
    if (showEmails) EmailsSheet(state, viewModel, onDismiss = { showEmails = false })
    val target = removing?.let { id -> state.members.firstOrNull { it.id == id } }
    if (target != null) {
        AdminDialog(
            title = stringResource(R.string.admin_access_remove_title, displayName(target)),
            body = stringResource(R.string.admin_access_remove_body),
            onDismiss = { removing = null },
        ) { sheet ->
            HeyButton(
                text = stringResource(R.string.admin_access_remove_confirm),
                kind = HeyButtonKind.Danger,
                onClick = {
                    viewModel.decide(target, granted = false)
                    removing = null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            HeyButton(
                text = stringResource(R.string.admin_cancel),
                kind = HeyButtonKind.Link,
                onClick = { sheet.close() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    val shown = opened?.let { id -> state.members.firstOrNull { it.id == id } }
    if (shown != null) {
        MemberSheet(
            member = shown,
            busy = shown.id in state.busy,
            onDismiss = { opened = null },
            onRemove = {
                opened = null
                removing = shown.id
            },
            onRestore = {
                opened = null
                viewModel.decide(shown, granted = true)
            },
            onAssociate = {
                opened = null
                viewModel.setPlexMode(shown, on = true)
            },
            onDissociate = {
                opened = null
                dissociating = shown.id
            },
            onChoosePlex = {
                opened = null
                linking = shown.id
                viewModel.loadPlexAccounts()
            },
        )
    }
    val leaving = dissociating?.let { id -> state.members.firstOrNull { it.id == id } }
    if (leaving != null) {
        AdminDialog(
            title = stringResource(R.string.admin_access_dissociate_title, displayName(leaving)),
            body = stringResource(R.string.admin_access_dissociate_body),
            onDismiss = { dissociating = null },
        ) { sheet ->
            HeyButton(
                text = stringResource(R.string.admin_access_dissociate),
                kind = HeyButtonKind.Danger,
                onClick = {
                    viewModel.setPlexMode(leaving, on = false)
                    dissociating = null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            HeyButton(
                text = stringResource(R.string.admin_cancel),
                kind = HeyButtonKind.Link,
                onClick = { sheet.close() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    val linked = linking?.let { id -> state.members.firstOrNull { it.id == id } }
    if (linked != null) {
        PlexAccountDialog(
            member = linked,
            accounts = state.plexAccounts,
            failure = state.plexFailure,
            onPick = { account ->
                viewModel.setPlexAccount(linked, account)
                linking = null
            },
            onDismiss = { linking = null },
        )
    }
}

/** Choix du compte Plex d'un invité, dans la liste des comptes du serveur. */
@Composable
private fun PlexAccountDialog(
    member: Member,
    accounts: List<PlexAccount>?,
    failure: AdminFailure?,
    onPick: (PlexAccount?) -> Unit,
    onDismiss: () -> Unit,
) {
    AdminDialog(
        title = stringResource(R.string.admin_access_plex_title, displayName(member)),
        body = stringResource(R.string.admin_access_plex_body),
        onDismiss = onDismiss,
    ) { sheet ->
        when {
            failure != null -> FailureText(failure)
            accounts == null -> LoadingRow(stringResource(R.string.status_loading))
            accounts.isEmpty() -> EmptyText(stringResource(R.string.admin_access_plex_empty))
            else -> accounts.forEach { account ->
                val current = account.id == member.plexAccount?.id
                HeyButton(
                    text = account.name,
                    icon = if (current) HeyIcons.Check else null,
                    kind = if (current) HeyButtonKind.Primary else HeyButtonKind.Secondary,
                    onClick = { onPick(account) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (member.plexAccount != null) {
            HeyButton(
                text = stringResource(R.string.admin_access_plex_unlink),
                kind = HeyButtonKind.Danger,
                onClick = { onPick(null) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HeyButton(
            text = stringResource(R.string.admin_cancel),
            kind = HeyButtonKind.Link,
            onClick = { sheet.close() },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    HeyText(
        text = text,
        style = HeyTheme.typography.title,
        modifier = Modifier.padding(top = 8.dp, start = 4.dp).semantics { heading() },
    )
}

@Composable
private fun displayName(member: Member): String =
    member.displayName ?: member.email ?: stringResource(R.string.admin_access_unnamed)

/** Les comptes d'une section, une ligne chacun, dans un seul bloc. */
@Composable
private fun MemberGroup(members: List<Member>, onOpen: (Member) -> Unit) {
    HeyRowGroup {
        members.forEachIndexed { index, member ->
            if (index > 0) HeyRowDivider()
            MemberRow(member = member, onClick = { onOpen(member) })
        }
    }
}

/** Un compte sur une ligne : initiale, prénom, compte Plex (ou taille de la watchlist) ou date du blocage, et l'état s'il sort de l'ordinaire. */
@Composable
private fun MemberRow(member: Member, onClick: () -> Unit) {
    val name = displayName(member)
    val refused = member.access == AccessStatus.REFUSED
    HeyRow(
        title = name,
        subtitle = when {
            refused -> stringResource(R.string.admin_access_refused_on, formatDate(member.statusChangedAt ?: member.createdAt))
            !member.plexMode -> stringResource(R.string.admin_access_free_since, formatDate(member.createdAt))
            else -> member.plexAccount?.let { stringResource(R.string.admin_access_plex_linked, it.name) }
                ?: stringResource(R.string.admin_access_plex_none)
        },
        badge = { InitialAvatar(name = name) },
        status = {
            when {
                member.isAdmin -> StatusPill(stringResource(R.string.admin_access_is_admin), StatusTone.Info, icon = HeyIcons.Check)
                refused -> StatusPill(stringResource(R.string.admin_access_state_refused), StatusTone.Danger, icon = HeyIcons.Close)
            }
        },
        onClick = onClick,
    )
}

/** Feuille d'un compte : adresse, date, activité, mode Plex (associer, compte Plex, dissocier), et bloquer ou débloquer. */
@Composable
private fun MemberSheet(
    member: Member,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
    onRestore: () -> Unit,
    onAssociate: () -> Unit,
    onDissociate: () -> Unit,
    onChoosePlex: () -> Unit,
) {
    val refused = member.access == AccessStatus.REFUSED
    AdminDialog(title = displayName(member), onDismiss = onDismiss) {
        member.email?.let { HeyText(text = it, color = HeyTheme.colors.onBackgroundMuted) }
        HeyText(
            text = stringResource(
                if (refused) R.string.admin_access_refused_on else R.string.admin_access_member_since,
                formatDate(member.statusChangedAt ?: member.createdAt),
            ),
            style = HeyTheme.typography.caption,
            color = HeyTheme.colors.onBackgroundMuted,
        )
        MemberActivity(member)
        val active = member.access == AccessStatus.ACTIVE
        when {
            // Compte Plex relié : ses lectures servent aux recommandations de la personne.
            active && member.plexMode -> {
                HeyText(
                    text = member.plexAccount?.let { stringResource(R.string.admin_access_plex_linked, it.name) }
                        ?: stringResource(R.string.admin_access_plex_none),
                )
                HeyButton(
                    text = stringResource(R.string.admin_access_plex_choose),
                    onClick = onChoosePlex,
                    kind = HeyButtonKind.Secondary,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!member.isAdmin) {
                    HeyButton(
                        text = stringResource(R.string.admin_access_dissociate),
                        onClick = onDissociate,
                        kind = HeyButtonKind.Secondary,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            active -> {
                HeyText(text = stringResource(R.string.admin_access_associate_body), color = HeyTheme.colors.onBackgroundMuted)
                HeyButton(
                    text = stringResource(R.string.admin_access_associate),
                    onClick = onAssociate,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        when {
            member.isAdmin -> Unit
            refused -> HeyButton(
                text = stringResource(R.string.admin_access_restore),
                onClick = onRestore,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            else -> HeyButton(
                text = stringResource(R.string.admin_access_remove),
                onClick = onRemove,
                kind = HeyButtonKind.Danger,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Activité du compte, une ligne par sujet : connexions, visite, appareils, watchlist, « Suggestions de l’IA ». */
@Composable
private fun MemberActivity(member: Member) {
    val lines = buildList {
        if (member.providers.isNotEmpty()) {
            val names = member.providers.map { provider ->
                stringResource(
                    when (provider) {
                        IdentityProvider.APPLE -> R.string.admin_access_provider_apple
                        IdentityProvider.GOOGLE -> R.string.admin_access_provider_google
                    },
                )
            }
            add(stringResource(R.string.admin_access_info_providers, names.joinToString(", ")))
        }
        add(
            member.lastSeenAt?.let { stringResource(R.string.admin_access_info_last_seen, formatDate(it)) }
                ?: stringResource(R.string.admin_access_info_last_seen_never),
        )
        val platforms = member.platforms.map { platform ->
            stringResource(
                when (platform) {
                    PushPlatform.IOS -> R.string.admin_access_platform_ios
                    PushPlatform.ANDROID -> R.string.admin_access_platform_android
                },
            )
        }
        add(
            if (platforms.isEmpty()) {
                stringResource(R.string.admin_access_info_devices_none)
            } else {
                stringResource(R.string.admin_access_info_devices, platforms.joinToString(", "))
            },
        )
        val count = member.watchlistCount.toInt()
        add(
            if (count == 0) {
                stringResource(R.string.admin_access_info_watchlist_empty)
            } else {
                pluralStringResource(
                    R.plurals.admin_access_info_watchlist,
                    count,
                    count,
                    member.availableCount.toInt(),
                    member.waitingCount.toInt(),
                )
            },
        )
        add(
            when {
                !member.aiConsent -> stringResource(R.string.admin_access_info_picks_none)
                else -> member.picksAt?.let { stringResource(R.string.admin_access_info_picks, formatDate(it)) }
                    ?: stringResource(R.string.admin_access_info_picks_waiting)
            },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEach { line -> HeyText(text = line, style = HeyTheme.typography.caption) }
    }
}

/** Adresses associées d'avance : en ajouter une, oublier les autres. */
@Composable
private fun EmailsSheet(state: AccessUiState, viewModel: AccessViewModel, onDismiss: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (email.isNotBlank() && !state.adding) {
            viewModel.addEmail(email)
            email = ""
        }
    }
    AdminDialog(title = stringResource(R.string.admin_access_emails_title), onDismiss = onDismiss) {
        HeyTextField(
            value = email,
            onValueChange = { email = it.take(254) },
            placeholder = stringResource(R.string.admin_access_email_placeholder),
            label = stringResource(R.string.admin_access_email_label),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        HeyButton(
            text = stringResource(if (state.adding) R.string.admin_access_email_adding else R.string.admin_access_email_add),
            onClick = submit,
            enabled = !state.adding && email.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        state.approvedByEmail?.takeIf { it > 0 }?.let { approved ->
            HeyText(
                text = pluralStringResource(R.plurals.admin_access_email_approved, approved, approved),
                color = HeyTheme.colors.onBackgroundMuted,
            )
        }
        state.actionFailure?.let { FailureText(it) }
        state.emails.forEach { allowed ->
            EmailRow(email = allowed, busy = allowed.email in state.busy, onRemove = { viewModel.removeEmail(allowed) })
        }
    }
}

@Composable
private fun EmailRow(email: AllowedEmail, busy: Boolean, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HeyText(text = email.email)
            HeyText(
                text = stringResource(R.string.admin_access_email_since, formatDate(email.createdAt)),
                style = HeyTheme.typography.caption,
                color = HeyTheme.colors.onBackgroundMuted,
            )
        }
        HeyButton(
            text = stringResource(R.string.admin_access_email_remove),
            onClick = onRemove,
            kind = HeyButtonKind.Secondary,
            enabled = !busy,
        )
    }
}
