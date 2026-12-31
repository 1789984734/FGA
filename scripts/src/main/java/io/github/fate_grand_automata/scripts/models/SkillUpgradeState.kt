package io.github.fate_grand_automata.scripts.models

import io.github.fate_grand_automata.scripts.modules.MAX_SKILL_LEVEL
import io.github.fate_grand_automata.scripts.modules.SkillLevel
import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject

/**
 * Levels of the normal or Append skills, index 0 being skill 1. Auto-detection fills in what is on
 * screen, the launcher the targets, and the run that follows reads both. Every run gets a new
 * instance, so nothing carries over to another Servant.
 */
@ScriptScope
class SkillUpgradeState @Inject constructor() {
    var isAppend = false
    var currentLevels: List<SkillLevel> = emptyList()

    var targetLevels: List<Int> = emptyList()

    var isNothingSelected = false

    fun initialTargets(preset: Int = if (isAppend) MAX_SKILL_LEVEL else 0) = currentLevels.map {
        if (it is SkillLevel.Known) maxOf(it.level, preset) else 0
    }
}
