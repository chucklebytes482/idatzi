package runee.`fun`.keyboard

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Bahasa mengikuti perangkat. Perangkat Indonesia bisa melaporkan kode `in` (lama) atau `id`,
 * dan keduanya harus memakai teks Indonesia. Selain itu English.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceLanguageTest {

    private fun textFor(locale: Locale): String {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config).getString(R.string.sync_never)
    }

    @Test
    fun indonesianLegacyCodeGetsIndonesian() {
        assertEquals("Belum pernah disinkronkan", textFor(Locale("in", "ID")))
    }

    @Test
    fun indonesianIsoCodeGetsIndonesian() {
        assertEquals("Belum pernah disinkronkan", textFor(Locale("id", "ID")))
    }

    @Test
    fun otherLanguageGetsEnglish() {
        assertEquals("Never synced", textFor(Locale.US))
    }
}
