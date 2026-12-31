package io.github.fate_grand_automata.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.fate_grand_automata.R
import io.github.fate_grand_automata.scripts.models.SkillUpgradeState
import io.github.fate_grand_automata.scripts.modules.MAX_SKILL_LEVEL
import io.github.fate_grand_automata.scripts.modules.SkillLevel
import io.github.fate_grand_automata.ui.FGATheme
import io.github.fate_grand_automata.ui.Stepper

@Composable
fun skillLauncher(state: SkillUpgradeState, modifier: Modifier = Modifier): ScriptLauncherResponseBuilder {
    var targets by remember(state) { mutableStateOf<List<Int?>>(state.initialTargets()) }
    val hasAnythingToUpgrade = state.currentLevels.indices.any { index ->
        val current = state.currentLevels[index]
        current is SkillLevel.Known && (targets[index] ?: 0) > current.level
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 5.dp),
    ) {
        SkillLauncherHeader(state)
        if (!state.isNothingSelected) {
            PresetRow(state, targets) { targets = it }
            state.currentLevels.forEachIndexed { index, currentLevel ->
                SkillRow(
                    skillNumber = index + 1,
                    isAppend = state.isAppend,
                    currentLevel = currentLevel,
                    targetLevel = targets[index],
                    onTargetLevelChange = { level ->
                        targets = targets.toMutableList().apply { this[index] = level }
                    },
                )
            }

            if (!hasAnythingToUpgrade && (!state.isAppend || state.hasSkillBelow(MAX_SKILL_LEVEL))) {
                Text(
                    stringResource(R.string.skill_upgrade_nothing_selected),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }

    return ScriptLauncherResponseBuilder(
        canBuild = { !state.isNothingSelected && null !in targets && hasAnythingToUpgrade },
        build = { ScriptLauncherResponse.Skill(targets.requireNoNulls()) },
    )
}

@Composable
private fun SkillLauncherHeader(state: SkillUpgradeState) {
    Text(
        stringResource(if (state.isAppend) R.string.append_skill_upgrade else R.string.skill_upgrade),
        style = MaterialTheme.typography.titleLarge,
    )
    HorizontalDivider(
        modifier = Modifier
            .padding(5.dp)
            .padding(bottom = if (state.isAppend) 4.dp else 16.dp),
    )
    if (state.isNothingSelected) {
        Text(
            stringResource(R.string.servant_enhancement_none_selected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

private fun SkillUpgradeState.hasSkillBelow(level: Int) =
    currentLevels.any { it is SkillLevel.Known && it.level < level }

// A lower preset can undo the automatic Lv. 10 targets even when all skills are already Lv. 9.
internal fun SkillUpgradeState.canSetSkillPreset(targets: List<Int?>, preset: Int) =
    hasSkillBelow(preset) || (isAppend && initialTargets(preset) != targets)

/**
 * Buttons that set every unlocked skill to the same target level. A skill already above the preset
 * keeps its current level.
 */
@Composable
private fun PresetRow(state: SkillUpgradeState, targets: List<Int?>, onPresetClick: (List<Int>) -> Unit) {
    val focusManager = LocalFocusManager.current
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(
                if (state.isAppend) R.string.append_skill_all_unlocked else R.string.skill_upgrade_all_skills,
            ),
            style = MaterialTheme.typography.bodyLarge,
            modifier = if (state.isAppend) Modifier else Modifier.weight(1f),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(6, 9, 10).forEach { preset ->
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus()
                        onPresetClick(state.initialTargets(preset))
                    },
                    enabled = state.canSetSkillPreset(targets, preset),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(stringResource(R.string.skill_upgrade_current_level, preset), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SkillRow(
    skillNumber: Int,
    isAppend: Boolean,
    currentLevel: SkillLevel,
    targetLevel: Int?,
    onTargetLevelChange: (Int?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Same height as a row with a Stepper, so all rows line up
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(
                if (isAppend) R.string.append_skill_number else R.string.skill_upgrade_skill_number,
                skillNumber,
            ),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )

        when (currentLevel) {
            SkillLevel.Locked -> StatusText(
                stringResource(if (isAppend) R.string.append_skill_locked else R.string.skill_upgrade_locked),
            )

            SkillLevel.Unreadable -> StatusText(stringResource(R.string.skill_upgrade_unreadable))

            is SkillLevel.Known -> if (currentLevel.level >= MAX_SKILL_LEVEL) {
                StatusText(stringResource(R.string.skill_upgrade_max_level))
            } else {
                Text(
                    stringResource(R.string.skill_upgrade_current_level, currentLevel.level) + "  →",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )

                Stepper(
                    value = targetLevel ?: currentLevel.level,
                    onValueChange = onTargetLevelChange,
                    valueRange = currentLevel.level..MAX_SKILL_LEVEL,
                    onInputChange = if (isAppend) onTargetLevelChange else null,
                )
            }
        }
    }
}

@Composable
private fun StatusText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.padding(end = 20.dp),
    )
}

@Preview(locale = "zh-rCN", widthDp = 420, heightDp = 300)
@Preview(locale = "de", widthDp = 360)
@Preview(locale = "ru", widthDp = 360)
@Preview(locale = "ar", widthDp = 360)
@Composable
private fun PreviewAppendSkillLauncher() {
    val state = remember {
        SkillUpgradeState().apply {
            isAppend = true
            currentLevels = listOf(
                SkillLevel.Locked,
                SkillLevel.Known(1),
                SkillLevel.Unreadable,
                SkillLevel.Known(9),
                SkillLevel.Known(10),
            )
        }
    }
    FGATheme { skillLauncher(state) }
}
