package mx.edu.orizaba.nahuatlcorpus.collector.feature.login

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

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun LoginRoute(viewModel: LoginViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(viewModel, keyboard) { viewModel.effects.collect { keyboard?.hide() } }
    LoginScreen(state, viewModel::onIntent)
}

@Composable
internal fun LoginScreen(state: LoginState, onIntent: (LoginIntent) -> Unit) {
    val submit = { onIntent(LoginIntent.Submit) }
    val style = OutlinedTextFieldDefaults.colors(
        unfocusedContainerColor = TepetlColors.surfaceContainerLowest,
        focusedContainerColor = TepetlColors.surfaceContainerLowest,
        unfocusedBorderColor = TepetlColors.outlineVariant,
    )
    Page("", null, white = true) {
        Spacer(Modifier.height(20.dp))
        Title(stringResource(Res.string.login), stringResource(Res.string.tagline))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val label = stringResource(Res.string.email)
            Text(label, style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                state.email, { onIntent(LoginIntent.Email(it)) },
                modifier = Modifier.fillMaxWidth().contentType(ContentType.EmailAddress).semantics { contentDescription = label },
                enabled = !state.busy, singleLine = true, shape = MaterialTheme.shapes.medium, colors = style,
                placeholder = { Text(stringResource(Res.string.email_hint)) },
                leadingIcon = { SymbolIcon(Symbol.MAIL) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val label = stringResource(Res.string.password)
            Text(label, style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                state.password, { onIntent(LoginIntent.Password(it)) },
                modifier = Modifier.fillMaxWidth().contentType(ContentType.Password).semantics { contentDescription = label },
                enabled = !state.busy, singleLine = true, shape = MaterialTheme.shapes.medium, colors = style,
                visualTransformation = if (state.showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                leadingIcon = { SymbolIcon(Symbol.LOCK) },
                trailingIcon = {
                    IconButton(onClick = { onIntent(LoginIntent.TogglePassword) }) {
                        SymbolIcon(Symbol.EYE, stringResource(if (state.showPassword) Res.string.hide_password else Res.string.show_password))
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
        }
        state.problem?.let { Problem(loginError(it)) }
        if (state.busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        Action(stringResource(Res.string.login), submit, enabled = !state.busy, login = true)
        TextButton(onClick = { onIntent(LoginIntent.Help) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(Res.string.forgot))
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
    LoginProblem.MissingFields -> stringResource(Res.string.missing)
    LoginProblem.InvalidCredentials -> stringResource(Res.string.invalid)
    LoginProblem.Disabled -> stringResource(Res.string.disabled)
    LoginProblem.ContributorOnly -> stringResource(Res.string.role)
    LoginProblem.Offline -> stringResource(Res.string.offline_error)
    LoginProblem.Unexpected -> stringResource(Res.string.unexpected)
    is LoginProblem.RateLimited -> if (problem.minutes == null) stringResource(Res.string.rate)
        else stringResource(Res.string.rate_minutes, problem.minutes)
}
