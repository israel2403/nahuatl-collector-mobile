package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.compose.foundation.layout.*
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
                            Pill(stringResource(Res.string.contributor_role), symbol = Res.drawable.nav_profile)
                        }
                        Panel {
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
    if (state.confirmSignOut) {
        AlertDialog(
            onDismissRequest = { onIntent(ProfileIntent.Cancel) },
            title = { Text(stringResource(Res.string.sign_out)) },
            text = { Text(stringResource(if (state.hasPendingSubmissions) Res.string.pending_logout else Res.string.sign_out_hint)) },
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
