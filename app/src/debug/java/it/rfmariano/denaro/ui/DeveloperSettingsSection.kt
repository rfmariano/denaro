@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package it.rfmariano.denaro.ui

import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.FinanceSessionProvider
import kotlinx.coroutines.launch

@Composable
internal fun DeveloperSettingsSection(provider: FinanceSessionProvider) {
    val session by provider.session.collectAsStateWithLifecycle()
    val localeTag = LocalConfiguration.current.locales[0].toLanguageTag()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val enabled = session?.isDemo == true

    SettingsSectionHeader(R.string.developer_options)
    SwitchSettingsItem(
        icon = R.drawable.ms_build,
        title = stringResource(R.string.demo_mode),
        value = stringResource(
            if (failed) R.string.demo_mode_failed else R.string.demo_mode_description,
        ),
        checked = enabled,
        enabled = !busy,
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
        iconContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        onCheckedChange = { target ->
            busy = true
            failed = false
            scope.launch {
                runCatching { provider.setDemoMode(target, localeTag) }
                    .onFailure { failed = true }
                busy = false
            }
        },
    )
}
