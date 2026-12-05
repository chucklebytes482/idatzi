package runee.`fun`.keyboard

import androidx.compose.ui.text.input.TextFieldValue
import runee.`fun`.keyboard.data.DictionaryEngine
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.ime.KeyboardController
import runee.`fun`.keyboard.ime.TextFieldImeTarget
import runee.`fun`.keyboard.model.KeyboardSettings
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regresi: entri multi-baris di priv/snip disisipkan dari chip saran hanya sampai baris pertama.
 * Data sintetis saja.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrivSnipInsertTest {

    private val privBody = "Nama: Contoh Orang\n" +
        "TTL: Kota Contoh, 01-01-1990\n" +
        "NIK: 3200000000000000\n" +
        "Alamat: Jalan Contoh No. 1\n" +
        "No. HP: 0800000000\n" +
        "Email: contoh@example.com"

    private val privEntry = PersonalDictionaryEntry(
        id = "p1",
        word = privBody,
        shortcut = "nama",
        folder = SettingsRepository.FOLDER_PRIBADI,
        updatedAtMillis = 100L
    )

    private val snipEntry = PersonalDictionaryEntry(
        id = "s1",
        word = "Salam hangat\nHormat kami,\nBudi",
        shortcut = "ttd",
        folder = SettingsRepository.FOLDER_BALASAN_CEPAT,
        updatedAtMillis = 200L
    )

    @Test
    fun privMultilineShortcut_suggestionCarriesWholeEntry() {
        val result = DictionaryEngine.getSuggestions(
            currentWord = "nama",
            previousWord = "",
            personalEntries = listOf(privEntry)
        )
        assertEquals("Nama: Contoh Orang", result.primaryAutoCorrect)
        assertEquals(privBody, result.insertTexts["Nama: Contoh Orang"])
    }

    @Test
    fun privMultilinePrefix_suggestionCarriesWholeEntry() {
        val result = DictionaryEngine.getSuggestions(
            currentWord = "nam",
            previousWord = "",
            personalEntries = listOf(privEntry)
        )
        assertTrue(result.suggestions.contains("Nama: Contoh Orang"))
        assertEquals(privBody, result.insertTexts["Nama: Contoh Orang"])
    }

    @Test
    fun snipMultilineShortcut_suggestionCarriesWholeEntry() {
        val result = DictionaryEngine.getSuggestions(
            currentWord = "ttd",
            previousWord = "",
            personalEntries = listOf(snipEntry)
        )
        assertEquals("Salam hangat", result.primaryAutoCorrect)
        assertEquals(snipEntry.word, result.insertTexts["Salam hangat"])
    }

    @Test
    fun privSingleLine_hasNoInsertOverride() {
        val single = PersonalDictionaryEntry(
            id = "p2",
            word = "Halo semuanya",
            shortcut = "hs",
            folder = SettingsRepository.FOLDER_PRIBADI,
            updatedAtMillis = 300L
        )
        val result = DictionaryEngine.getSuggestions(
            currentWord = "hs",
            previousWord = "",
            personalEntries = listOf(single)
        )
        assertEquals("Halo semuanya", result.primaryAutoCorrect)
        assertTrue(result.insertTexts.isEmpty())
    }

    @Test
    fun pwdMultiline_keepsFirstLineLabelOnly() {
        val pwd = PersonalDictionaryEntry(
            id = "k1",
            word = "Rahasia!2026\nCatatan tambahan",
            shortcut = "sandi",
            folder = SettingsRepository.FOLDER_KATA_SANDI,
            updatedAtMillis = 400L
        )
        val result = DictionaryEngine.getSuggestions(
            currentWord = "sandi",
            previousWord = "",
            personalEntries = listOf(pwd)
        )
        assertEquals("Rahasia!2026", result.primaryAutoCorrect)
        assertTrue(result.insertTexts.isEmpty())
    }

    @Test
    fun controllerTapPrivChip_insertsWholeMultilineEntry() {
        var tf = TextFieldValue("")
        val settings = KeyboardSettings()
        val entries = listOf(privEntry)
        val controller = KeyboardController(
            TextFieldImeTarget(
                getValue = { tf },
                setValue = { tf = it }
            )
        )

        "nama".forEach { controller.onCharacterTap(it.toString(), settings, entries) }
        assertEquals("nama", tf.text)
        assertTrue(controller.suggestions.contains("Nama: Contoh Orang"))

        controller.onSuggestionTap("Nama: Contoh Orang", settings, entries)
        assertEquals(privBody, tf.text)
    }
}
