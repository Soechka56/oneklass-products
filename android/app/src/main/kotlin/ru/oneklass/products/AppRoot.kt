package ru.oneklass.products

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme

@Composable
internal fun AppRoot(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val gap = dimensionResource(DesignR.dimen.ds_radius)
    Scaffold { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(gap),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = dimensionResource(R.dimen.app_settings_max_width)),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                Surface(shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(gap)) {
                        Text(stringResource(R.string.app_theme_title), style = MaterialTheme.typography.titleLarge)
                        ThemeChoices(mode, onSelect)
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeChoices(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for (choice in ThemeMode.entries) {
            val selected = choice == mode
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
                    .selectable(selected, role = Role.RadioButton, onClick = { onSelect(choice) }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_small_radius))
            ) {
                RadioButton(selected = selected, onClick = null)
                val label = when (choice) {
                    ThemeMode.SYSTEM -> R.string.app_theme_system
                    ThemeMode.LIGHT -> R.string.app_theme_light
                    ThemeMode.DARK -> R.string.app_theme_dark
                }
                Text(stringResource(label))
            }
        }
    }
}

@Preview(widthDp = 320, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(widthDp = 840, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemePreview() {
    OneKlassTheme {
        AppRoot(mode = ThemeMode.SYSTEM, onSelect = {})
    }
}
