package io.github.fate_grand_automata.scripts.entrypoints

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.Images
import io.github.fate_grand_automata.scripts.entrypoints.AutoServantLevel.ExitReason
import io.github.fate_grand_automata.scripts.enums.GameServer
import io.github.fate_grand_automata.scripts.models.ServantLevelState
import io.github.fate_grand_automata.scripts.modules.ConnectionRetry
import io.github.fate_grand_automata.scripts.modules.EnhancementScreen
import io.github.fate_grand_automata.scripts.modules.ServantLevelReader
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

class AutoServantLevelTest {
    private val api = mockk<IFgoAutomataApi>(relaxed = true)
    private val servant = api.locations.servant
    private val redirect get() = servant.servantRedirectCheckRegion(api.prefs.gameServer)
    private val enhance = api.locations.enhancementClick
    private val grailOk = servant.grailConfirmationDialogRegion
    private val levelRegion = servant.servantLevelRegion

    // Advance only on the expected tap. An extra tap (especially a second Grail) fails the test.
    private class Screen(val tap: Any?, val level: String, vararg val visible: Images)

    private val screens = ArrayDeque<Screen>()
    private val ocrResults = ArrayDeque<String>()
    private val screen get() = screens.first()
    private var reads = 0
    private var snapshots = 0

    init {
        every { api.prefs.gameServer } returns GameServer.Cn
        every { api.useSameSnapIn(any<() -> Any?>()) } answers {
            assertTrue(++snapshots < 80, "Script did not exit")
            firstArg<() -> Any?>().invoke()
        }
        with(api) {
            every { any<Region>().contains(any<Pattern>()) } answers { visible(secondArg()) }
            every { any<Region>().exists(any(), any(), any()) } answers { visible(secondArg()) }
            every { any<Region>().contains(any<Collection<Pattern>>()) } answers {
                firstArg<Region>() == servant.finalConfirmRegion && Images.Ok in screen.visible
            }
            every { any<Map<Pattern, Region>>().exists(any(), any(), any()) } answers {
                Images.Ok in screen.visible
            }
            every { levelRegion.detectDigits(upscale = true) } answers {
                reads++
                ocrResults.removeFirstOrNull() ?: screen.level
            }
            every { any<Region>().click(any()) } answers { tap(firstArg()) }
            every { any<Location>().click(any()) } answers { tap(firstArg()) }
        }
    }

    private fun visible(pattern: Pattern) = screen.visible.any { api.images[it] == pattern }

    private fun tap(control: Any) {
        assertEquals(screen.tap, control)
        screens.removeFirst()
    }

    private fun runToExit(target: Int?): ExitReason {
        val script = AutoServantLevel(
            ConnectionRetry(api),
            EnhancementScreen(api),
            ServantLevelReader(api),
            ServantLevelState().apply { targetLevel = target },
            ExitManager(),
            api,
        )
        val reason = assertFailsWith<AutoServantLevel.ExitException> { script.script() }.reason
        if (reason is ExitReason.Unexpected) throw reason.exception
        assertEquals(1, screens.size, "Missed taps on exit with $reason")
        return reason
    }

