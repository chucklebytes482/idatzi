package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.PortableBackupEntry
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Rahasia frasa di Sampah ikut tersimpan di cadangan VXENC, dan tetap terbaca saat diimpor. */
@RunWith(RobolectricTestRunner::class)
class TrashedSecretBackupTest {
    private val phrase = "abandon ability able about above absent absorb abstract absurd abuse access accident"

    private fun trashedFrasa(deleted: Boolean = true) = PersonalDictionaryEntry(
        id = "frasa-1",
        word = "abandon\nlabel",
        shortcut = "frasaa",
        folder = SettingsRepository.FOLDER_SAMPAH,
        updatedAtMillis = 1L,
        deleted = false,
        trashedFrom = SettingsRepository.FOLDER_FRASA
    ).copy(deleted = deleted)

    @Test
    fun trashedFrasaSeedSurvivesJsonRoundTrip() {
        val json = PortableBackupEntry(trashedFrasa(), phrase).toJson()
        val decoded = PortableBackupEntry.fromJson(json)
        assertEquals(phrase, decoded.seed)
        assertEquals(SettingsRepository.FOLDER_FRASA, decoded.entry.trashedFrom)
    }

    @Test
    fun trashedFrasaWithoutSecretStillDecodes() {
        val json = PortableBackupEntry(trashedFrasa(), null).toJson()
        val decoded = PortableBackupEntry.fromJson(json)
        assertNull(decoded.seed)
        assertEquals(true, decoded.entry.deleted)
    }
}
