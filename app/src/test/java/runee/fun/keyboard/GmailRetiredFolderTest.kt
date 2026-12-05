package runee.`fun`.keyboard

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GmailRetiredFolderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { File(tmp.root, "gm_test.preferences_pb") }
    )

    @Test
    fun replaceDictionaryWithGmEntryPutsItInTrash() = runBlocking {
        val repo = SettingsRepository(newStore())
        val entry = PersonalDictionaryEntry(
            id = "g2",
            word = "backupgm",
            shortcut = "",
            folder = "gm",
            updatedAtMillis = 1L
        )

        val (entries, folders) = repo.replaceDictionaryAndFolders(listOf(entry), listOf("gm", "num"))

        val stored = entries.first { it.id == "g2" }
        assertEquals("tmp", stored.folder)
        assertEquals("gm", stored.trashedFrom)
        assertFalse(folders.contains("gm"))
        assertTrue(folders.contains("num"))
    }

    @Test
    fun cannotCreateGmFolderAgain() = runBlocking {
        val repo = SettingsRepository(newStore())
        val before = repo.getCurrentFolders()

        repo.createFolder("gm")
        repo.createFolder("GM")

        assertEquals(before, repo.getCurrentFolders())
        assertFalse(repo.getCurrentFolders().contains("gm"))
    }
}
