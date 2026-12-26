package io.github.fate_grand_automata.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StepperInputTest {
    @Test
    fun grailInputAcceptsExactlyTheSelectableLevels() {
        (85..125).forEach { level ->
            val expected = level.takeIf { it in 90..120 && it % 2 == 0 }
            assertEquals(expected, parseStepperInput(level.toString(), 90..120, 2))
        }
        listOf("", "1", "9", "99.5", "999999999999").forEach {
            assertNull(parseStepperInput(it, 90..120, 2))
        }
    }

    @Test
    fun regularSteppersStillClampTypedValues() {
        assertEquals(1, parseStepperInput("0", 1..10, 1))
        assertEquals(9, parseStepperInput("9", 1..10, 1))
        assertEquals(10, parseStepperInput("11", 1..10, 1))
    }
}
