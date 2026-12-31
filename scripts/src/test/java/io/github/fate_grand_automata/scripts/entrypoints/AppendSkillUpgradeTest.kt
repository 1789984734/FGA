package io.github.fate_grand_automata.scripts.entrypoints

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.Images
import io.github.fate_grand_automata.scripts.entrypoints.AutoSkillUpgrade.ExitReason
import io.github.fate_grand_automata.scripts.entrypoints.AutoSkillUpgrade.SkillResult
import io.github.fate_grand_automata.scripts.enums.GameServer
import io.github.fate_grand_automata.scripts.models.SkillUpgradeState
import io.github.fate_grand_automata.scripts.modules.ConnectionRetry
import io.github.fate_grand_automata.scripts.modules.EnhancementScreen
import io.github.fate_grand_automata.scripts.modules.SkillLevel
import io.github.fate_grand_automata.scripts.modules.SkillLevelReader
import io.github.lib_automata.ExitManager
import io.github.lib_automata.Location
import io.github.lib_automata.Pattern
import io.github.lib_automata.Region
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AppendSkillUpgradeTest {
    private val api = mockk<IFgoAutomataApi>(relaxed = true)
    private val append = api.locations.skill.append
    private val menu = setOf(Images.AppendSkillTitle, Images.AppendSkillMenu, Images.AppendSkillEnhance)
    private val dialog = setOf(Images.AppendSkillTitle, Images.AppendSkillConfirm, Images.AppendSkillPrompt, Images.Ok)
    private val animation = setOf(Images.AppendSkillAnimationAtk, Images.AppendSkillAnimationHp)
    private val result = setOf(Images.AppendSkillResult, Images.AppendSkillResultArrow)
    private val dismiss = api.locations.enhancementSkipRapidClick
    private val dismissFrames = mutableListOf<Int>()

    // Keep a screen visible until its expected tap. A null tap must never be clicked.
    private class Screen(
        val tap: Any?,
        val visible: Set<Images>,
        val selected: Int? = 2,
        val levels: Map<Int, Int> = mapOf(2 to 1, 4 to 9, 5 to 10),
        val from: Int = 1,
        val to: Int = from + 1,
    ) {
        val reads = mutableSetOf<Int>()
    }

    private val screens = ArrayDeque<Screen>()
    private val screen get() = screens.first()
    private var snapshots = 0

    init {
        every { api.prefs.gameServer } returns GameServer.Cn
        every { append.slots } returns 1..5
        every { api.useSameSnapIn(any<() -> Any?>()) } answers {
            assertTrue(++snapshots < 200, "Script did not exit")
            firstArg<() -> Any?>().invoke()
        }
        with(api) {
            every { any<Region>().contains(any<Pattern>()) } answers { visible(firstArg(), secondArg()) }
            every { any<Region>().exists(any(), any(), any()) } answers { visible(firstArg(), secondArg()) }
            every { any<Region>().contains(any<Collection<Pattern>>()) } answers {
                firstArg<Region>() == append.decide && Images.Ok in screen.visible
            }
            for (slot in append.slots) {
                every { append.icon(slot) } returns mockk<Location>()
                every { append.lock(slot) } returns mockk<Region>()
                every { append.upperEdge(slot) } returns mockk<Region>()
                every { append.lowerEdge(slot) } returns mockk<Region>()
                every { append.level(slot) } returns mockk<Region>()
                val upper = append.upperEdge(slot)
                val lower = append.lowerEdge(slot)
                val level = append.level(slot)
                every { upper.isWhite() } answers { screen.selected != slot }
                every { lower.isWhite() } answers { screen.selected != slot }
                every { level.detectText(outlinedText = true, upscale = true) } answers {
                    if (slot == screen.selected) screen.reads += snapshots
                    screen.levels[slot]?.let { "$it/10" }.orEmpty()
                }
            }
            val current = append.currentLevel
            val next = append.nextLevel
            every { current.detectRawText(upscale = true) } answers { screen.from.toString() }
            every { next.detectRawText(upscale = true) } answers {
                screen.reads += snapshots
                screen.to.toString()
            }
            every { any<Region>().click(any()) } answers { tap(firstArg(), secondArg()) }
            every { any<Location>().click(any()) } answers { tap(firstArg(), secondArg()) }
        }
    }

    private fun visible(region: Region, pattern: Pattern): Boolean {
        if (pattern == api.images[Images.AppendSkillLock]) {
            return append.slots.any { it !in screen.levels && region == append.lock(it) }
        }
        return screen.visible.any { api.images[it] == pattern }
    }

    private fun tap(control: Any, times: Int) {
        assertEquals(1, times)
        assertEquals(screen.tap, control)
        if (control == append.enhance || control == append.decide) {
            assertTrue(screen.reads.size >= 2, "Expected levels from two separate frames before $control")
        }
        if (control == dismiss) dismissFrames += snapshots
        screens.removeFirst()
    }

    private fun runToExit(target2: Int = 2, target4: Int = 9): AutoSkillUpgrade.ExitException {
        val state = SkillUpgradeState().apply {
            isAppend = true
            currentLevels = listOf(
                SkillLevel.Locked,
                SkillLevel.Known(1),
                SkillLevel.Locked,
                SkillLevel.Known(9),
                SkillLevel.Known(10),
            )
            targetLevels = listOf(0, target2, 0, target4, 10)
        }
        return runToExit(state)
    }

    private fun runToExit(state: SkillUpgradeState): AutoSkillUpgrade.ExitException {
        val enhancement = EnhancementScreen(api)
        val reader = SkillLevelReader(api)
        val script = AutoSkillUpgrade(
            ConnectionRetry(api),
            enhancement,
            reader,
            AppendSkillUpgrade(enhancement, reader, api),
            state,
            ExitManager(),
            api,
        )
        val exit = assertFailsWith<AutoSkillUpgrade.ExitException> { script.script() }
        exit.reason.cause?.let { throw it }
        assertTrue(exit.isAppend)
        assertEquals(1, screens.size, "Missed taps on exit with ${exit.reason}")
        return exit
    }

    @Test
    fun defaultTargetsMaxAllThreeUnlockedSkillsOnTheCnReferenceScreen() {
        val unlocked = listOf(2, 4, 5)
        var levels = unlocked.associateWith { 1 }
        val state = SkillUpgradeState().apply {
            isAppend = true
            currentLevels = append.slots.map { if (it in unlocked) SkillLevel.Known(1) else SkillLevel.Locked }
            targetLevels = initialTargets()
        }
        val enhance = append.enhance
        val decide = append.decide
        var selected = 2
        for (slot in unlocked) {
            if (selected != slot) {
                screens += Screen(append.icon(slot), menu - Images.AppendSkillEnhance, selected, levels)
                selected = slot
            }
            for (level in 1..9) {
                screens += Screen(enhance, menu, selected, levels)
                screens += Screen(decide, dialog, from = level)
                if (slot == 2 && level == 1) screens += Screen(dismiss, result)
                levels = levels + (slot to level + 1)
            }
        }
        screens += Screen(null, menu - Images.AppendSkillEnhance, selected, levels)

        val exit = runToExit(state)
        assertEquals(ExitReason.Done, exit.reason)
        assertEquals(listOf(null, 10, null, 10, 10), exit.summaries.map { it.endLevel })
        assertEquals(
            append.slots.map { if (it in unlocked) SkillResult.TargetReached else SkillResult.Locked },
            exit.summaries.map { it.result },
        )
        with(api) {
            verify(exactly = 27) { enhance.click() }
            verify(exactly = 27) { decide.click() }
            verify(exactly = 1) { dismiss.click() }
        }
    }

    @Test
    fun upgradesOnlyUnlockedSkillsInTheirOriginalSlots() {
        screens += Screen(append.enhance, menu)
        screens += Screen(append.decide, dialog)
        screens += Screen(append.enhance, menu, levels = mapOf(2 to 2, 4 to 9, 5 to 10))
        screens += Screen(append.decide, dialog, from = 2)
        val levels = mapOf(2 to 3, 4 to 9, 5 to 10)
        screens += Screen(append.icon(4), menu, levels = levels)
        screens += Screen(append.enhance, menu, selected = 4, levels = levels)
        screens += Screen(append.decide, dialog, from = 9)
        screens += Screen(null, menu, selected = 4, levels = levels + (4 to 10))

        val exit = runToExit(target2 = 3, target4 = 10)
        assertEquals(ExitReason.Done, exit.reason)
        assertEquals(listOf(null, 3, null, 10, 10), exit.summaries.map { it.endLevel })
        assertEquals(
            listOf(
                SkillResult.Locked,
                SkillResult.TargetReached,
                SkillResult.Locked,
                SkillResult.TargetReached,
                SkillResult.AlreadyMaxed,
            ),
            exit.summaries.map { it.result },
        )
    }

    @Test
    fun lackOfMaterialsSkipsOnlyTheAffectedSkill() {
        screens += Screen(append.icon(4), menu + Images.SkillInsufficientMaterials)
        screens += Screen(append.enhance, menu, selected = 4)
        screens += Screen(append.decide, dialog, from = 9)
        screens += Screen(null, menu, selected = 4, levels = mapOf(2 to 1, 4 to 10, 5 to 10))
        val exit = runToExit(target4 = 10)
        assertEquals(ExitReason.Done, exit.reason)
        assertEquals(SkillResult.OutOfMaterials, exit.summaries[1].result)
        assertEquals(SkillResult.TargetReached, exit.summaries[3].result)
    }

    @Test
    fun lackOfQpStopsBeforeSelectingTheNextSkill() {
        screens += Screen(null, menu + Images.SkillInsufficientQP)
        val exit = runToExit(target4 = 10)
        assertEquals(ExitReason.RanOutOfQP, exit.reason)
        assertEquals(SkillResult.OutOfQP, exit.summaries[1].result)
        assertEquals(SkillResult.NotFinished, exit.summaries[3].result)
    }

    private fun rejectDialog(visible: Set<Images> = dialog, from: Int = 1, to: Int = 2) {
        screens += Screen(append.enhance, menu)
        screens += Screen(null, visible, from = from, to = to)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun rejectsWrongDialogTitle() = rejectDialog(dialog - Images.AppendSkillConfirm)

    @Test
    fun rejectsDialogOutsideAppendPage() = rejectDialog(dialog - Images.AppendSkillTitle)

    @Test
    fun rejectsMissingEnhancementPrompt() = rejectDialog(dialog - Images.AppendSkillPrompt)

    @Test
    fun rejectsMissingDecisionButton() = rejectDialog(dialog - Images.Ok)

    @Test
    fun rejectsWrongCurrentLevel() = rejectDialog(from = 3)

    @Test
    fun rejectsWrongNextLevel() = rejectDialog(to = 3)

    @Test
    fun rejectsAlternatingConfirmationLevels() {
        val current = append.currentLevel
        var reads = 0
        with(api) {
            every { current.detectRawText(upscale = true) } answers { if (++reads % 2 == 1) "1" else "3" }
        }
        rejectDialog()
    }

    @Test
    fun advancesFromSevenToEightOnceWhenMlKitRepeatsTheEightOnANewLine() = checkDialogAdvance(2, 7, "等级\n7", "等级\n8\n8")

    @Test
    fun advancesTheFourthSkillOnceWhenMlKitReturnsTheNextLevelBeforeItsLabel() =
        checkDialogAdvance(4, 4, "等级\n4", "5\n等级、")

    private fun checkDialogAdvance(slot: Int, from: Int, currentLabel: String, nextLabel: String) {
        val current = append.currentLevel
        val next = append.nextLevel
        with(api) {
            every { current.detectRawText(upscale = true) } returns currentLabel
            every { next.detectRawText(upscale = true) } answers {
                screen.reads += snapshots
                nextLabel
            }
        }
        screens += Screen(append.enhance, menu, selected = slot, levels = mapOf(slot to from))
        screens += Screen(append.decide, dialog, from = from)
        screens += Screen(dismiss, animation)
        screens += Screen(dismiss, result)
        screens += Screen(null, menu, selected = slot, levels = mapOf(slot to from + 1))
        val state = SkillUpgradeState().apply {
            isAppend = true
            currentLevels = append.slots.map { if (it == slot) SkillLevel.Known(from) else SkillLevel.Locked }
            targetLevels = initialTargets(from + 1)
        }
        val exit = runToExit(state)
        assertEquals(ExitReason.Done, exit.reason)
        assertEquals(from + 1, exit.summaries[slot - 1].endLevel)
        assertEquals(SkillResult.TargetReached, exit.summaries[slot - 1].result)
    }

    @Test
    fun doesNotRetryConflictingNumbersUntilOneMatches() {
        val next = append.nextLevel
        with(api) {
            every { next.detectRawText(upscale = true) } returns "等级\n2\n3"
            every { next.detectText(upscale = true) } returns "等级2"
        }
        rejectDialog()
        with(api) { verify(exactly = 0) { next.detectText(upscale = true) } }
    }

    @Test
    fun neverConfirmsAPreexistingDialog() {
        screens += Screen(null, dialog)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun doesNotTapTheMenuBehindAPreexistingDialog() {
        screens += Screen(null, dialog + menu)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun doesNotTapAnUnknownScreen() {
        screens += Screen(null, emptySet())
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun refusesTheSameMenuOnOtherServers() {
        every { api.prefs.gameServer } returns GameServer.Tw
        screens += Screen(null, menu)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun refusesTheUnlockButtonEvenWithValidLevels() {
        screens += Screen(null, menu - Images.AppendSkillEnhance)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun doesNotTapASkillThatBecameLocked() {
        screens += Screen(null, menu, selected = 4, levels = mapOf(4 to 9, 5 to 10))
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun doesNotUpgradeIfSelectionStayedOnAnotherSlot() {
        screens += Screen(append.icon(2), menu, selected = 4)
        screens += Screen(null, menu, selected = 4)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun selectsTheTargetWhenAllIconEdgesAreWhite() {
        screens += Screen(append.icon(2), menu - Images.AppendSkillEnhance, selected = null)
        screens += Screen(append.enhance, menu)
        screens += Screen(append.decide, dialog)
        screens += Screen(null, menu, levels = mapOf(2 to 2, 4 to 9, 5 to 10))
        val exit = runToExit()
        assertEquals(ExitReason.Done, exit.reason)
        assertEquals(SkillResult.TargetReached, exit.summaries[1].result)
    }

    @Test
    fun doesNotTapWhenOnlyOneEdgeIsHighlighted() {
        val upper = append.upperEdge(2)
        with(api) {
            every { upper.isWhite() } returns false
        }
        screens += Screen(null, menu, selected = null)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    @Test
    fun refusesAnAmbiguousSelection() {
        val upper = append.upperEdge(4)
        val lower = append.lowerEdge(4)
        with(api) {
            every { upper.isWhite() } returns false
            every { lower.isWhite() } returns false
        }
        screens += Screen(null, menu)
        assertEquals(ExitReason.UnsafeScreen, runToExit().reason)
    }

    private fun confirmFirstUpgrade() {
        screens += Screen(append.enhance, menu)
        screens += Screen(append.decide, dialog)
    }

    @Test
    fun dismissesAnimationAndResultThenStopsTappingOnTheMenu() {
        confirmFirstUpgrade()
        screens += Screen(dismiss, animation)
        screens += Screen(dismiss, result)
        screens += Screen(null, menu + result, levels = mapOf(2 to 2, 4 to 9, 5 to 10))
        assertEquals(ExitReason.Done, runToExit().reason)
        assertEquals(2, dismissFrames.size)
    }

    @Test
    fun acceptsTheTouchPromptAlongsideTheAppendResultTitle() {
        confirmFirstUpgrade()
        screens += Screen(dismiss, setOf(Images.AppendSkillResult, Images.TouchScreen))
        screens += Screen(null, menu, levels = mapOf(2 to 2, 4 to 9, 5 to 10))
        assertEquals(ExitReason.Done, runToExit().reason)
    }

    @Test
    fun animationAndResultHaveIndependentRetriesForEveryLevel() {
        for (level in 1..2) {
            screens += Screen(append.enhance, menu, levels = mapOf(2 to level, 4 to 9, 5 to 10))
            screens += Screen(append.decide, dialog, from = level)
            repeat(2) { screens += Screen(dismiss, animation) }
            repeat(2) { screens += Screen(dismiss, result) }
        }
        screens += Screen(null, menu, levels = mapOf(2 to 3, 4 to 9, 5 to 10))
        assertEquals(ExitReason.Done, runToExit(target2 = 3).reason)
        assertEquals(8, dismissFrames.size)
    }

    @Test
    fun recoversWhenTheFirstTwoResultTapsAreIgnoredOnTheFifthSkill() {
        val state = SkillUpgradeState().apply {
            isAppend = true
            currentLevels =
                listOf(
                    SkillLevel.Locked,
                    SkillLevel.Known(10),
                    SkillLevel.Locked,
                    SkillLevel.Known(10),
                    SkillLevel.Known(2),
                )
            targetLevels = initialTargets(3)
        }
        val enhance = append.enhance
        val decide = append.decide
        screens += Screen(enhance, menu, selected = 5, levels = mapOf(5 to 2))
        screens += Screen(decide, dialog, from = 2)
        screens += Screen(dismiss, animation)
        repeat(3) { screens += Screen(dismiss, result) }
        screens += Screen(null, menu, selected = 5, levels = mapOf(5 to 3))

        val exit = runToExit(state)
        assertEquals(ExitReason.Done, exit.reason)
        assertEquals(3, exit.summaries[4].endLevel)
        assertEquals(SkillResult.TargetReached, exit.summaries[4].result)
        assertEquals(listOf(2, 2, 4), dismissFrames.zipWithNext { a, b -> b - a })
        with(api) {
            verify(exactly = 1) { enhance.click() }
            verify(exactly = 1) { decide.click() }
        }
    }

    private fun checkDismissRetries(markers: Set<Images>, taps: Int) {
        confirmFirstUpgrade()
        repeat(taps) { screens += Screen(dismiss, markers) }
        screens += Screen(null, markers)
        assertEquals(ExitReason.NoProgress, runToExit().reason)
        assertEquals(taps, dismissFrames.size)
        assertTrue(dismissFrames.zipWithNext().all { (a, b) -> b - a >= 2 })
    }

    @Test
    fun retriesAStuckAnimationOnlyOnce() = checkDismissRetries(animation, 2)

    @Test
    fun backsOffOnAStuckResultAndStopsAtTheOriginalTimeout() {
        checkDismissRetries(result, 8)
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 14), dismissFrames.zipWithNext { a, b -> b - a })
    }

    private fun checkResultRetryStopsOn(visible: Set<Images>) {
        confirmFirstUpgrade()
        repeat(2) { screens += Screen(dismiss, result) }
        screens += Screen(null, visible)
        assertEquals(ExitReason.NoProgress, runToExit().reason)
        assertEquals(2, dismissFrames.size)
    }

    @Test
    fun neverRetriesOverADialog() = checkResultRetryStopsOn(dialog + result)

    @Test
    fun requiresTheResultTitleAgainForEveryRetry() = checkResultRetryStopsOn(result - Images.AppendSkillResult)

    @Test
    fun neverSkipsAnAnimationAfterSeeingTheResult() = checkResultRetryStopsOn(animation)

    @Test
    fun doesNotDismissAnAnimationBeforeConfirming() = rejectDialog(animation)

    @Test
    fun doesNotDismissAResultBeforeConfirming() = rejectDialog(result)

    private fun expectNoTapAfterConfirmation(visible: Set<Images>) {
        confirmFirstUpgrade()
        screens += Screen(null, visible)
        assertEquals(ExitReason.NoProgress, runToExit().reason)
    }

    @Test
    fun doesNotConfirmALingeringDialogTwice() = expectNoTapAfterConfirmation(dialog + result)

    @Test
    fun doesNotRequestAnotherUpgradeWhileOldLevelIsVisible() = expectNoTapAfterConfirmation(menu)

    @Test
    fun doesNotDismissAnUnknownScreen() = expectNoTapAfterConfirmation(emptySet())

    @Test
    fun doesNotDismissAGenericTouchPrompt() = expectNoTapAfterConfirmation(setOf(Images.TouchScreen))

    @Test
    fun doesNotDismissAnAnimationWithoutAtk() = expectNoTapAfterConfirmation(animation - Images.AppendSkillAnimationAtk)

    @Test
    fun doesNotDismissAnAnimationWithoutHp() = expectNoTapAfterConfirmation(animation - Images.AppendSkillAnimationHp)

    @Test
    fun doesNotDismissTheResultTitleAlone() = expectNoTapAfterConfirmation(setOf(Images.AppendSkillResult))

    @Test
    fun doesNotDismissTheArrowAndTouchPromptWithoutTheResultTitle() =
        expectNoTapAfterConfirmation(setOf(Images.AppendSkillResultArrow, Images.TouchScreen))
}
