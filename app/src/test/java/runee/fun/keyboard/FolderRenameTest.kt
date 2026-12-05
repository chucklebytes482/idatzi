package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.DeviceDictionaryBackupManager
import runee.`fun`.keyboard.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderRenameTest {
    @Test
    fun oldFolderNamesStayCustomAndPrimaryCodesStillMatch() {
        assertEquals("gm", SettingsRepository.normalizeFolderPath("GM"))
        assertEquals("pwd", SettingsRepository.normalizeFolderPath("Pw"))
        assertEquals("Gmail", SettingsRepository.normalizeFolderPath("Gmail"))
        assertEquals("Kata Sandi", SettingsRepository.normalizeFolderPath("Kata Sandi"))
        assertEquals("Sampah", SettingsRepository.normalizeFolderPath("Sampah"))
        assertEquals("Keuangan", SettingsRepository.normalizeFolderPath("Keuangan"))
    }

    @Test
    fun customFolderClashingWithNewNameIsReported() {
        val clashes = SettingsRepository.customFoldersClashingWithPrimary(listOf("PW", "snip", "Kerja", "GM"))
        assertEquals(setOf("PW", "snip"), clashes)
    }

    @Test
    fun backupUsesOneVxencFile() {
        assertEquals("keyboard.vxenc", DeviceDictionaryBackupManager.FILE_NAME)
    }
}
