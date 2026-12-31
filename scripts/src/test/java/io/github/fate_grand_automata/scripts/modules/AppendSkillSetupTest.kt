package io.github.fate_grand_automata.scripts.modules

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.Images
import io.github.fate_grand_automata.scripts.entrypoints.AutoDetect
import io.github.fate_grand_automata.scripts.enums.GameServer
import io.github.fate_grand_automata.scripts.enums.ScriptModeEnum
import io.github.fate_grand_automata.scripts.models.SkillUpgradeState
import io.github.lib_automata.Pattern
import io.github.lib_automata.Region
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppendSkillSetupTest {
    private val api = mockk<IFgoAutomataApi>(relaxed = true)
    private val append = api.locations.skill.append
    private val state = SkillUpgradeState()
    private val screen = EnhancementScreen(api)
    private val reader = mockk<SkillLevelReader>()
    private val setup = AutoSkillSetup(api, screen, reader, state)
    private val detector = AutoDetect(api, setup, screen)

    init {
        every { api.prefs.gameServer } returns GameServer.Cn
        every { append.slots } returns 1..5
        every { api.useSameSnapIn(any<() -> Any?>()) } answers { firstArg<() -> Any?>().invoke() }
        with(api) {
            val title = images[Images.AppendSkillTitle]
            val menu = images[Images.AppendSkillMenu]
            every { title in append.title } returns true
            every { menu in append.menu } returns true
        }
        every { reader.readAppend(any()) } answers {
            if (firstArg<Int>() in listOf(1, 3)) SkillLevel.Locked else SkillLevel.Known(1)
        }
    }

    @Test
    fun recognizesFiveSlotsWithoutRenumberingTheUnlockedOnes() {
        assertEquals(ScriptModeEnum.Skill, detector.get())
        assertTrue(state.isAppend)
        assertEquals(
            listOf(SkillLevel.Locked, SkillLevel.Known(1), SkillLevel.Locked, SkillLevel.Known(1), SkillLevel.Known(1)),
            state.currentLevels,
        )
        assertEquals(listOf(0, 10, 0, 10, 10), state.initialTargets())
        assertEquals(listOf(0, 6, 0, 6, 6), state.initialTargets(6))
        for (slot in 1..5) verify(exactly = 2) { reader.readAppend(slot) }
    }

    @Test
    fun skipsOnlyTheUnstableSlotAndDoesNotLowerAnExistingLevel() {
        every { reader.readAppend(2) } returnsMany listOf(1, 2, 1, 2).map { SkillLevel.Known(it) }
        every { reader.readAppend(4) } returnsMany listOf(SkillLevel.Unreadable, SkillLevel.Known(8))
        every { reader.readAppend(5) } returns SkillLevel.Known(10)
        detector.get()
        assertEquals(SkillLevel.Unreadable, state.currentLevels[1])
        assertEquals(listOf(0, 0, 0, 8, 10), state.initialTargets(6))
        assertEquals(listOf(0, 0, 0, 9, 10), state.initialTargets(9))
        verify(exactly = 4) { reader.readAppend(2) }
    }

    @Test
    fun cannotStartFromAnOpenConfirmationDialog() {
        with(api) {
            every { any<Collection<Pattern>>() in append.decide } returns true
        }
        assertEquals(ScriptModeEnum.Skill, detector.get())
        assertTrue(state.isAppend)
        assertEquals(List(5) { SkillLevel.Unreadable }, state.currentLevels)
        assertEquals(List(5) { 0 }, state.initialTargets())
        verify(exactly = 0) { reader.readAppend(any()) }
    }

    @Test
    fun requiresASelectedServantBeforeReadingLevels() {
        with(api) {
            val empty = images[Images.EmptyEnhance]
            every { empty in locations.emptyEnhanceRegion } returns true
        }
        detector.get()
        assertTrue(state.isNothingSelected)
        assertTrue(state.initialTargets().isEmpty())
        verify(exactly = 0) { reader.readAppend(any()) }
    }

    @Test
    fun doesNotLoadCnAssetsOnOtherServers() {
        every { api.prefs.gameServer } returns GameServer.Tw
        val other = mockk<IFgoAutomataApi>()
        every { other.prefs } returns api.prefs
        assertFalse(EnhancementScreen(other).isAppendSkillMenu())
        verify(exactly = 0) { other.images }
    }

    @Test
    fun normalSkillsStillDefaultToTheirThreeCurrentLevels() {
        every { reader.read(any()) } answers { SkillLevel.Known(firstArg<Int>() + 4) }
        setup.readSkillScreen(isAppend = false)
        assertFalse(state.isAppend)
        assertEquals(listOf(5, 6, 7), state.initialTargets())
        assertEquals(listOf(6, 6, 7), state.initialTargets(6))
        verify(exactly = 0) { reader.readAppend(any()) }
    }

    @Test
    fun blankOcrIsNotALockAndNarrowCropCanRecoverAnObscuredLevel() {
        val realReader = SkillLevelReader(api)
        val wide = mockk<Region>()
        val narrow = mockk<Region>()
        every { append.level(4) } returns wide
        every { append.narrowLevel(4) } returns narrow
        with(api) {
            every { wide.detectText(outlinedText = true, upscale = true) } returns ""
            every { narrow.detectText(outlinedText = true, upscale = true) } returnsMany listOf("", "1/10")
        }
        assertEquals(SkillLevel.Unreadable, realReader.readAppend(4))
        assertEquals(SkillLevel.Known(1), realReader.readAppend(4))
    }

    @Test
    fun recognizesDialogLabelsFromTheCnEmulatorWithoutJoiningRepeatedLines() {
        val labels = listOf("等级\n1", "等级2", "等级、 3", "等级\n4", "等级: 5", "等级 6", "等级\n7", "等级\n8\n8")
        labels.forEachIndexed { index, text -> assertEquals(index + 1, parseAppendDialogLevel(text), text) }
        for (level in 1..10) {
            assertEquals(level, parseAppendDialogLevel("$level"))
            assertEquals(level, parseAppendDialogLevel("等级 $level\r\n$level"))
        }
    }

    @Test
    fun readsTheLevelWhenMlKitReturnsTheCnLabelLast() {
        assertEquals(5, parseAppendDialogLevel("5\n等级、"))
        for (level in 1..10) {
            assertEquals(level, parseAppendDialogLevel("$level\n等级"))
            assertEquals(level, parseAppendDialogLevel("$level\r\n$level\r\n等级："))
        }
    }

    @Test
    fun rejectsConflictingOrOutOfRangeDialogLevels() {
        listOf(
            "", "等级", "等级0", "等级11", "等级88", "1010", "等级 8 8", "等级\n8\n9", "9\n10",
            "等级\n8\n8\n8", "等级7/10", "7→8", "等级\n1\n0", "等级08", "等级8x",
            "55\n等级、", "4\n5\n等级", "5\n等级6", "等级5\n等级", "5\n等级、\n6", "5\n其他",
        ).forEach { assertNull(parseAppendDialogLevel(it), it) }
    }

    @Test
    fun fallsBackWhenRawOcrMissesTheDialogDigit() {
        val region = append.nextLevel
        with(api) {
            every { region.detectRawText(upscale = true) } returns "等级"
            every { region.detectText(upscale = true) } returns "等级\n10"
        }
        assertEquals(10, SkillLevelReader(api).readAppendDialogLevel(region))
    }

    @Test
    fun requiresOneCompleteLevelLabelWithAnExplicitMaximum() {
        for (level in 1..10) assertEquals(SkillLevel.Known(level), parseAppendSkillLevel("$level/10"))
        assertEquals(SkillLevel.Known(1), parseAppendSkillLevel(" 1 ／ 1O\n"))
        assertEquals(SkillLevel.Known(10), parseAppendSkillLevel("1o/10"))
        listOf("", "0/10", "11/10", "01/10", "4/1", "1/9", "410", "4/10 1/10", "x1/10", "4/10x")
            .forEach { assertNull(parseAppendSkillLevel(it), it) }
    }
}
