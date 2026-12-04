package runee.fun.idatzi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresi crash saat start di build release: play-services-ads membawa WorkManager secara
 * transitif. Tanpa aturan keep untuk WorkDatabase_Impl, R8 merusaknya dan InitializationProvider
 * melempar RuntimeException sebelum Activity tampil.
 */
class WorkManagerProguardRegressionTest {
    @Test
    fun proguardKeepsWorkManagerDatabaseImplementation() {
        val rules = File("proguard-rules.pro").readLines().map { it.trim() }
        assertTrue(
            "proguard-rules.pro harus memuat keep untuk androidx.work.impl.WorkDatabase_Impl",
            rules.contains("-keep class androidx.work.impl.WorkDatabase_Impl { *; }")
        )
    }
}
