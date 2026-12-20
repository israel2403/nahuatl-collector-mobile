package mx.edu.orizaba.nahuatlcorpus.collector.feature.login

import androidx.compose.foundation.background
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.autofill.contentType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import mx.edu.orizaba.nahuatlcorpus.collector.core.components.*
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun LoginRoute(viewModel: LoginViewModel, back: @Composable (() -> Unit) -> Unit, onBack: () -> Unit, onSignedIn: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.otherDevice != null) back { viewModel.onIntent(LoginIntent.CancelTransfer) }
    val keyboard = LocalSoftwareKeyboardController.current
    val signedIn by rememberUpdatedState(onSignedIn)
    LaunchedEffect(viewModel, keyboard) {
        viewModel.effects.collect {
            when (it) {
                LoginEffect.HideKeyboard -> keyboard?.hide()
                LoginEffect.SignedIn -> signedIn()
            }
        }
    }
    LoginScreen(state, onBack, viewModel::onIntent)
}

@Composable
internal fun LoginScreen(state: LoginState, onBack: () -> Unit = {}, onIntent: (LoginIntent) -> Unit) {
    val submit = { onIntent(LoginIntent.Submit) }
    state.otherDevice?.let { device ->
        Page(title = null, back = { onIntent(LoginIntent.CancelTransfer) }, white = true, spacing = 16.dp) {
            Title(device.name?.let { stringResource(Res.string.other_phone_named, it) }
                ?: stringResource(Res.string.other_phone))
            device.lastSeenAt?.let {
                val local = it.toLocalDateTime(TimeZone.currentSystemDefault())
                fun Int.two() = toString().padStart(2, '0')
                val date = stringResource(Res.string.specialist_date_time, local.day.two(),
                    (local.month.ordinal + 1).two(), local.year, local.hour.two(), local.minute.two())
                Text(stringResource(Res.string.other_last_seen, date))
            }
            if (device.pendingUploads > 0) Text(pluralStringResource(Res.plurals.other_unsent,
                device.pendingUploads, device.pendingUploads))
            Text(stringResource(Res.string.have_phone), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.have_phone_hint))
            OutlinedTextField(
                value = state.releaseCode, onValueChange = { onIntent(LoginIntent.Code(it)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.busy,
                label = { Text(stringResource(Res.string.release_code)) },
                isError = state.problem == LoginProblem.InvalidCode,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            state.problem?.let { Problem(loginError(it)) }
            Action(stringResource(Res.string.login), submit, enabled = !state.busy, login = true)
            Text(stringResource(Res.string.lost_phone), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.lost_phone_hint))
            Text(stringResource(Res.string.other_sign_out))
        }
        return
    }
    Page(title = null, back = onBack, white = true, spacing = 0.dp) {
        Title(stringResource(Res.string.login), stringResource(Res.string.tagline), centered = true)
        Spacer(Modifier.height(32.dp))
        GrantNotice(state.grant)
        if (state.unsentWithoutSession > 0 && state.grant.deadlines.isEmpty()) {
            Text(
                pluralStringResource(Res.plurals.login_unsent, state.unsentWithoutSession, state.unsentWithoutSession),
                Modifier.fillMaxWidth().background(TepetlColors.surfaceContainerHighest, MaterialTheme.shapes.small)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                color = TepetlColors.onSurface, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(20.dp))
        }
        if (state.accounts.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.accounts.forEach { account ->
                    OutlinedButton(
                        onClick = { onIntent(LoginIntent.ContinueAs(account.accountId)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy,
                    ) {
                        Text(stringResource(Res.string.continue_as, account.fullname))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            val email = stringResource(Res.string.email)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(email, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                FormInput(
                    value = state.email, onChange = { onIntent(LoginIntent.Email(it)) },
                    hint = stringResource(Res.string.email_hint),
                    modifier = Modifier.contentType(ContentType.EmailAddress).semantics { contentDescription = email },
                    icon = Res.drawable.ms_person, fill = TepetlColors.surfaceContainerLowest, login = true,
                    enabled = !state.busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                )
            }
            val password = stringResource(Res.string.password)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(password, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                FormInput(
                    value = state.password, onChange = { onIntent(LoginIntent.Password(it)) },
                    hint = stringResource(Res.string.password_hint),
                    modifier = Modifier.contentType(ContentType.Password).semantics { contentDescription = password },
                    icon = Res.drawable.login_lock, fill = TepetlColors.surfaceContainerLowest, login = true,
                    enabled = !state.busy,
                    transformation = if (state.showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailing = {
                        IconButton(onClick = { onIntent(LoginIntent.TogglePassword) }) {
                            SymbolIcon(Res.drawable.login_visibility,
                                stringResource(if (state.showPassword) Res.string.hide_password else Res.string.show_password),
                                size = 20, tint = TepetlColors.outline)
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        state.problem?.let { Problem(loginError(it)); Spacer(Modifier.height(8.dp)) }
        if (state.busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        Action(stringResource(Res.string.login), submit, enabled = !state.busy, login = true)
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { onIntent(LoginIntent.Help) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(Res.string.forgot), color = TepetlColors.onSurface,
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                textDecoration = TextDecoration.Underline)
        }
    }
    if (state.showHelp) {
        val close = { onIntent(LoginIntent.CloseHelp) }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(Res.string.forgot)) },
            text = { Text(stringResource(Res.string.help)) },
            confirmButton = { TextButton(onClick = close) { Text(stringResource(Res.string.close)) } },
        )
    }
}

@Composable
private fun loginError(problem: LoginProblem): String = when (problem) {
    is LoginProblem.DeviceInUse -> stringResource(Res.string.other_phone)
    LoginProblem.InvalidCode -> stringResource(Res.string.invalid_release_code)
    LoginProblem.MissingFields -> stringResource(Res.string.missing)
    LoginProblem.InvalidCredentials -> stringResource(Res.string.invalid)
    LoginProblem.Disabled -> stringResource(Res.string.disabled)
    LoginProblem.ContributorOnly -> stringResource(Res.string.role)
    LoginProblem.Offline -> stringResource(Res.string.offline_error)
    LoginProblem.Unexpected -> stringResource(Res.string.unexpected)
    is LoginProblem.RateLimited -> if (problem.minutes == null) stringResource(Res.string.rate)
        else stringResource(Res.string.rate_minutes, problem.minutes)
}
