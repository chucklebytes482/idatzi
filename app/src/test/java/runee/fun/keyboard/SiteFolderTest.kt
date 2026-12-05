package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteFolderTest {

    @Test
    fun normalizeFolderPath_recognizesBcSite_caseInsensitive() {
        assertFalse(SettingsRepository.normalizeFolderPath("bc/site") == SettingsRepository.FOLDER_SITUS)
        assertEquals(SettingsRepository.FOLDER_SITUS, SettingsRepository.normalizeFolderPath("  SITE "))
    }

    @Test
    fun isPrimaryFolder_lockedForSite() {
        assertTrue(SettingsRepository.isPrimaryFolder(SettingsRepository.FOLDER_SITUS))
        assertFalse(SettingsRepository.isPrimaryFolder("Kerja"))
    }

    @Test
    fun normalizeOrderedFolders_alwaysIncludesSiteRightAfterBc() {
        val ordered = SettingsRepository.normalizeOrderedFolders(emptyList(), emptyList())
        val bc = ordered.indexOf(SettingsRepository.FOLDER_BALASAN_CEPAT)
        assertEquals(SettingsRepository.FOLDER_SITUS, ordered[bc + 1])
        assertEquals(1, ordered.count { it == SettingsRepository.FOLDER_SITUS })
    }

    @Test
    fun normalizeOrderedFolders_siteFromEntryNotDuplicated() {
        val entry = runee.`fun`.keyboard.model.PersonalDictionaryEntry(
            id = "s1", word = "github.com", shortcut = "", folder = "site", deleted = false, updatedAtMillis = 1L
        )
        val ordered = SettingsRepository.normalizeOrderedFolders(listOf("site"), listOf(entry))
        assertEquals(1, ordered.count { it == SettingsRepository.FOLDER_SITUS })
    }

    @Test
    fun stripSitePrefix_removesHttpsHttpAndWww() {
        assertEquals("github.com", SettingsRepository.stripSitePrefix("https://github.com"))
        assertEquals("github.com", SettingsRepository.stripSitePrefix("http://github.com"))
        assertEquals("github.com", SettingsRepository.stripSitePrefix("www.github.com"))
        assertEquals("github.com", SettingsRepository.stripSitePrefix("HTTPS://WWW.github.com"))
        assertEquals("github.com/x", SettingsRepository.stripSitePrefix("  https://www.github.com/x  "))
    }

    @Test
    fun stripSitePrefix_keepsOtherText() {
        assertEquals("example.com", SettingsRepository.stripSitePrefix("example.com"))
        assertEquals("", SettingsRepository.stripSitePrefix("https://"))
        assertEquals("runee.fun.site", SettingsRepository.stripSitePrefix("runee.fun.site/"))
        assertEquals("v20.kuramanime", SettingsRepository.stripSitePrefix("v20.kuramanime./"))
        assertEquals("v20.kuramanime", SettingsRepository.stripSitePrefix("https://v20.kuramanime."))
    }
}
