package ru.oneklass.products.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.R
import ru.oneklass.products.ThemeMode
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.UserRole

@Composable
internal fun AccountScreen(state: AccountUiState, onIntent: (AccountIntent) -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        containerColor = palette.bg,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            BrandHeader(
                onBackClick = if (state.showBack) {
                    { onIntent(AccountIntent.Back) }
                } else {
                    null
                }
            )
        }
    ) { innerPadding ->
        val padding = dimensionResource(DesignR.dimen.ds_screen_padding)
        val gap = dimensionResource(DesignR.dimen.ds_section_gap)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            val presentation = resolveAccountPresentation(state, windowLayoutFor(maxWidth))
            val containerMaxWidth = dimensionResource(
                if (presentation.useTwoColumnLayout) {
                    R.dimen.account_wide_max_width
                } else {
                    R.dimen.account_form_max_width
                }
            )
            Column(
                modifier = Modifier
                    .widthIn(max = containerMaxWidth)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                GroupTitle(text = stringResource(R.string.account_screen_title))
                val errorMessage = nonBlankOrNull(state.errorMessage)
                if (errorMessage != null) {
                    AccountErrorBanner(message = errorMessage)
                }
                if (presentation.useTwoColumnLayout) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(gap)
                        ) {
                            AccountPrimarySection(state, presentation, onIntent)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(gap)
                        ) {
                            ThemeSettingsPanel(
                                mode = state.themeMode,
                                onSelect = { onIntent(AccountIntent.ThemeSelected(it)) }
                            )
                        }
                    }
                } else {
                    AccountPrimarySection(state, presentation, onIntent)
                    ThemeSettingsPanel(
                        mode = state.themeMode,
                        onSelect = { onIntent(AccountIntent.ThemeSelected(it)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountPrimarySection(
    state: AccountUiState,
    presentation: AccountPresentation,
    onIntent: (AccountIntent) -> Unit
) {
    val session = state.session
    if (presentation.showProfilePanel && session != null) {
        ProfilePanel(profile = session)
    }
    if (presentation.showStorePanel) {
        StorePanel(
            store = state.currentStore,
            showAction = presentation.showStoreAction,
            actionEnabled = !state.isSigningOut,
            onChangeStore = { onIntent(AccountIntent.OpenStoreChoice) }
        )
    }
    if (presentation.showSignInAction) {
        Panel {
            GroupTitle(text = stringResource(R.string.account_sign_in_section))
            Hint(text = stringResource(R.string.account_sign_in_hint))
            Action(
                title = stringResource(R.string.account_sign_in_open_action),
                onClick = { onIntent(AccountIntent.OpenSignIn) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    if (presentation.showSignOutAction) {
        SignOutButton(
            isSigningOut = state.isSigningOut,
            onClick = { onIntent(AccountIntent.SignOut) }
        )
    }
}

@Composable
private fun ProfilePanel(profile: AccountProfile) {
    val displayName = nonBlankOrNull(profile.displayName)
    val email = nonBlankOrNull(profile.email)
    val roleLabel = stringResource(
        when (profile.role) {
            UserRole.CUSTOMER -> R.string.account_role_customer
            UserRole.EMPLOYEE -> R.string.account_role_employee
        }
    )
    Panel {
        GroupTitle(text = stringResource(R.string.account_profile_section))
        if (displayName != null) {
            PairRow(
                label = stringResource(R.string.account_profile_name_label),
                value = displayName
            )
        }
        if (email != null) {
            PairRow(
                label = stringResource(R.string.account_profile_email_label),
                value = email
            )
        }
        PairRow(
            label = stringResource(R.string.account_profile_role_label),
            value = roleLabel
        )
    }
}

@Composable
private fun StorePanel(
    store: AccountStoreSummary?,
    showAction: Boolean,
    actionEnabled: Boolean,
    onChangeStore: () -> Unit
) {
    Panel {
        GroupTitle(text = stringResource(R.string.account_store_section))
        if (store != null) {
            PairRow(
                label = stringResource(R.string.account_store_name_label),
                value = store.name
            )
            nonBlankOrNull(store.address)?.let { address ->
                PairRow(
                    label = stringResource(R.string.account_store_address_label),
                    value = address
                )
            }
            nonBlankOrNull(store.hours)?.let { hours ->
                PairRow(
                    label = stringResource(R.string.account_store_hours_label),
                    value = hours
                )
            }
        } else {
            Hint(text = stringResource(R.string.account_store_unselected))
        }
        if (showAction) {
            OutlinedButton(
                onClick = onChangeStore,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = dimensionResource(DesignR.dimen.ds_touch)),
                enabled = actionEnabled,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(
                    dimensionResource(DesignR.dimen.ds_line),
                    palette.lineStrong
                ),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.ink)
            ) {
                Text(
                    text = stringResource(
                        if (store != null) {
                            R.string.account_store_change_action
                        } else {
                            R.string.account_store_choose_action
                        }
                    ),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ThemeSettingsPanel(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val touchSize = dimensionResource(DesignR.dimen.ds_touch)
    val itemGap = dimensionResource(DesignR.dimen.ds_item_gap)
    Panel {
        GroupTitle(text = stringResource(R.string.account_theme_section))
        Hint(text = stringResource(R.string.account_theme_hint))
        Column(modifier = Modifier.selectableGroup()) {
            for (choice in ThemeMode.entries) {
                val selected = choice == mode
                val label = when (choice) {
                    ThemeMode.SYSTEM -> R.string.account_theme_system
                    ThemeMode.LIGHT -> R.string.account_theme_light
                    ThemeMode.DARK -> R.string.account_theme_dark
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = touchSize)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { onSelect(choice) }
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(itemGap)
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(
                        text = stringResource(label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.ink
                    )
                }
            }
        }
    }
}

@Composable
private fun SignOutButton(isSigningOut: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimensionResource(DesignR.dimen.ds_touch)),
        enabled = !isSigningOut,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            dimensionResource(DesignR.dimen.ds_line),
            if (isSigningOut) palette.line else palette.danger
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = palette.danger,
            disabledContentColor = palette.muted
        )
    ) {
        if (isSigningOut) {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(end = dimensionResource(DesignR.dimen.ds_item_gap))
                    .size(dimensionResource(DesignR.dimen.ds_progress_small)),
                strokeWidth = dimensionResource(DesignR.dimen.ds_progress_stroke),
                color = palette.muted
            )
        }
        Text(
            text = stringResource(
                if (isSigningOut) {
                    R.string.account_sign_out_loading
                } else {
                    R.string.account_sign_out_action
                }
            ),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun AccountErrorBanner(message: String, modifier: Modifier = Modifier) {
    val padding = dimensionResource(DesignR.dimen.ds_panel_padding)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = palette.dangerBg,
        border = BorderStroke(
            dimensionResource(DesignR.dimen.ds_line),
            palette.danger
        )
    ) {
        Row(
            modifier = Modifier.padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(R.dimen.account_icon_sm)),
                tint = palette.danger
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.danger
            )
        }
    }
}
