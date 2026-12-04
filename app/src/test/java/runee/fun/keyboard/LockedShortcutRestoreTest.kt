package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.PortableBackupEntry
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Pintasan folder terkunci dihitung ulang saat cadangan dipulihkan, jadi "-" pada domain tidak menggagalkan impor. */
@RunWith(RobolectricTestRunner::class)
class LockedShortcutRestoreTest {
    private val seed = "gezd gnbv gy3t qojq"

    @Test
    fun a2fWebsiteWithHyphenRestoresWithRecomputedShortcut() {
        val entry = PersonalDictionaryEntry(
            id = "a1",
            word = "budi@x.com\nmy-bank.com",
            shortcut = "autmy-bank",
            folder = SettingsRepository.FOLDER_A2F,
            updatedAtMillis = 1L
        )
        val decoded = PortableBackupEntry.fromJson(PortableBackupEntry(entry, seed).toJson())
        assertNotNull(decoded.seed)
        assertEquals("autmy-bankb", decoded.entry.shortcut)
    }

    @Test
    fun lockedShortcutStoredInBackupIsReplacedByCurrentRule() {
        val entry = PersonalDictionaryEntry(
            id = "pw1",
            word = "Github",
            shortcut = "pwx",
            folder = SettingsRepository.FOLDER_KATA_SANDI,
            updatedAtMillis = 1L
        )
        val decoded = PortableBackupEntry.fromJson(PortableBackupEntry(entry, null).toJson())
        assertEquals("pwg", decoded.entry.shortcut)
    }

    @Test
    fun openFolderShortcutIsKeptAsStored() {
        val entry = PersonalDictionaryEntry(
            id = "p1",
            word = "Halo",
            shortcut = "hl",
            folder = SettingsRepository.FOLDER_PRIBADI,
            updatedAtMillis = 1L
        )
        val decoded = PortableBackupEntry.fromJson(PortableBackupEntry(entry, null).toJson())
        assertEquals("hl", decoded.entry.shortcut)
    }
}
