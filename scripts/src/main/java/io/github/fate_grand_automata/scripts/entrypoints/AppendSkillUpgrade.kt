package io.github.fate_grand_automata.scripts.entrypoints

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.Images
import io.github.fate_grand_automata.scripts.entrypoints.AutoSkillUpgrade.ExitReason
import io.github.fate_grand_automata.scripts.entrypoints.AutoSkillUpgrade.SkillResult
import io.github.fate_grand_automata.scripts.entrypoints.AutoSkillUpgrade.StopException
import io.github.fate_grand_automata.scripts.enums.GameServer
import io.github.fate_grand_automata.scripts.modules.EnhancementScreen
import io.github.fate_grand_automata.scripts.modules.MAX_SKILL_LEVEL
import io.github.fate_grand_automata.scripts.modules.SkillLevel
import io.github.fate_grand_automata.scripts.modules.SkillLevelReader
import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

/**
 * CN uses one screen for both enhancement and unlocking. Only advance from a verified menu
 * to a verified one-level enhancement, and never retry either button on a stale frame.
 */
@ScriptScope
class AppendSkillUpgrade @Inject constructor(
    private val screen: EnhancementScreen,
    private val reader: SkillLevelReader,
    api: IFgoAutomataApi,
) : IFgoAutomataApi by api {
    private val append get() = locations.skill.append

    private enum class Slot { Unselected, Ready, MissingMaterials, MissingQP, ReachedTarget }

    fun upgrade(slot: Int, start: Int, target: Int, onProgress: (Int) -> Unit): SkillResult {
        if (prefs.gameServer != GameServer.Cn || slot !in append.slots ||
            start !in 1 until target || target > MAX_SKILL_LEVEL
        ) {
            throw StopException(ExitReason.UnsafeScreen)
        }

        var status = awaitMenu(slot, start, target)
        if (status == Slot.Unselected) {
            append.icon(slot).click()
            status = awaitMenu(slot, start, target, requireSelected = true)
        }
        for (level in start until target) {
            when (status) {
                Slot.MissingMaterials -> return SkillResult.OutOfMaterials
                Slot.MissingQP -> return SkillResult.OutOfQP
                Slot.Ready -> confirmOneLevel(level)
                else -> throw StopException(ExitReason.UnsafeScreen)
            }

            status = awaitMenu(slot, level + 1, target, requireSelected = true, afterUpgrade = true)
            onProgress(level + 1)
        }
        return SkillResult.TargetReached
    }

    private fun awaitMenu(
        slot: Int,
        expected: Int,
        target: Int,
        requireSelected: Boolean = false,
        afterUpgrade: Boolean = false,
    ): Slot {
        var previous: Slot? = null
        var animationTaps = 0
        var resultTaps = 0
        var nextTap = 0
        // Allow the result animation and network round trip more time than a slot change.
        repeat(if (afterUpgrade) 60 else 10) { attempt ->
            if (attempt > 0) 400.milliseconds.wait()
            val status = useSameSnapIn {
                when {
                    screen.isNothingSelected() -> throw StopException(ExitReason.ServantDeselected)

                    screen.isAppendSkillMenu() -> readSlot(slot, expected, target)

                    !afterUpgrade || attempt < nextTap || screen.isOkButtonIn(append.decide) -> null

                    else -> {
                        // The game may ignore multiple taps while the result fades in.
                        // Recheck the result on each retry and back off within the menu timeout.
                        when {
                            isResult() -> resultTaps++
                            resultTaps == 0 && animationTaps < 2 && isAnimation() -> animationTaps++
                            else -> return@useSameSnapIn null
                        }
                        locations.enhancementSkipRapidClick.click()
                        nextTap = attempt + 2 * maxOf(1, resultTaps)
                        null
                    }
                }
            }
            if (status != null && status == previous && (!requireSelected || status != Slot.Unselected)) {
                return status
            }
            previous = status
        }
        throw StopException(if (afterUpgrade) ExitReason.NoProgress else ExitReason.UnsafeScreen)
    }

    private fun readSlot(slot: Int, expected: Int, target: Int): Slot? {
        val level = reader.readAppend(slot)
        if (level == SkillLevel.Locked) throw StopException(ExitReason.UnsafeScreen)
        if (level != SkillLevel.Known(expected)) return null
        if (expected == target) return Slot.ReachedTarget

        // Both edges must agree. A fresh menu can have no selection, but never two.
        var selected: Int? = null
        for (index in append.slots) {
            val upperWhite = append.upperEdge(index).isWhite()
            if (upperWhite != append.lowerEdge(index).isWhite()) return null
            if (upperWhite) continue
            if (selected != null) return null
            selected = index
        }
        return when {
            selected != slot -> Slot.Unselected
            screen.isSkillOutOfQP() -> Slot.MissingQP
            screen.isSkillOutOfMaterials() -> Slot.MissingMaterials
            images[Images.AppendSkillEnhance] in append.enhance -> Slot.Ready
            else -> null
        }
    }

    private fun confirmOneLevel(level: Int) {
        append.enhance.click()
        var previous = false
        repeat(10) {
            350.milliseconds.wait()
            val confirmed = useSameSnapIn {
                screen.isAppendSkillPage() &&
                    images[Images.AppendSkillConfirm] in append.confirmationTitle &&
                    images[Images.AppendSkillPrompt] in append.confirmationPrompt &&
                    screen.isOkButtonIn(append.decide) &&
                    reader.readAppendDialogLevel(append.currentLevel) == level &&
                    reader.readAppendDialogLevel(append.nextLevel) == level + 1
            }
            if (previous && confirmed) {
                append.decide.click()
                return
            }
            previous = confirmed
        }
        throw StopException(ExitReason.UnsafeScreen)
    }

    // Subpixel offsets drop the two 14 px labels to 0.717. Both must match in the same frame.
    private fun isAnimation() = append.animationAtk.exists(images[Images.AppendSkillAnimationAtk], similarity = 0.70) &&
        append.animationHp.exists(images[Images.AppendSkillAnimationHp], similarity = 0.70)

    // The pulsing touch prompt often scores below 0.8 even while clearly visible.
    private fun isResult(): Boolean {
        if (images[Images.AppendSkillResult] !in append.resultTitle) return false
        return images[Images.AppendSkillResultArrow] in append.resultArrow ||
            images[Images.TouchScreen] in locations.resultTouchScreenRegion
    }
}
