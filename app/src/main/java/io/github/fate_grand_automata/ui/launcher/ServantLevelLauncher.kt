package io.github.fate_grand_automata.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.fate_grand_automata.R
import io.github.fate_grand_automata.prefs.core.ServantEnhancementPrefsCore
import io.github.fate_grand_automata.scripts.enums.GameServer
import io.github.fate_grand_automata.scripts.models.ServantLevelState.Companion.DEFAULT_TARGET_LEVEL
import io.github.fate_grand_automata.scripts.models.ServantLevelState.Companion.TARGET_LEVELS
import io.github.fate_grand_automata.ui.FGATheme
import io.github.fate_grand_automata.ui.Stepper
import io.github.fate_grand_automata.ui.prefs.remember
import kotlinx.coroutines.flow.first

@Composable
fun servantLevelLauncher(
    servantEnhancementPrefsCore: ServantEnhancementPrefsCore,
    gameServer: GameServer,
    modifier: Modifier = Modifier,
): ScriptLauncherResponseBuilder {
    var shouldPerformAscension by servantEnhancementPrefsCore.shouldPerformAscension.remember()
    var shouldPerformGrail by servantEnhancementPrefsCore.shouldPerformGrail.remember()
    var targetLevel by remember { mutableIntStateOf(DEFAULT_TARGET_LEVEL) }
    val showTarget = gameServer == GameServer.Cn && shouldPerformGrail
    var validInput by remember(showTarget) { mutableStateOf(true) }

    ServantLevelLauncherContent(
        shouldPerformAscension = shouldPerformAscension,
        shouldPerformGrail = shouldPerformGrail,
        targetLevel = targetLevel.takeIf { showTarget },
        onPerformAscensionChange = { shouldPerformAscension = it },
        onPerformGrailChange = { shouldPerformGrail = it },
        onTargetLevelChange = { level ->
            validInput = level != null
            if (level != null) targetLevel = level
        },
        modifier = modifier,
    )

    return ScriptLauncherResponseBuilder(
        canBuild = { validInput },
        build = { ScriptLauncherResponse.ServantEnhancement(targetLevel.takeIf { showTarget && validInput }) },
    )
}

@Composable
private fun ServantLevelLauncherContent(
    shouldPerformAscension: Boolean,
    shouldPerformGrail: Boolean,
    targetLevel: Int?,
    onPerformAscensionChange: (Boolean) -> Unit,
    onPerformGrailChange: (Boolean) -> Unit,
    onTargetLevelChange: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val showTarget = targetLevel != null
    // In short landscape dialogs, the expanded controls can be entirely below the fold.
    LaunchedEffect(showTarget) {
        if (showTarget) {
            val itemCount = snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            listState.animateScrollToItem(itemCount - 1)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .padding(top = 5.dp),
    ) {
        stickyHeader {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = MaterialTheme.colorScheme.background,
                    ),
            ) {
                Text(
                    text = stringResource(id = R.string.servant_enhancement),
                    style = MaterialTheme.typography.headlineSmall,
                )
                HorizontalDivider()
            }
        }
        item {
            Text(
                text = stringResource(R.string.note),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        item {
            Text(
                text = stringResource(id = R.string.servert_enhancement_warning_notice),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Justify,
            )
        }
        item {
            HorizontalDivider()
        }
        item {
            RowTextCheckBox(
                text = stringResource(R.string.servant_enhancement_perform_ascension_question),
                status = shouldPerformAscension,
                onStatusChange = onPerformAscensionChange,
            )
            Text(
                text = stringResource(R.string.servant_enhancement_perform_ascension_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        item {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 5.dp),
            )
        }
        item {
            RowTextCheckBox(
                text = stringResource(R.string.servant_enhancement_perform_grail),
                status = shouldPerformGrail,
                onStatusChange = onPerformGrailChange,
            )
            if (targetLevel != null) {
                GrailTargetControls(targetLevel, onTargetLevelChange)
            }
        }
    }
}

@Composable
private fun GrailTargetControls(targetLevel: Int, onTargetLevelChange: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.servant_enhancement_target_level),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.servant_enhancement_target_range, TARGET_LEVELS.first, TARGET_LEVELS.last),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Stepper(
                value = targetLevel,
                onValueChange = onTargetLevelChange,
                valueRange = TARGET_LEVELS.first..TARGET_LEVELS.last,
                delta = TARGET_LEVELS.step,
                onInputChange = onTargetLevelChange,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.servant_enhancement_target_presets),
                style = MaterialTheme.typography.bodyMedium,
            )
            listOf(90, 100, 110, 120).forEach { preset ->
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus()
                        onTargetLevelChange(preset)
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(preset.toString(), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun RowTextCheckBox(
    status: Boolean,
    text: String,
    onStatusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = status,
                role = Role.Checkbox,
                onValueChange = onStatusChange,
            )
            .heightIn(min = 48.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary,
            textAlign = TextAlign.Justify,
            modifier = Modifier.weight(1f),
        )

        Checkbox(
            checked = status,
            onCheckedChange = null,
        )
    }
}

@Preview(name = "Chinese", locale = "zh-rCN", widthDp = 360)
@Composable
private fun GrailTargetPreview() {
    ServantLevelLauncherPreviewContent(shouldPerformGrail = true, targetLevel = DEFAULT_TARGET_LEVEL)
}

@Preview(name = "Chinese", locale = "zh-rCN", widthDp = 360)
@Preview(name = "German", locale = "de", widthDp = 360)
@Preview(name = "Russian", locale = "ru", widthDp = 360)
@Preview(name = "Arabic", locale = "ar", widthDp = 360)
@Composable
private fun ServantLevelLauncherPreview() {
    ServantLevelLauncherPreviewContent(shouldPerformGrail = false, targetLevel = null)
}

@Composable
private fun ServantLevelLauncherPreviewContent(shouldPerformGrail: Boolean, targetLevel: Int?) {
    FGATheme {
        ServantLevelLauncherContent(
            shouldPerformAscension = true,
            shouldPerformGrail = shouldPerformGrail,
            targetLevel = targetLevel,
            onPerformAscensionChange = {},
            onPerformGrailChange = {},
            onTargetLevelChange = {},
        )
    }
}
