package io.github.fate_grand_automata.scripts.modules

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.models.SkillUpgradeState
import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/**
 * Reads the Skill Enhancement screen during auto-detection, so the launcher can show the current
 * skill levels.
 */
@ScriptScope
class AutoSkillSetup @Inject constructor(
    api: IFgoAutomataApi,
    private val enhancementScreen: EnhancementScreen,
    private val skillLevelReader: SkillLevelReader,
    private val state: SkillUpgradeState,
) : IFgoAutomataApi by api {

    /**
     * Must be called outside of `useSameSnapIn`, so that each retry gets a fresh screenshot.
     */
    fun readSkillScreen(isAppend: Boolean) {
        state.isAppend = isAppend
        state.isNothingSelected = enhancementScreen.isNothingSelected()
        if (state.isNothingSelected) {
            return
        }

        state.currentLevels = if (isAppend) readAppendLevels() else (1..3).map { readWithRetries(it) }
    }

    /** Scan all five slots in one frame. Never infer a lock from an OCR failure. */
    private fun readAppendLevels(): List<SkillLevel> {
        val slots = locations.skill.append.slots
        val unreadable = slots.map { SkillLevel.Unreadable }
        var previous: List<SkillLevel> = unreadable
        var confirmed: List<SkillLevel> = unreadable
        repeat(4) { attempt ->
            if (attempt > 0) 0.5.seconds.wait()
            val frame = useSameSnapIn {
                if (!enhancementScreen.isAppendSkillMenu() || enhancementScreen.isNothingSelected()) {
                    unreadable
                } else {
                    slots.map(skillLevelReader::readAppend)
                }
            }
            confirmed = previous.zip(frame) { old, new -> if (old == new) new else SkillLevel.Unreadable }
            if (SkillLevel.Unreadable !in confirmed) return confirmed
            previous = frame
        }
        return confirmed
    }

    private fun readWithRetries(skillNumber: Int): SkillLevel {
        var previous: SkillLevel.Known? = null

        repeat(4) { attempt ->
            when (val level = skillLevelReader.read(skillNumber)) {
                SkillLevel.Locked -> return level

                is SkillLevel.Known -> {
                    if (level == previous) {
                        return level
                    }
                    previous = level
                }

                SkillLevel.Unreadable -> previous = null
            }

            if (attempt < 3) {
                0.5.seconds.wait()
            }
        }

        return SkillLevel.Unreadable
    }
}
