package ru.oneklass.products.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.R
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.palette

@Composable
internal fun SignInScreen(state: SignInUiState, onIntent: (SignInIntent) -> Unit, modifier: Modifier = Modifier) {
    // Видимость пароля храним только в оперативной памяти композиции без записи в saved state.
    var isPasswordVisible by remember { mutableStateOf(false) }
    var previousEmailError by remember { mutableStateOf(state.emailError) }
    var previousPasswordError by remember { mutableStateOf(state.passwordError) }
    val emailFocusRequester = remember { FocusRequester() }
    val passwordFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val canSubmit = canSubmitSignIn(state)

    LaunchedEffect(state.emailError, state.passwordError, state.isLoading) {
        if (!state.isLoading) {
            val emailErrorAppeared = state.emailError != null && state.emailError != previousEmailError
            val passwordErrorAppeared = state.passwordError != null && state.passwordError != previousPasswordError
            if (emailErrorAppeared) {
                emailFocusRequester.requestFocus()
            } else if (passwordErrorAppeared) {
                passwordFocusRequester.requestFocus()
            }
        }
        previousEmailError = state.emailError
        previousPasswordError = state.passwordError
    }

    val submitIfAllowed = {
        if (canSubmitSignIn(state)) {
            focusManager.clearFocus()
            onIntent(SignInIntent.Submit)
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = palette.bg,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            BrandHeader(
                onBackClick = if (state.showBack) {
                    { onIntent(SignInIntent.Back) }
                } else {
                    null
                }
            )
        }
    ) { innerPadding ->
        val padding = dimensionResource(DesignR.dimen.ds_screen_padding)
        val gap = dimensionResource(DesignR.dimen.ds_section_gap)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                // Объединяем insets, чтобы не удваивать нижний отступ при открытии клавиатуры.
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .verticalScroll(rememberScrollState())
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = dimensionResource(R.dimen.account_form_max_width))
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                GroupTitle(text = stringResource(R.string.account_sign_in_title))
                Hint(text = stringResource(R.string.account_sign_in_subtitle))
                val generalError = nonBlankOrNull(state.generalError)
                if (generalError != null) {
                    AccountErrorBanner(message = generalError)
                }
                Panel {
                    SignInEmailField(
                        email = state.email,
                        errorMessage = nonBlankOrNull(state.emailError),
                        enabled = !state.isLoading,
                        focusRequester = emailFocusRequester,
                        onEmailChanged = { onIntent(SignInIntent.EmailChanged(it)) },
                        onNext = { passwordFocusRequester.requestFocus() }
                    )
                    SignInPasswordField(
                        password = state.password,
                        isPasswordVisible = isPasswordVisible,
                        errorMessage = nonBlankOrNull(state.passwordError),
                        enabled = !state.isLoading,
                        focusRequester = passwordFocusRequester,
                        onPasswordChanged = { onIntent(SignInIntent.PasswordChanged(it)) },
                        onToggleVisibility = { isPasswordVisible = !isPasswordVisible },
                        onDone = submitIfAllowed
                    )
                    Action(
                        title = stringResource(
                            if (state.isLoading) {
                                R.string.account_sign_in_loading
                            } else {
                                R.string.account_sign_in_submit
                            }
                        ),
                        onClick = submitIfAllowed,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = canSubmit
                    )
                    if (state.isLoading) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(
                                dimensionResource(DesignR.dimen.ds_item_gap),
                                Alignment.CenterHorizontally
                            )
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(dimensionResource(DesignR.dimen.ds_progress_small)),
                                strokeWidth = dimensionResource(DesignR.dimen.ds_progress_stroke),
                                color = palette.primary
                            )
                            Text(
                                text = stringResource(R.string.account_sign_in_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInEmailField(
    email: String,
    errorMessage: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onEmailChanged: (String) -> Unit,
    onNext: () -> Unit
) {
    OutlinedTextField(
        value = email,
        onValueChange = onEmailChanged,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics {
                if (errorMessage != null) error(errorMessage)
            },
        enabled = enabled,
        label = { Text(stringResource(R.string.account_sign_in_email_label)) },
        isError = errorMessage != null,
        supportingText = errorMessage?.let { message ->
            { Text(text = message, color = palette.danger) }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next
        ),
        keyboardActions = KeyboardActions(
            onNext = { onNext() }
        ),
        colors = accountFieldColors()
    )
}

@Composable
private fun SignInPasswordField(
    password: String,
    isPasswordVisible: Boolean,
    errorMessage: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onPasswordChanged: (String) -> Unit,
    onToggleVisibility: () -> Unit,
    onDone: () -> Unit
) {
    val touchSize = dimensionResource(DesignR.dimen.ds_touch)
    val visibilityDescription = stringResource(
        if (isPasswordVisible) {
            R.string.account_sign_in_hide_password
        } else {
            R.string.account_sign_in_show_password
        }
    )
    OutlinedTextField(
        value = password,
        onValueChange = onPasswordChanged,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics {
                if (errorMessage != null) error(errorMessage)
            },
        enabled = enabled,
        label = { Text(stringResource(R.string.account_sign_in_password_label)) },
        isError = errorMessage != null,
        supportingText = errorMessage?.let { message ->
            { Text(text = message, color = palette.danger) }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.small,
        visualTransformation = if (isPasswordVisible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            IconButton(
                onClick = onToggleVisibility,
                enabled = enabled,
                modifier = Modifier.sizeIn(minWidth = touchSize, minHeight = touchSize)
            ) {
                Icon(
                    imageVector = if (isPasswordVisible) {
                        Icons.Outlined.VisibilityOff
                    } else {
                        Icons.Outlined.Visibility
                    },
                    contentDescription = visibilityDescription
                )
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(
            onDone = { onDone() }
        ),
        colors = accountFieldColors()
    )
}

@Composable
private fun accountFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = palette.ink,
    unfocusedTextColor = palette.ink,
    errorTextColor = palette.ink,
    disabledTextColor = palette.muted,
    focusedContainerColor = palette.bg,
    unfocusedContainerColor = palette.bg,
    errorContainerColor = palette.dangerBg,
    disabledContainerColor = palette.surfaceSoft,
    focusedBorderColor = palette.primary,
    unfocusedBorderColor = palette.lineStrong,
    errorBorderColor = palette.danger,
    disabledBorderColor = palette.line,
    focusedLabelColor = palette.primary,
    unfocusedLabelColor = palette.muted,
    errorLabelColor = palette.danger,
    disabledLabelColor = palette.muted,
    focusedTrailingIconColor = palette.muted,
    unfocusedTrailingIconColor = palette.muted,
    errorTrailingIconColor = palette.danger,
    cursorColor = palette.primary,
    errorCursorColor = palette.danger
)

@Preview(name = "SignIn Light 390dp", widthDp = 390)
@Composable
private fun SignInLightPreview() {
    OneKlassTheme(dark = false) {
        SignInScreen(
            state = SignInUiState(email = "user@example.invalid", showBack = true),
            onIntent = {}
        )
    }
}

@Preview(name = "SignIn Dark 390dp", widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SignInDarkPreview() {
    OneKlassTheme(dark = true) {
        SignInScreen(
            state = SignInUiState(email = "user@example.invalid", showBack = true),
            onIntent = {}
        )
    }
}

@Preview(name = "SignIn Error Long Text 320dp 1.5x", widthDp = 320, fontScale = 1.5f)
@Composable
private fun SignInErrorLongTextPreview() {
    OneKlassTheme(dark = false) {
        SignInScreen(
            state = SignInUiState(
                email = "very.long.customer.email.address@example.invalid",
                emailError = "Проверьте формат электронной почты перед повторной отправкой формы",
                passwordError = "Введите пароль длиной не менее восьми символов",
                generalError = "Не удалось выполнить вход. Проверьте подключение и попробуйте снова.",
                showBack = true
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "SignIn Loading Dark 320dp", widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SignInLoadingDarkPreview() {
    OneKlassTheme(dark = true) {
        SignInScreen(
            state = SignInUiState(
                email = "user@example.invalid",
                password = "••••••••",
                isLoading = true
            ),
            onIntent = {}
        )
    }
}
