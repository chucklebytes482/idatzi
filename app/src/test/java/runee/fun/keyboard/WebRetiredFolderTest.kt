package runee.`fun`.keyboard

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import runee.`fun`.keyboard.data.SettingsRepository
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
class WebRetiredFolderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { File(tmp.root, "web_test.preferences_pb") }
    )

    @Test
    fun cannotCreateOrRenameToWebFolderAgain() = runBlocking {
        val repo = SettingsRepository(newStore())
        val before = repo.getCurrentFolders()

        repo.createFolder("web")
        repo.createFolder("WEB")
        repo.createFolder("Kerja")
        repo.renameFolder("Kerja", "web")

        assertFalse(repo.getCurrentFolders().contains("web"))
        assertTrue(repo.getCurrentFolders().contains("Kerja"))
        assertEquals(before.size + 1, repo.getCurrentFolders().size)
    }

    @Test
    fun webIsNotPrimaryAndGetsNoAutoShortcut() {
        assertFalse(SettingsRepository.PRIMARY_FOLDERS.contains("web"))
        assertEquals("", SettingsRepository.autoShortcut("web", "https://console.firebase.google.com"))
        assertEquals("", SettingsRepository.autoShortcut("WEB", "https://github.com"))
    }
}
