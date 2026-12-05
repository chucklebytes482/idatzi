package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.DeviceDictionaryBackupManager
import runee.`fun`.keyboard.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderRenameTest {
    @Test
    fun customFolderNamesKeepTheirName() {
        assertEquals("GM", SettingsRepository.normalizeFolderPath("GM"))
        assertEquals("Gmail", SettingsRepository.normalizeFolderPath("Gmail"))
        assertEquals("Kata Sandi", SettingsRepository.normalizeFolderPath("Kata Sandi"))
        assertEquals("Sampah", SettingsRepository.normalizeFolderPath("Sampah"))
        assertEquals("Keuangan", SettingsRepository.normalizeFolderPath("Keuangan"))
    }

    @Test
    fun backupUsesOneVxencFile() {
        assertEquals("keyboard.vxenc", DeviceDictionaryBackupManager.FILE_NAME)
    }
}
