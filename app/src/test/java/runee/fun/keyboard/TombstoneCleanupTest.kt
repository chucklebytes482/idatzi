package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TombstoneCleanupTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100L * day

    private fun entry(deleted: Boolean, updatedAt: Long) = PersonalDictionaryEntry(
        id = "e", word = "Github", shortcut = "", folder = SettingsRepository.FOLDER_PRIBADI,
        updatedAtMillis = updatedAt, deleted = deleted
    )

    @Test
    fun tombstoneIsExpiredOnlyAfterSevenDays() {
        assertTrue(SettingsRepository.isTombstoneExpired(entry(true, now - 7 * day), now))
        assertFalse(SettingsRepository.isTombstoneExpired(entry(true, now - 7 * day + 1), now))
    }

    @Test
    fun activeEntryIsNeverExpiredTombstone() {
        assertFalse(SettingsRepository.isTombstoneExpired(entry(false, now - 365 * day), now))
    }

    @Test
    fun cleanupIsDueEverySevenDaysOrNever() {
        assertTrue(SettingsRepository.tombstoneCleanupDue(0L, now))
        assertFalse(SettingsRepository.tombstoneCleanupDue(now - 7 * day + 1, now))
        assertTrue(SettingsRepository.tombstoneCleanupDue(now - 7 * day, now))
    }
}
