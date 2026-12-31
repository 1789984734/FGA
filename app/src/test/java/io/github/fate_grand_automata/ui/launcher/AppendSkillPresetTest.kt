package io.github.fate_grand_automata.ui.launcher

import io.github.fate_grand_automata.scripts.models.SkillUpgradeState
import io.github.fate_grand_automata.scripts.modules.SkillLevel
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppendSkillPresetTest {
    @Test
    fun presetCanUndoAutomaticMaxLevelWhenEveryUnlockedSkillIsAtLevelNine() {
        val state = SkillUpgradeState().apply {
            isAppend = true
            currentLevels = listOf(
                SkillLevel.Locked,
                SkillLevel.Known(9),
                SkillLevel.Unreadable,
                SkillLevel.Known(9),
                SkillLevel.Known(10),
            )
        }

        assertTrue(state.canSetSkillPreset(state.initialTargets(), 9))
        assertFalse(state.canSetSkillPreset(state.initialTargets(9), 9))
        assertTrue(state.canSetSkillPreset(state.initialTargets(9), 10))
    }

    @Test
    fun noPresetAppliesToLockedUnreadableOrMaxedSkills() {
        val state = SkillUpgradeState().apply {
            isAppend = true
            currentLevels = listOf(
                SkillLevel.Locked,
                SkillLevel.Known(10),
                SkillLevel.Unreadable,
                SkillLevel.Known(10),
                SkillLevel.Locked,
            )
        }

        for (preset in listOf(6, 9, 10)) {
            assertFalse(state.canSetSkillPreset(state.initialTargets(), preset))
        }
    }

    @Test
    fun normalSkillPresetsStillRequireASkillBelowThePreset() {
        val state = SkillUpgradeState().apply { currentLevels = List(3) { SkillLevel.Known(9) } }
        assertFalse(state.canSetSkillPreset(state.initialTargets(10), 9))
        assertTrue(state.canSetSkillPreset(state.initialTargets(), 10))
    }
}
