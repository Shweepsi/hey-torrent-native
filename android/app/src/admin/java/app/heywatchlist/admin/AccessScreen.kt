package app.heywatchlist.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.components.HeyTextField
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
 * Accès : le lien de l'app sert d'invitation, chaque nouveau compte attend
 * ici d'être accepté ou refusé en un geste. Plus bas, les membres (accès
 * retirable) et les adresses acceptées d'avance.
 */
@Composable
fun AccessScreen(viewModel: AccessViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var linking by rememberSaveable { mutableStateOf<String?>(null) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val pending = state.members.filter { it.access == AccessStatus.PENDING }
    val others = state.members.filter { it.access != AccessStatus.PENDING }
    Column(modifier = Modifier.fillMaxSize()) {
        AdminHeader(title = stringResource(R.string.admin_tab_access))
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
                state.actionFailure?.let { failure -> item { AdminCard { FailureText(failure) } } }
                val failure = state.failure
                when {
                    failure != null -> item { FailurePanel(failure, onRetry = viewModel::refresh) }
                    state.loading && state.members.isEmpty() -> item { LoadingRow(stringResource(R.string.status_loading)) }
                }
                item { SectionTitle(stringResource(R.string.admin_access_pending_title)) }
                if (pending.isEmpty() && !state.loading) {
                    item { EmptyText(stringResource(R.string.admin_access_pending_none)) }
                }
                items(pending, key = { it.id }) { member ->
                    PendingRow(
                        member = member,
                        busy = member.id in state.busy,
                        onApprove = { viewModel.decide(member, granted = true) },
                        onRefuse = { viewModel.decide(member, granted = false) },
                    )
                }
                item { SectionTitle(stringResource(R.string.admin_access_members_title)) }
                // Une ligne par compte, dans un seul bloc ; la ligne ouvre la feuille du compte.
                if (others.isNotEmpty()) {
                    item(key = "members") {
                        ServiceGroup {
                            others.forEachIndexed { index, member ->
                                if (index > 0) RowDivider()
                                MemberRow(member = member, onClick = { opened = member.id })
                            }
                        }
                    }
                }
                item {
                    AllowEmailCard(
                        adding = state.adding,
                        approved = state.approvedByEmail,
                        onAdd = viewModel::addEmail,
                    )
                }
                items(state.emails, key = { "email-${it.email}" }) { email ->
                    EmailRow(email = email, busy = email.email in state.busy, onRemove = { viewModel.removeEmail(email) })
                }
            }
        }
    }
    val target = removing?.let { id -> state.members.firstOrNull { it.id == id } }
    if (target != null) {
        AdminDialog(
            title = stringResource(R.string.admin_access_remove_title, displayName(target)),
            body = stringResource(R.string.admin_access_remove_body),
            onDismiss = { removing = null },
        ) {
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
                onClick = { removing = null },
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
            onChoosePlex = {
                opened = null
                linking = shown.id
                viewModel.loadPlexAccounts()
            },
        )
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
    ) {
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
            onClick = onDismiss,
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

/** Initiale, prénom, adresse, date et état : de quoi reconnaître la personne. */
@Composable
private fun Identity(member: Member, dateRes: Int, date: Long, modifier: Modifier = Modifier) {
    val name = displayName(member)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        InitialAvatar(name = name)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HeyText(text = name, style = HeyTheme.typography.label)
            member.email?.takeIf { member.displayName != null }?.let {
                HeyText(text = it, style = HeyTheme.typography.caption, color = HeyTheme.colors.onBackgroundMuted)
            }
            HeyText(
                text = stringResource(dateRes, formatDate(date)),
                style = HeyTheme.typography.caption,
                color = HeyTheme.colors.onBackgroundMuted,
            )
            AccessPill(member)
        }
    }
}

/** État de l'accès d'un compte : texte et icône, en plus de la teinte. */
@Composable
private fun AccessPill(member: Member) {
    when {
        member.isAdmin -> StatusPill(stringResource(R.string.admin_access_is_admin), StatusTone.Info, icon = HeyIcons.Check)
        member.access == AccessStatus.PENDING ->
            StatusPill(stringResource(R.string.admin_access_state_pending), StatusTone.Progress, icon = HeyIcons.Clock)
        member.access == AccessStatus.REFUSED ->
            StatusPill(stringResource(R.string.admin_access_state_refused), StatusTone.Danger, icon = HeyIcons.Close)
        else -> StatusPill(stringResource(R.string.admin_access_state_active), StatusTone.Success, icon = HeyIcons.Check)
    }
}

@Composable
private fun PendingRow(member: Member, busy: Boolean, onApprove: () -> Unit, onRefuse: () -> Unit) {
    AdminCard {
        Identity(member, R.string.admin_access_requested_on, member.createdAt)
        ButtonRow { modifier ->
            HeyButton(
                text = stringResource(R.string.admin_access_approve),
                onClick = onApprove,
                enabled = !busy,
                modifier = modifier,
            )
            HeyButton(
                text = stringResource(R.string.admin_access_refuse),
                onClick = onRefuse,
                kind = HeyButtonKind.Danger,
                enabled = !busy,
                modifier = modifier,
            )
        }
    }
}

/** Un compte sur une ligne : initiale, prénom, compte Plex ou date du refus, et l'état s'il sort de l'ordinaire. */
@Composable
private fun MemberRow(member: Member, onClick: () -> Unit) {
    val name = displayName(member)
    val refused = member.access == AccessStatus.REFUSED
    ServiceRow(
        title = name,
        subtitle = when {
            refused -> stringResource(R.string.admin_access_refused_on, formatDate(member.statusChangedAt ?: member.createdAt))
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

/** Feuille d'un compte : adresse, date, compte Plex, et retirer ou redonner l'accès. */
@Composable
private fun MemberSheet(
    member: Member,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
    onRestore: () -> Unit,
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
        if (member.access != AccessStatus.PENDING) MemberActivity(member)
        // Compte Plex relié : ses lectures servent aux recommandations de la personne.
        if (member.access == AccessStatus.ACTIVE) {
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

/** Activité du compte, une ligne par sujet : connexions, visite, appareils, watchlist, « Choisi pour toi ». */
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

@Composable
private fun AllowEmailCard(adding: Boolean, approved: Int?, onAdd: (String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    val submit = {
        if (email.isNotBlank() && !adding) {
            onAdd(email)
            email = ""
        }
    }
    AdminCard {
        HeyText(text = stringResource(R.string.admin_access_emails_title), style = HeyTheme.typography.title)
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
            text = stringResource(if (adding) R.string.admin_access_email_adding else R.string.admin_access_email_add),
            onClick = submit,
            enabled = !adding && email.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (approved != null && approved > 0) {
            HeyText(
                text = pluralStringResource(R.plurals.admin_access_email_approved, approved, approved),
                color = HeyTheme.colors.onBackgroundMuted,
            )
        }
    }
}

@Composable
private fun EmailRow(email: AllowedEmail, busy: Boolean, onRemove: () -> Unit) {
    AdminCard {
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
}
