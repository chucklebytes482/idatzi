package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regresi: awalan https://www., https://, dan www. di awal entri priv/snip dibuang saat disimpan.
 * Data sintetis saja.
 */
class StripWebPrefixTest {

    @Test
    fun httpsWwwPrefixIsRemoved() =
        assertEquals("contoh.com/a", SettingsRepository.stripWebPrefix("https://www.contoh.com/a"))

    @Test
    fun httpsPrefixIsRemoved() =
        assertEquals("contoh.com", SettingsRepository.stripWebPrefix("https://contoh.com"))

    @Test
    fun wwwPrefixIsRemoved() =
        assertEquals("contoh.com", SettingsRepository.stripWebPrefix("www.contoh.com"))

    @Test
    fun prefixMatchIgnoresCase() =
        assertEquals("contoh.com", SettingsRepository.stripWebPrefix("HTTPS://WWW.contoh.com"))

    @Test
    fun onlyLeadingPrefixIsRemoved() =
        assertEquals("Kunjungi https://contoh.com", SettingsRepository.stripWebPrefix("Kunjungi https://contoh.com"))

    @Test
    fun textWithoutPrefixIsUnchanged() {
        assertEquals("Nama: Contoh Orang\nEmail: contoh@example.com",
            SettingsRepository.stripWebPrefix("Nama: Contoh Orang\nEmail: contoh@example.com"))
        assertEquals("http://contoh.com", SettingsRepository.stripWebPrefix("http://contoh.com"))
        assertEquals("wwwcontoh", SettingsRepository.stripWebPrefix("wwwcontoh"))
    }

    @Test
    fun prefixOnlyLeavesEmpty() =
        assertEquals("", SettingsRepository.stripWebPrefix("https://www."))
}
