package runee.`fun`.keyboard

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import runee.`fun`.keyboard.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    private val dictKey = stringPreferencesKey("dictionary_json")
    private val foldersKey = stringPreferencesKey("dictionary_folders_json")

    private fun entryJson(id: String, word: String, folder: String, trashedFrom: String = "") =
        """{"id":"$id","word":"$word","shortcut":"","folder":"$folder","updatedAtMillis":1,""" +
            """"deleted":false,"secretCipher":"","trashedFrom":"$trashedFrom"}"""

    @Test
    fun legacyWebEntriesMoveToTrashWithFreshTimestampAndFolderIsDropped() = runBlocking {
        val store = newStore()
        store.edit { prefs ->
            prefs[dictKey] = "[" +
                entryJson("w1", "https://github.com", "web") + "," +
                entryJson("n1", "12345", "num") +
                "]"
            prefs[foldersKey] = """["web","num"]"""
        }
        val repo = SettingsRepository(store)

        // Migrasi V11 berjalan di onEach; tunggu sampai folder web hilang dari daftar entri.
        val list = withTimeout(5_000) {
            repo.dictionaryFlow.first { list -> list.none { it.folder == "web" } }
        }

        val moved = list.first { it.id == "w1" }
        assertEquals("tras", moved.folder)
        assertEquals("web", moved.trashedFrom)
        assertTrue("waktu pindah harus baru agar masa 10 hari dihitung dari sekarang", moved.updatedAtMillis > 1L)
        assertEquals("num", list.first { it.id == "n1" }.folder)
        assertFalse(repo.getCurrentFolders().contains("web"))
        assertTrue(repo.getCurrentFolders().contains("num"))
    }

    @Test
    fun restoreFromLegacyWebTrashGoesToRoot() = runBlocking {
        val store = newStore()
        store.edit { prefs ->
            prefs[dictKey] = "[" + entryJson("w1", "https://github.com", "web") + "]"
            prefs[foldersKey] = """["web"]"""
        }
        val repo = SettingsRepository(store)
        withTimeout(5_000) { repo.dictionaryFlow.first { list -> list.none { it.folder == "web" } } }

        repo.restoreFromTrash(setOf("w1"))

        val restored = repo.dictionaryFlow.first { list -> list.any { it.id == "w1" && it.folder != "tras" } }
            .first { it.id == "w1" }
        assertEquals("", restored.folder)
        assertEquals("", restored.trashedFrom)
    }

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
