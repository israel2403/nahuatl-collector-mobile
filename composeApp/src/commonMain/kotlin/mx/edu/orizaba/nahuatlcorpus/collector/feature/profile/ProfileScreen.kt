package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource

@Composable
internal fun ProfileScreen(state: ProfileState, scroll: LazyListState, onIntent: (ProfileIntent) -> Unit) {
    BoxWithConstraints {
        TabPage(scroll) {
            item {
                Column(Modifier.heightIn(min = (maxHeight - 32.dp).coerceAtLeast(0.dp)), verticalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        TabHeading(stringResource(Res.string.tab_profile))
                        Panel(elevation = 1.dp) {
                            Text(state.name, style = MaterialTheme.typography.titleLarge)
                            Text(state.email)
                            Pill(stringResource(if (state.specialist) Res.string.specialist_role else Res.string.contributor_role), symbol = Res.drawable.nav_profile)
                        }
                        if (!state.specialist) Panel {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                val label = stringResource(Res.string.auto_send)
                                Text(label, Modifier.weight(1f))
                                Switch(checked = state.autoSend, onCheckedChange = { onIntent(ProfileIntent.SetAutoSend(it)) },
                                    enabled = !state.changingAutoSend,
                                    modifier = Modifier.semantics { contentDescription = label })
                            }
                            if (state.settingFailed) Problem(stringResource(Res.string.auto_send_error))
                        }
                        if (state.reminders != null) Panel {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                val label = stringResource(Res.string.reminders)
                                Text(label, Modifier.weight(1f))
                                Switch(checked = state.reminders == true,
                                    onCheckedChange = { onIntent(ProfileIntent.SetReminders(it)) },
                                    enabled = !state.changingReminders,
                                    modifier = Modifier.semantics { contentDescription = label })
                            }
                            Text(stringResource(Res.string.reminders_hint), style = MaterialTheme.typography.bodySmall,
                                color = TepetlColors.onSurfaceVariant)
                            if (state.remindersFailed) Problem(stringResource(Res.string.reminders_error))
                        }
                        Text(stringResource(Res.string.phone_settings), style = MaterialTheme.typography.titleMedium)
                        ExportSetting(LocalExport.current)
                        OutlinedButton(
                            onClick = { onIntent(ProfileIntent.OpenRelease) },
                            modifier = Modifier.fillMaxWidth(), enabled = !state.signingOut,
                        ) { Text(stringResource(Res.string.release_phone)) }
                        OutlinedButton(
                            onClick = { onIntent(ProfileIntent.OpenAccounts) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.signingOut,
                        ) { Text(stringResource(Res.string.switch_account)) }
                        if (state.logoutFailed) Problem(stringResource(Res.string.logout_failed))
                        Action(stringResource(Res.string.sign_out), { onIntent(ProfileIntent.SignOut) },
                            enabled = !state.signingOut, color = TepetlColors.errorContainer, ink = TepetlColors.onErrorContainer)
                    }
                    Text(stringResource(Res.string.app_version, state.version ?: stringResource(Res.string.version_unknown)),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 16.dp),
                        color = TepetlColors.onSurfaceVariant)
                }
            }
        }
    }
    if (state.showRelease) {
        val close = { onIntent(ProfileIntent.CloseRelease) }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(Res.string.release_phone)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        state.loadingCode -> CircularProgressIndicator()
                        state.releaseCode == null -> Text(stringResource(Res.string.release_missing))
                        else -> {
                            Text(stringResource(Res.string.release_hint))
                            Text(state.releaseCode.chunked(4).joinToString("-"), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                    if (state.unsent > 0) Text(pluralStringResource(Res.plurals.phone_unsent, state.unsent, state.unsent))
                }
            },
            confirmButton = { TextButton(onClick = close) { Text(stringResource(Res.string.close)) } },
        )
    }
    if (state.showAccounts) AccountSheet(state, onIntent)
    if (state.confirmSignOut) {
        AlertDialog(
            onDismissRequest = { onIntent(ProfileIntent.Cancel) },
            title = { Text(stringResource(Res.string.sign_out)) },
            text = {
                Text(if (state.specialist) {
                    stringResource(Res.string.specialist_logout_hint)
                } else if (state.pendingSubmissions > 0) {
                    stringResource(Res.string.pending_logout, state.pendingSubmissions)
                } else stringResource(Res.string.sign_out_hint))
            },
            dismissButton = {
                TextButton(onClick = { onIntent(ProfileIntent.Cancel) }, enabled = !state.signingOut) {
                    Text(stringResource(Res.string.cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = { onIntent(ProfileIntent.Confirm) }, enabled = !state.signingOut) {
                    Text(stringResource(Res.string.sign_out))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSheet(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = { onIntent(ProfileIntent.CloseAccounts) },
        containerColor = TepetlColors.surface,
        contentColor = TepetlColors.onSurface,
    ) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            item {
                Text(stringResource(Res.string.switch_account), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp))
            }
            items(state.accounts, key = { it.accountId }) { account ->
                val selected = account.accountId == state.currentAccountId
                Row(
                    Modifier.fillMaxWidth().selectable(selected, enabled = !state.switching, role = Role.RadioButton,
                        onClick = { onIntent(ProfileIntent.SwitchAccount(account.accountId)) }).padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    RadioButton(selected, onClick = null, enabled = !state.switching)
                    Column {
                        Text(account.fullname, style = MaterialTheme.typography.titleMedium)
                        Text(account.email, style = MaterialTheme.typography.bodyMedium, color = TepetlColors.onSurfaceVariant)
                    }
                }
            }
            if (state.switchFailed) item { Problem(stringResource(Res.string.switch_account_failed)) }
            item {
                TextButton(
                    onClick = { onIntent(ProfileIntent.AddAccount) },
                    enabled = !state.switching,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text(stringResource(Res.string.add_account)) }
            }
        }
    }
}
