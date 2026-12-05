package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashAutoPurgeTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100L * day

    private fun trashed(from: String, movedAt: Long, deleted: Boolean = false) = PersonalDictionaryEntry(
        id = "t", word = "Github", shortcut = "", folder = SettingsRepository.FOLDER_SAMPAH,
        trashedFrom = from, updatedAtMillis = movedAt, deleted = deleted
    )

    @Test
    fun everyTrashEntryIsDueAfterSevenDaysRegardlessOfOrigin() {
        listOf(
            SettingsRepository.FOLDER_A2F,
            SettingsRepository.FOLDER_KATA_SANDI,
            SettingsRepository.FOLDER_KREDENSIAL,
            SettingsRepository.FOLDER_FRASA,
            SettingsRepository.FOLDER_PRIBADI
        ).forEach { from ->
            assertTrue(from, SettingsRepository.isTrashAutoPurgeDue(trashed(from, now - 7 * day), now))
        }
    }

    @Test
    fun entryIsNotDueBeforeSevenDays() {
        assertFalse(SettingsRepository.isTrashAutoPurgeDue(trashed("pwd", now - 7 * day + 1), now))
    }

    @Test
    fun alreadyDeletedOrOutsideTrashIsNotDue() {
        assertFalse(SettingsRepository.isTrashAutoPurgeDue(trashed("pwd", now - 30 * day, deleted = true), now))
        val active = PersonalDictionaryEntry(
            id = "a", word = "x", shortcut = "", folder = SettingsRepository.FOLDER_PRIBADI, updatedAtMillis = now - 30 * day
        )
        assertFalse(SettingsRepository.isTrashAutoPurgeDue(active, now))
    }
}
