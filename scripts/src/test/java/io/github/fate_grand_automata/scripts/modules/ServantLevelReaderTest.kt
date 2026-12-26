package io.github.fate_grand_automata.scripts.modules

import io.github.fate_grand_automata.scripts.models.ServantLevelState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServantLevelReaderTest {
    @Test
    fun onlyGrailCapsAbove90RequireThePreviousTwoLevelStep() {
        assertTrue(ServantLevel(80, 90).hasPlausibleGrailProgress)
        assertFalse(ServantLevel(86, 96).hasPlausibleGrailProgress)
        for (cap in 92..120 step 2) {
            assertFalse(ServantLevel(cap - 3, cap).hasPlausibleGrailProgress)
            for (current in cap - 2..cap) {
                assertTrue(ServantLevel(current, cap).hasPlausibleGrailProgress)
            }
        }
    }

    @Test
    fun readsBothNumbersIncludingIntermediateLevels() {
        assertEquals(ServantLevel(1, 50), parseServantLevel("1/50"))
        assertEquals(ServantLevel(98, 100), parseServantLevel(" 98 / 100\n"))
        assertEquals(ServantLevel(99, 100), parseServantLevel("99/100"))
        assertEquals(ServantLevel(111, 112), parseServantLevel("111/112"))
        assertEquals(ServantLevel(120, 120), parseServantLevel("120/120"))
    }

    @Test
    fun rejectsMissingAmbiguousOrImpossibleLevels() {
        listOf(
            "", "100", "9898", "98/", "/100", "98/98/100", "98/98 100/100", "98/98x",
            "0/90", "091/92", "101/100", "99/99", "1/10", "90/91", "120/122", "9O/90",
        ).forEach { text -> assertNull(parseServantLevel(text), text) }
    }

    @Test
    fun usesActualGrailStepsIncludingLowRarityServants() {
        val caps = listOf(60, 70, 75, 80, 85) + (90..120 step 2)
        caps.zipWithNext().forEach { (from, to) ->
            assertEquals(to, ServantLevel(from, from).nextGrailCap)
        }
        assertEquals(70, ServantLevel(65, 65).nextGrailCap)
        assertNull(ServantLevel(50, 50).nextGrailCap)
        assertNull(ServantLevel(98, 100).nextGrailCap)
        assertNull(ServantLevel(120, 120).nextGrailCap)
    }

    @Test
    fun eachRunStartsWithoutGrailsAndOnlyAcceptsSelectableTargets() {
        val state = ServantLevelState()
        assertEquals(100, ServantLevelState.DEFAULT_TARGET_LEVEL)
        (90..120 step 2).forEach { level -> state.targetLevel = level }
        assertEquals(120, state.targetLevel)
        listOf(0, 88, 91, 119, 122).forEach { level ->
            assertFailsWith<IllegalArgumentException> { state.targetLevel = level }
        }
        assertNull(ServantLevelState().targetLevel)
    }
}
