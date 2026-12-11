package org.vera20k

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IronHarborHudCommandsTest {
    @Test
    fun everyDefaultButtonWithoutAKeyboardKeyHasAVeraCommand() {
        val unmapped = TouchHudSettings.buttons
            .filter { it.defaultKeyCode == 0 && it.groupNumber == null }
            .filterNot { it.id == TouchHudSettings.SET_ONE || it.id == TouchHudSettings.SET_TWO }
            .filter { IronHarborHudCommands.direct(it.id) == null }
        assertEquals(emptyList<String>(), unmapped.map { it.id })
    }

    @Test
    fun directButtonsUseTheVeraTouchCommandProtocol() {
        val expected = mapOf(
            "STOP" to "order",
            "GUARD" to "order",
            "DEPLOY" to "order",
            "SCATTER" to "order",
            "FIRE" to "order",
            "ATTACK" to "order",
            "HOME" to "base",
            "EVENT" to "event",
            "FOLLOW" to "order",
            "MORE" to "menu",
            "BOX" to "combat",
            "BRIEF" to "briefing",
            "PSI" to "superMatch",
            "REVEAL" to "superMatch",
            "DOMINATOR" to "superMatch",
            "MUTATOR" to "superMatch",
            "BUILD" to "confirm",
        )
        expected.forEach { (button, command) ->
            val encoded = IronHarborHudCommands.direct(button)
            assertNotNull(button, encoded)
            assertTrue(button, encoded!!.contains("\"c\":\"$command\""))
        }
    }
}
