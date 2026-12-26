package io.github.fate_grand_automata.scripts.entrypoints

import io.github.fate_grand_automata.scripts.IFgoAutomataApi
import io.github.fate_grand_automata.scripts.Images
import io.github.fate_grand_automata.scripts.enums.GameServer
import io.github.fate_grand_automata.scripts.models.ServantLevelState
import io.github.fate_grand_automata.scripts.modules.ConnectionRetry
import io.github.fate_grand_automata.scripts.modules.EnhancementScreen
import io.github.fate_grand_automata.scripts.modules.ServantLevel
import io.github.fate_grand_automata.scripts.modules.ServantLevelReader
import io.github.lib_automata.EntryPoint
import io.github.lib_automata.ExitManager
import io.github.lib_automata.Highlighter
import io.github.lib_automata.ScriptAbortException
import io.github.lib_automata.dagger.ScriptScope
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/*
 * The greyed out auto select button is a dimmed copy of the enabled one, and template matching
 * normalizes brightness away, so each state scores around 0.82 against the other one's image.
 * At the default similarity either image matches either state.
 */
private const val AUTO_SELECT_SIMILARITY = 0.85

@ScriptScope
class AutoServantLevel @Inject constructor(
    private val connectionRetry: ConnectionRetry,
    private val enhancementScreen: EnhancementScreen,
    private val levelReader: ServantLevelReader,
    state: ServantLevelState,
    exitManager: ExitManager,
    api: IFgoAutomataApi,
) : EntryPoint(exitManager),
    IFgoAutomataApi by api {

    /**
     * This is the reason why the script exited.
     */
    sealed class ExitReason {
        /**
         * The script exited because it has no servants selected.
         */

        data object NoServantSelected : ExitReason()

        /**
         * The script exited because it ran out of embers or QP.
         * Just combine the two reasons into one to save logic.
         */

        data object NoEmbersOrQPLeft : ExitReason()

        /**
         * The script exited because the user aborted the script.
         */
        data object Abort : ExitReason()

        /**
         * The script exited because it encountered an unexpected exception.
         */

        class Unexpected(val exception: Exception) : ExitReason()

        /**
         * The script exited because it reached the max level.
         */

        data object MaxLevelAchieved : ExitReason()

        data class TargetReached(val target: Int) : ExitReason()
        data class TargetBelowCap(val target: Int, val cap: Int) : ExitReason()
        data object LevelUnreadable : ExitReason()

        /**
         * The script exited because it was redirected to the ascension menu.
         * While the user enabled the option to perform ascension, it was unable to do so.
         */

        data object UnableToPerformAscension : ExitReason()

        /**
         * The script exited because Palingenesis could not be performed safely.
         */
        data object UnableToPerformGrail : ExitReason()
    }

    class ServantUpgradeException(val reason: ExitReason) : Exception()

    class ExitException(val reason: ExitReason) : Exception()

    override fun script(): Nothing {
        try {
            loop()
        } catch (e: ServantUpgradeException) {
            throw ExitException(e.reason)
        } catch (e: ScriptAbortException) {
            throw ExitException(ExitReason.Abort)
        } catch (e: Exception) {
            val reason = ExitReason.Unexpected(e)
            throw ExitException(reason = reason)
        }
    }

    // This limits the close dialog that appears on 3rd ascension.
    private var isInAscension = false

    /**
     * On the servers with the reworked enhancement screen, the ember selection dialog can auto
     * fill the embers, which makes the enhancement faster. This tracks whether that toggle is
     * currently ON.
     */
    private var stateAutoFill = false

    /**
     * On the servers with the reworked enhancement screen, leveling up a servant refunds the
     * extra embers/QP that went unused, which shows another prompt on top of the one for
     * running out of embers/QP.
     */
    private var isRefundWindowClicked = false

    // Only CN offers per-run targets. Other servers keep their existing checkbox behavior.
    private val isCn = prefs.gameServer == GameServer.Cn
    private val targetLevel = state.targetLevel.takeIf { isCn }
    private val shouldPerformGrail = if (isCn) targetLevel != null else prefs.servant.shouldPerformGrail
    private var verifiedLevel: ServantLevel? = null

    /**
     * Whether the server's enhancement screen has the auto fill toggle. On those servers an
     * enhancement is followed by the ember/QP refund prompt.
     */
    private val hasAutoFillEnhancement
        get() = when (prefs.gameServer) {
            is GameServer.Tw -> false
            else -> true
        }

    private fun loop(): Nothing {
        if (enhancementScreen.isNothingSelected()) {
            throw ServantUpgradeException(ExitReason.NoServantSelected)
        }

        // Check before any existing ember prompt can be accepted. Ascension has no level pair.
        if (targetLevel != null && !isInAscensionMenu()) {
            verifyLevel()
        }

        val screens: Map<() -> Boolean, () -> Unit> = mapOf(
            { connectionRetry.needsToRetry() } to { connectionRetry.retry() },
            { isMaxLevel() } to { checkMaxLevelRedirectOrExit() },
            // Only performGrail may operate on this screen after verifying the level.
            { isInGrailMenu() } to { throw ServantUpgradeException(ExitReason.UnableToPerformGrail) },
            { isAutoSelectMinimumEmberForLowQP() } to { performMinimumEmberForLowQPEnhancement() },
            { isEmberSelectionDialogVisible() } to { performEnhancement() },
            { enhancementScreen.isTemporaryServantWarning() } to { locations.tempServantEnhancementLocation.click() },
            { isEmptyEmberOrQPDialogVisible() } to {
                handlePromptDialog()
            },
            { isFinalConfirmDialogVisible() } to { confirmEnhancement() },
            { isAutoSelectVisible() } to { performAutoSelect() },
            { isAutoSelectOff() } to {
                verifyLevel(requireMax = true)
                throw ServantUpgradeException(ExitReason.MaxLevelAchieved)
            },
            { isInAscensionMenu() } to { handlePerformedAscension() },
        )

        while (true) {
            val actor = useSameSnapIn {
                screens
                    .asSequence()
                    .filter { (validator, _) -> validator() }
                    .map { (_, actor) -> actor }
                    .firstOrNull()
            } ?: ::skipAnimation
            actor.invoke()

            0.5.seconds.wait()
        }
    }

    private fun skipAnimation() = locations.enhancementSkipRapidClick.click(5)

    /** A newly unlocked cap equal to the target still needs embers until the actual level reaches it. */
    private fun verifyLevel(
        expectedCap: Int? = verifiedLevel?.cap,
        expectedCurrent: Int? = null,
        requireMax: Boolean = false,
    ): ServantLevel? {
        val target = targetLevel ?: return null
        val previous = verifiedLevel
        val level = levelReader.read {
            // A cap above target only stops the run. Never act on an impossible pair, even at startup.
            (it.cap > target || it.hasPlausibleGrailProgress) &&
                (previous == null || it.current >= previous.current) &&
                (expectedCap == null || it.cap == expectedCap) &&
                (expectedCurrent == null || it.current == expectedCurrent) &&
                (!requireMax || it.current == it.cap)
        } ?: throw ServantUpgradeException(ExitReason.LevelUnreadable)
        if (level.current >= target) {
            throw ServantUpgradeException(ExitReason.TargetReached(target))
        }
        if (level.cap > target) {
            throw ServantUpgradeException(ExitReason.TargetBelowCap(target, level.cap))
        }
        verifiedLevel = level
        return level
    }

    /**
     * At max level, redirect to an available ascension or grail menu only when the
     * corresponding operation is enabled. Otherwise, stop the script.
     */
    private fun checkMaxLevelRedirectOrExit() {
        // reset of isRefundWindowClicked state
        isRefundWindowClicked = false

        if (prefs.platformPrefs.debugMode) {
            // wait for debug rectangles to disappear
            (Highlighter.DEFAULT_DURATION + 0.1.seconds).wait()
        }
        val level = verifyLevel(requireMax = true)
        var ascensionRedirect = false
        var grailRedirect = false
        useSameSnapIn {
            ascensionRedirect = prefs.servant.shouldPerformAscension && isRedirectAscensionVisible()
            grailRedirect = shouldPerformGrail && isRedirectGrailVisible()
        }
        when {
            ascensionRedirect -> {
                while (true) {
                    locations.servant.servantRedirectCheckRegion(prefs.gameServer).click()
                    val isVisible = waitUntilAscensionVisible()
                    if (isVisible) {
                        break
                    }
                }
            }

            grailRedirect -> performGrail(level)

            else -> {
                throw ServantUpgradeException(ExitReason.MaxLevelAchieved)
            }
        }
    }

    /** Keep the whole operation out of the normal loop, whose OK buttons overlap the Grail dialog. */
    private fun performGrail(level: ServantLevel?) {
        val nextCap = level?.nextGrailCap
        if (targetLevel != null && (nextCap == null || nextCap > targetLevel)) {
            throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
        }

        openGrailMenu()
        confirmGrailOnce()
        waitForGrailResult()
        handleCompletedGrail()
        // A Grail raises the cap only. The next enhancement raises the actual level.
        verifyLevel(expectedCap = nextCap, expectedCurrent = level?.current)
    }

    private fun openGrailMenu() {
        repeat(3) {
            locations.servant.servantRedirectCheckRegion(prefs.gameServer).click()
            if (waitUntilGrailVisible()) {
                0.5.seconds.wait()
                return
            }
        }
        throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
    }

    /**
     * This function will handle the ascension.
     * if isReturnToLevel() is true, it try to return to the enhancement menu.
     * otherwise it will perform the ascension.
     *
     * @see isReturnToLevel
     */
    private fun handlePerformedAscension() {
        if (isReturnToLevel()) {
            isInAscension = false
            handleReturnToEnhancementMenu()
            return
        }
        isInAscension = true

        if (!clickEnhanceUntilConfirmed(attempts = 5)) {
            throw ServantUpgradeException(ExitReason.UnableToPerformAscension)
        }
    }

    private fun confirmGrailOnce() {
        val confirmationPatterns = enhancementScreen.okButtonPatterns
            .associateWith { locations.servant.grailConfirmationDialogRegion }

        repeat(3) { attempt ->
            if (!isInGrailMenu()) throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
            locations.enhancementClick.click()

            if (confirmationPatterns.exists(
                    timeout = 3.seconds,
                    similarity = GRAIL_CONFIRMATION_SIMILARITY,
                )
            ) {
                0.5.seconds.wait()
                if (!isGrailConfirmationDialogVisible()) {
                    throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
                }
                locations.servant.grailConfirmationDialogRegion.click()
                1.seconds.wait()
                return
            }

            if (attempt < 2) {
                0.5.seconds.wait()
            }
        }

        throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
    }

    private fun waitForGrailResult() {
        // A slow connection can leave the same confirmation on screen. Never confirm it twice.
        repeat(20) {
            0.5.seconds.wait()
            val action = useSameSnapIn {
                when {
                    connectionRetry.needsToRetry() -> connectionRetry::retry
                    isGrailConfirmationDialogVisible() -> ({})
                    isInGrailMenu() -> null
                    else -> ::skipAnimation
                }
            } ?: return
            action()
        }
        throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
    }

    /**
     * This function handles the Palingenesis result screen.
     *
     * The result screen offers a button that goes straight back to the ember selection
     * screen, which is where the enhancement loop has to resume. Fall back to the plain
     * "return to enhancement" button in the top-left corner if that one doesn't work.
     */
    private fun handleCompletedGrail() {
        repeat(3) {
            locations.servant.returnToEnhancementFromGrailLocation.click()
            if (waitUntilServantMenuVisible()) {
                return
            }

            locations.servant.returnToServantMenuFromGrailLocation.click()
            if (waitUntilServantMenuVisible()) {
                return
            }

            locations.enhancementSkipRapidClick.click(5)
        }

        throw ServantUpgradeException(ExitReason.UnableToPerformGrail)
    }

    /**
     * This function will check if the script is in the ascension menu.
     */
    private fun isInAscensionMenu() = images[Images.ServantAscensionBanner] in
        locations.enhancementBannerRegion

    private fun isInGrailMenu() = images[Images.ServantGrailBanner] in
        locations.enhancementBannerRegion

    /**
     * This function will handle the return to enhancement menu.
     * It will also wait until the servant menu is visible to ensure that the script is in the right menu.
     *
     * @see waitUntilServantMenuVisible
     */
    private fun handleReturnToEnhancementMenu() {
        locations.servant.returnToServantMenuFromAscensionLocation.click()
        0.5.seconds.wait()
        waitUntilServantMenuVisible()
        verifyLevel(expectedCap = null)
    }

    /**
     * Opens the ember auto select dialog, or, when auto fill already selected the embers,
     * taps the enhancement button and exits if no confirmation dialog shows up.
     *
     * @see isAutoSelectVisible
     */
    private fun performAutoSelect() {
        if (verifiedLevel == null) verifyLevel()
        if (!stateAutoFill) {
            locations.servant.servantAutoSelectRegion.click()
            return
        }

        if (!clickEnhanceUntilConfirmed(attempts = 3, pauseBetweenAttempts = true)) {
            throw ServantUpgradeException(ExitReason.NoEmbersOrQPLeft)
        }
    }

    /**
     * This function will attempt to enable the auto fill feature if it is available.
     * It checks if the feature is already ON, and if not, it tries to click the toggle.
     *
     * @see stateAutoFill
     */
    private fun tryEnableAutoFill() {
        if (!hasAutoFillEnhancement) return

        stateAutoFill = images[Images.StateON] in locations.servant.autoFillStateRegion

        run retry@{
            repeat(2) {
                if (stateAutoFill) return@retry
                locations.servant.autoFillStateRegion.click()
                0.5.seconds.wait()
                stateAutoFill = images[Images.StateON] in locations.servant.autoFillStateRegion
            }
        }
    }

    /**
     * This function will perform the enhancement.
     * This is the function that will be called when the ember selection dialog is visible.
     *
     * If the "isEmptyEmberOrQPDialogVisible" is true after the initial click.
     * It won't be able to detect it immediately as the enhancement click is still needed to be clicked.
     *
     * @see isEmberSelectionDialogVisible
     * @see isEmptyEmberOrQPDialogVisible
     */
    private fun performEnhancement() {
        tryEnableAutoFill()
        locations.servant.emberConfirmationDialogRegion.click()
        1.seconds.wait()
        locations.enhancementClick.click()
        0.5.seconds.wait()
    }

    /**
     * This function will confirm the enhancement.
     * This is the function that will be called when the final confirmation dialog is visible.
     *
     * @see isFinalConfirmDialogVisible
     */
    private fun confirmEnhancement() {
        locations.servant.finalConfirmRegion.click()
        1.0.seconds.wait()
    }

    /**
     * This function will perform the minimum ember for low QP enhancement.
     * This happens if you got low qp and the script will try to use the minimum ember to enhance.
     */
    private fun performMinimumEmberForLowQPEnhancement() {
        locations.servant.autoSelectMinEmberLowQPLocation.click()
        1.0.seconds.wait()
        locations.enhancementClick.click()
        0.5.seconds.wait()
    }

    /**
     * This function will check if the auto select is visible to start the selection of embers.
     */
    private fun isAutoSelectVisible() = locations.servant.servantAutoSelectRegion.exists(
        images[Images.ServantAutoSelect],
        similarity = AUTO_SELECT_SIMILARITY,
    )

    /**
     * This function will check if the ember selection dialog is visible.
     */
    private fun isEmberSelectionDialogVisible(): Boolean {
        val pattern = when (prefs.gameServer) {
            is GameServer.Jp, is GameServer.Kr, is GameServer.Cn -> images[Images.Execute]
            else -> images[Images.Ok]
        }
        return pattern in locations.servant.emberConfirmationDialogRegion
    }

    /**
     * This function will check if the empty ember or QP dialog is visible.
     */
    private fun isEmptyEmberOrQPDialogVisible() = images[Images.Close] in locations.servant.emptyEmberOrQPDialogRegion

    /**
     * This function will handle the prompt dialog.
     *
     * If the script is in the ascension menu, it will close the prompt dialog and return.
     * @see isInAscensionMenu
     */
    private fun handlePromptDialog() {
        if (isInAscension) {
            locations.servant.emptyEmberOrQPDialogRegion.click()
            return
        }
        /* On the servers with the refund prompt, the first prompt is the refund one, so it gets
           dismissed. Only the next prompt means there are no embers or QP left. */
        val isRefundAvailable = hasAutoFillEnhancement && !isRefundWindowClicked
        if (isRefundAvailable) {
            isRefundWindowClicked = true
            locations.servant.emptyEmberOrQPDialogRegion.click()
            0.5.seconds.wait()
        } else {
            throw ServantUpgradeException(ExitReason.NoEmbersOrQPLeft)
        }
    }

    /**
     * This function will check if the final confirmation dialog is visible.
     * After clicking the button, it would then perform the enhancement.
     */
    private fun isFinalConfirmDialogVisible() = enhancementScreen.isOkButtonIn(locations.servant.finalConfirmRegion)

    private fun isGrailConfirmationDialogVisible() = enhancementScreen.okButtonPatterns.any {
        locations.servant.grailConfirmationDialogRegion.exists(
            it,
            similarity = GRAIL_CONFIRMATION_SIMILARITY,
        )
    }

    /**
     * This function will check if the servant is max level.
     * This is added instead of having the script to check for grail menu and ascension menu
     * to save time and computation.
     *
     * @see isRedirectAscensionVisible
     * @see isRedirectGrailVisible
     */
    private fun isMaxLevel() = images[Images.ServantMaxLevel] in locations.servant.servantMaxLevelRegion

    /**
     * This function will check if the servant can auto select the minimum ember for low QP.
     */
    private fun isAutoSelectMinimumEmberForLowQP() =
        enhancementScreen.isOkButtonIn(locations.servant.autoSelectMinEmberLowQPRegion)

    /**
     * This function is for the temporary servants as they cannot do palingenesis and
     * thus needed another way to check if they are max level at FA.
     */
    private fun isAutoSelectOff() = locations.servant.servantAutoSelectRegion.exists(
        images[Images.ServantAutoSelectOff],
        similarity = AUTO_SELECT_SIMILARITY,
    )

    /**
     * This function will check if the servant can redirect to the grail menu.
     */
    private fun isRedirectGrailVisible() = images[Images.ServantGrailRedirectFromMenu] in
        locations.servant.servantRedirectCheckRegion(prefs.gameServer)

    /**
     * This function will check if the servant can redirect to the ascension menu.
     */
    private fun isRedirectAscensionVisible() = images[Images.ServantAscensionRedirectFromMenu] in
        locations.servant.servantRedirectCheckRegion(prefs.gameServer)

    /**
     * This function will wait until the grail menu is visible.
     */
    private fun waitUntilGrailVisible() = locations.enhancementBannerRegion.exists(
        images[Images.ServantGrailBanner],
        similarity = 0.7,
        timeout = 5.seconds,
    )

    /**
     * This function will wait until the ascension menu is visible.
     */
    private fun waitUntilAscensionVisible() = locations.enhancementBannerRegion.exists(
        images[Images.ServantAscensionBanner],
        similarity = 0.7,
        timeout = 5.seconds,
    )

    /**
     * This function will check if the servant menu is visible.
     * This is used to ensure that the script is in the right menu.
     * and it delays the script to save computation for checking in the loop.
     */
    private fun waitUntilServantMenuVisible() = locations.servant.servantAutoSelectRegion.exists(
        images[Images.ServantAutoSelect],
        similarity = 0.7,
        timeout = 5.seconds,
    )

    /**
     * This function will only run if the script is in the ascension menu.
     * This will check if the script would return to the enhancement menu.
     */
    private fun isReturnToLevel() = images[Images.ServantAscensionReturnToLevel] in
        locations.servant.ascensionReturnToLevelRegion

    /**
     * Waits for either dialog that a click on the enhancement button can bring up: the final
     * confirmation, or the extra one temporary servants get.
     */
    private fun waitForEnhancementConfirmation(): Boolean {
        val dialogs = enhancementScreen.okButtonPatterns
            .associateWith { locations.servant.finalConfirmRegion } +
            mapOf(images[Images.Execute] to locations.tempServantEnhancementRegion)

        return dialogs.exists(timeout = 3.seconds)
    }

    /**
     * Clicks the enhancement button until one of its confirmation dialogs shows up. A single
     * click isn't enough because the game ignores taps for a moment after screen transitions.
     *
     * @return false if no confirmation dialog appeared after [attempts] clicks
     */
    private fun clickEnhanceUntilConfirmed(attempts: Int, pauseBetweenAttempts: Boolean = false): Boolean {
        repeat(attempts) { attempt ->
            locations.enhancementClick.click()
            if (waitForEnhancementConfirmation()) {
                return true
            }
            val needsConnectionRetry = connectionRetry.needsToRetry()
            if (needsConnectionRetry) {
                connectionRetry.retry()
            }
            if (needsConnectionRetry || (pauseBetweenAttempts && attempt < attempts - 1)) {
                0.5.seconds.wait()
            }
        }
        return false
    }

    private companion object {
        const val GRAIL_CONFIRMATION_SIMILARITY = 0.65
    }
}
