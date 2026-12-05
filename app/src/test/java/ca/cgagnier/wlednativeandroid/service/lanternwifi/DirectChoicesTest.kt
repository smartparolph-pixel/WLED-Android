package ca.cgagnier.wlednativeandroid.service.lanternwifi

import org.junit.Assert.assertEquals
import org.junit.Test

class DirectChoicesTest {
    private val amore = LanternWifiCredentials("Parol-20A8", "abc23456")
    private val other = LanternWifiCredentials("Parol-1880", "def23456")
    private val gone = LanternWifiCredentials("Parol-77FF", "ghk23456")

    @Test
    fun eachWifiShowsItsLanternNameSortedByName() {
        val choices = DirectChoices.of(
            wifis = mapOf("a0b1c2d320a8" to amore, "a0b1c2d31880" to other, "a0b1c2d377ff" to gone),
            names = mapOf("A0:B1:C2:D3:20:A8" to "Amore Parol", "a0b1c2d31880" to "Attic Parol"),
        )
        assertEquals(
            listOf(
                DirectChoice(amore, "Amore Parol"),
                DirectChoice(other, "Attic Parol"),
                DirectChoice(gone, null), // its lantern was removed from the app: WiFi name only
            ),
            choices,
        )
    }

    @Test
    fun aBlankNameFallsBackToTheWifiName() {
        assertEquals(listOf(DirectChoice(amore, null)), DirectChoices.of(mapOf("x" to amore), mapOf("x" to " ")))
    }
}