    private fun confirmGrailAt(level: Int) {
        screens += Screen(redirect, "$level/$level", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        screens += Screen(enhance, "", Images.ServantGrailBanner)
        screens += Screen(grailOk, "", Images.Ok)
    }

    private fun grailAt(level: Int) {
        confirmGrailAt(level)
        screens += Screen(servant.returnToEnhancementFromGrailLocation, "", Images.ServantGrailBanner)
    }

    private fun feedEmbers(level: String) {
        screens += Screen(servant.servantAutoSelectRegion, level, Images.ServantAutoSelect)
        screens += Screen(servant.emberConfirmationDialogRegion, "", Images.Execute, Images.StateON)
        screens += Screen(enhance, "")
        screens += Screen(servant.finalConfirmRegion, "", Images.Ok)
    }

    private fun feedWithAutoFill(level: String) {
        screens += Screen(enhance, level, Images.ServantAutoSelect)
        screens += Screen(servant.finalConfirmRegion, "", Images.Ok)
    }

    @Test
    fun reachesTargetAfterUnlockingItAndFeedingEmbers() {
        grailAt(98)
        feedEmbers("98/100")
        screens += Screen(null, "100/100", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.TargetReached(100), runToExit(100))
    }

    @Test
    fun canStopAtNinetyAfterTwoGrails() {
        grailAt(80)
        feedEmbers("80/85")
        grailAt(85)
        feedWithAutoFill("85/90")
        screens += Screen(null, "90/90", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.TargetReached(90), runToExit(90))
    }

    @Test
    fun restartAt96DoesNotLockInTheMisreadCapBeforeReaching98() {
        // BlueStacks read 86/96 twice at startup, then all four modes agreed on 98/98.
        // Simulate a correct fallback on the first screen, which used to go unqueried.
        with(api) {
            every { levelRegion.detectText(upscale = true) } answers {
                if (screen.level == "86/96") "96/98" else screen.level
            }
            every { levelRegion.detectText(outlinedText = true, upscale = true) } answers { screen.level }
            every { levelRegion.detectDigits(upscale = false) } answers { screen.level }
        }
        feedEmbers("86/96")
        feedWithAutoFill("97/98")
        grailAt(98)
        feedWithAutoFill("98/100")
        screens += Screen(null, "100/100", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.TargetReached(100), runToExit(100))
        with(api) {
            verify(exactly = 2) { levelRegion.detectText(upscale = true) }
        }
    }

    @Test
    fun consistentButImpossibleStartupReadsCannotSpendEmbers() {
        with(api) {
            every { levelRegion.detectText(outlinedText = any(), upscale = true) } returns "86/96"
            every { levelRegion.detectDigits(upscale = false) } returns "86/96"
        }
        screens += Screen(null, "86/96", Images.ServantAutoSelect)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
        assertEquals(4, reads)
    }

    @Test
    fun startupMisreadCannotBypassTheTargetBeforeAnExistingConfirmation() {
        with(api) {
            every { levelRegion.detectText(upscale = true) } returns "96/98"
        }
        screens += Screen(null, "86/96", Images.Ok)
        assertEquals(ExitReason.TargetReached(96), runToExit(96))
    }

    @Test
    fun aNaturalCapOf90StillAllowsMoreThanTwoLevelsOfEnhancement() {
        feedEmbers("80/90")
        screens += Screen(null, "90/90", Images.ServantMaxLevel)
        assertEquals(ExitReason.TargetReached(90), runToExit(90))
    }

    private fun replayGrailMisreadAt96() {
        // Primary OCR results recorded on BlueStacks before and after the 96 -> 98 unlock.
        ocrResults.addAll(
            listOf(
                "90/92", "90/92", "92/92", "92/92", "92/94", "92/94",
                "94/94", "94/94", "94/96", "94/96", "96/96", "96/96",
                "96/98", "86/96", "86/96", "86/96",
            ),
        )
        feedEmbers("90/92")
        grailAt(92)
        feedWithAutoFill("92/94")
        grailAt(94)
        feedWithAutoFill("94/96")
        grailAt(96)
    }

    @Test
    fun recoversFromPlausibleMisreadsAt96AndContinuesTo100() {
        replayGrailMisreadAt96()
        with(api) {
            every { levelRegion.detectText(upscale = true) } returnsMany
                listOf("86/96", "96 / 98", "96/98")
        }
        feedWithAutoFill("96/98")
        grailAt(98)
        feedWithAutoFill("98/100")
        screens += Screen(null, "100/100", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.TargetReached(100), runToExit(100))
        assertEquals(22, reads)
    }

    @Test
    fun stopsAfterOneCorrectFrameAt96IfAllFallbacksDisagree() {
        replayGrailMisreadAt96()
        with(api) {
            every { levelRegion.detectText(upscale = true) } returns "86/98"
            every { levelRegion.detectText(outlinedText = true, upscale = true) } returns "96/96"
        }
        screens += Screen(null, "86/96", Images.ServantAutoSelect)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
        assertEquals(16, reads)
    }

    @Test
    fun grailCannotRaiseTheCurrentLevelEvenIfTheNewCapIsCorrect() {
        grailAt(96)
        screens += Screen(null, "98/98", Images.ServantAutoSelect)
        assertEquals(ExitReason.LevelUnreadable, runToExit(98))
    }

    @Test
    fun triesOutlinedTextWhenNeitherEarlierReadMatchesTheGrailResult() {
        grailAt(96)
        with(api) {
            every { levelRegion.detectText(upscale = true) } returns "97/98"
            every { levelRegion.detectText(outlinedText = true, upscale = true) } returns "96／98"
        }
        feedEmbers("86/98")
        screens += Screen(null, "98/98", Images.ServantMaxLevel)
        assertEquals(ExitReason.TargetReached(98), runToExit(98))
        assertEquals(8, reads)
        with(api) {
            verify(exactly = 2) { levelRegion.detectText(outlinedText = true, upscale = true) }
            verify(exactly = 0) { levelRegion.detectDigits(upscale = false) }
        }
    }

    @Test
    fun retriesAtNativeScaleOnlyWhenTheEnlargedCropFails() {
        grailAt(96)
        with(api) {
            every { levelRegion.detectDigits(upscale = false) } returns "96/98"
        }
        feedEmbers("86/96")
        screens += Screen(null, "98/98", Images.ServantMaxLevel)
        assertEquals(ExitReason.TargetReached(98), runToExit(98))
        with(api) {
            verify(exactly = 2) { levelRegion.detectDigits(upscale = false) }
        }
    }

    @Test
    fun retriesWithAnotherOcrModeWhenTheMaxLevelMarkerDisagrees() {
        feedEmbers("94/96")
        screens += Screen(null, "95/96", Images.ServantMaxLevel)
        with(api) {
            every { levelRegion.detectText(upscale = true) } returns "96/96"
        }
        assertEquals(ExitReason.MaxLevelAchieved, runToExit(98))
        assertEquals(4, reads)
    }

    @Test
    fun twoOcrModesOnOneFrameCannotSubstituteForConsecutiveFrames() {
        grailAt(96)
        screens += Screen(null, "86/96", Images.ServantAutoSelect)
        with(api) {
            every { levelRegion.detectText(outlinedText = any(), upscale = true) } answers {
                if (reads == 5 || reads == 7) "96/98" else ""
            }
        }
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
        assertEquals(8, reads)
    }

    @Test
    fun unlockedTargetOnlyNeedsEmbersAndCanEndOnDisabledAutoSelect() {
        feedEmbers("119/120")
        screens += Screen(null, "120/120", Images.ServantAutoSelectOff)
        assertEquals(ExitReason.TargetReached(120), runToExit(120))
    }

    @Test
    fun alreadyAboveTargetStopsBeforeSelectingEmbers() {
        screens += Screen(null, "111/112", Images.ServantAutoSelect)
        assertEquals(ExitReason.TargetReached(100), runToExit(100))
    }

    @Test
    fun alreadyAtNinetyDoesNotOpenGrailMenu() {
        screens += Screen(null, "90/90", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.TargetReached(90), runToExit(90))
    }

    @Test
    fun higherUnlockedCapBlocksAutoFill() {
        screens += Screen(null, "99/102", Images.ServantAutoSelect)
        assertEquals(ExitReason.TargetBelowCap(100, 102), runToExit(100))
    }

    @Test
    fun existingConfirmationCannotBypassTheInitialCheck() {
        screens += Screen(null, "99/102", Images.Ok)
        assertEquals(ExitReason.TargetBelowCap(100, 102), runToExit(100))
    }

    @Test
    fun unreadableLevelStopsAfterThreeRetriesWithoutSpendingAnything() {
        screens += Screen(null, "9090", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
        assertEquals(4, reads)
    }

    @Test
    fun staleScreenAfterGrailCannotAuthorizeAnotherGrail() {
        grailAt(98)
        screens += Screen(null, "98/98", Images.ServantAutoSelect, Images.ServantMaxLevel)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
    }

    @Test
    fun lingeringDialogCannotConfirmTwiceOrFallThroughToNormalOk() {
        confirmGrailAt(98)
        screens += Screen(null, "", Images.Ok, Images.ServantGrailBanner)
        assertEquals(ExitReason.UnableToPerformGrail, runToExit(100))
    }

    @Test
    fun retriesTheConnectionWithoutRepeatingGrailConfirmation() {
        confirmGrailAt(98)
        screens += Screen(api.locations.retryRegion, "", Images.Retry, Images.Ok)
        screens += Screen(servant.returnToEnhancementFromGrailLocation, "", Images.ServantGrailBanner)
        feedEmbers("98/100")
        screens += Screen(null, "100/100", Images.ServantMaxLevel)
        assertEquals(ExitReason.TargetReached(100), runToExit(100))
    }

    @Test
    fun checksTheCapWhenReturningFromAscension() {
        screens += Screen(
            servant.returnToServantMenuFromAscensionLocation,
            "",
            Images.ServantAscensionBanner,
            Images.ServantAscensionReturnToLevel,
        )
        screens += Screen(null, "99/102", Images.ServantAutoSelect)
        assertEquals(ExitReason.TargetBelowCap(100, 102), runToExit(100))
        assertEquals(2, reads)
    }

    @Test
    fun ascensionCanUnlockANewCapButCannotLowerTheCurrentLevel() {
        every { api.prefs.servant.shouldPerformAscension } returns true
        screens += Screen(redirect, "60/60", Images.ServantMaxLevel, Images.ServantAscensionRedirectFromMenu)
        screens += Screen(
            servant.returnToServantMenuFromAscensionLocation,
            "",
            Images.ServantAscensionBanner,
            Images.ServantAscensionReturnToLevel,
        )
        screens += Screen(null, "50/70", Images.ServantAutoSelect)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
    }

    @Test
    fun maxLevelMarkerAloneCannotAuthorizeGrails() {
        screens += Screen(null, "97/98", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
    }

    @Test
    fun inconsistentOcrCannotAuthorizeGrails() {
        ocrResults.addAll(listOf("98/98", "100/100", "98/98", "100/100"))
        screens += Screen(null, "", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.LevelUnreadable, runToExit(100))
        assertEquals(4, reads)
    }

    @Test
    fun canRecoverOnTheLastRetryWithTwoMatchingFrames() {
        ocrResults.addAll(listOf("", "9090"))
        screens += Screen(null, "90/90", Images.ServantMaxLevel)
        assertEquals(ExitReason.TargetReached(90), runToExit(90))
        assertEquals(4, reads)
    }

    @Test
    fun readsFullWidthSlashWhenDigitFilteringRemovedIt() {
        with(api) {
            every { levelRegion.detectText(outlinedText = true, upscale = true) } returns "100／100"
        }
        screens += Screen(null, "100100", Images.ServantMaxLevel)
        assertEquals(ExitReason.TargetReached(100), runToExit(100))
        assertEquals(2, reads)
    }

    @Test
    fun disabledGrailsSkipOcrAndNeverRedirect() {
        every { api.prefs.servant.shouldPerformGrail } returns true
        screens += Screen(null, "", Images.ServantMaxLevel, Images.ServantGrailRedirectFromMenu)
        assertEquals(ExitReason.MaxLevelAchieved, runToExit(null))
        assertEquals(0, reads)
    }

    @Test
    fun otherServersKeepTheCheckboxWithoutLevelOcr() {
        every { api.prefs.gameServer } returns GameServer.Tw
        every { api.prefs.servant.shouldPerformGrail } returns true
        grailAt(98)
        screens += Screen(null, "", Images.ServantAutoSelect, Images.ServantMaxLevel)
        assertEquals(ExitReason.MaxLevelAchieved, runToExit(null))
        assertEquals(0, reads)
    }
}
