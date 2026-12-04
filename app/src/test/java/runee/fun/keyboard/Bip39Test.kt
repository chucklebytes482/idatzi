package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.Bip39
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Bip39Test {
    private val twelve = "abandon ability able about above absent absorb abstract absurd abuse access accident"

    @Test
    fun twelveKnownWordsAreValid() {
        assertTrue(Bip39.isValidPhrase(twelve))
    }

    @Test
    fun elevenWordsAreTooFew() {
        assertFalse(Bip39.isValidPhrase(twelve.substringBeforeLast(' ')))
    }

    @Test
    fun unknownWordMakesPhraseInvalid() {
        assertFalse(Bip39.isValidPhrase(twelve.replace("accident", "kucing")))
    }

    @Test
    fun separatorsAndCaseAreNormalized() {
        val messy = "  Abandon,ability;\tABLE\n about  above absent absorb abstract absurd abuse access accident! "
        assertEquals(twelve, Bip39.normalizePhrase(messy))
        assertTrue(Bip39.isValidPhrase(messy))
    }

    @Test
    fun firstWordIsFirstNormalizedWord() {
        assertEquals("abandon", Bip39.firstWord("  ABANDON ability"))
        assertEquals("", Bip39.firstWord("   "))
    }

    @Test
    fun wordlistHasKnownBoundaries() {
        assertTrue(Bip39.isBip39Word("abandon"))
        assertTrue(Bip39.isBip39Word("zoo"))
        assertFalse(Bip39.isBip39Word("keyboard"))
    }
}
