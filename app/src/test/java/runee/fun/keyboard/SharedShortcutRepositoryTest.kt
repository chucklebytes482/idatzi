package runee.`fun`.keyboard

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import runee.`fun`.keyboard.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SharedShortcutRepositoryTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun fillingBlankA2fWebsiteKeepsAccountAndOldPwEntriesShareShortcut() = runTest {
        val dir = temporaryFolder.newFolder()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("dictionary.preferences_pb")
        }
        dataStore.edit {
            it[stringPreferencesKey("dictionary_json")] = """
                [
                    {"id":"aut-1","word":"user@example.test","folder":"aut","shortcut":"aut","secretCipher":"opaque-test-value","updatedAtMillis":1},
                    {"id":"pw-1","word":"Github","folder":"pw","shortcut":"pwg","updatedAtMillis":1},
                    {"id":"pw-2","word":"Google","folder":"pw","shortcut":"pwg2","updatedAtMillis":2}
                ]
            """.trimIndent()
        }
        val repository = SettingsRepository(dataStore)
        repository.upsertDictionaryEntry("", "", "id-ID", "aut-1", "aut", email = "ignored@example.test",
            website = "https://login.new.example/path")
        val entries = repository.dictionaryFlow.first { list -> list.any { it.id == "pw-2" && it.shortcut == "pwg" } }
        val account = entries.single { it.id == "aut-1" }
        assertEquals("user@example.test\nnew.example", account.word)
        assertEquals("autnewu", account.shortcut)
        assertEquals("opaque-test-value", account.secretCipher)
        assertTrue(account.updatedAtMillis > 1)
        assertEquals(listOf("pwg", "pwg"), entries.filter { it.folder == "pw" }.map { it.shortcut })
    }

    @Test
    fun savedA2fWebsiteCannotBeChanged() = runTest {
        val dir = temporaryFolder.newFolder()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("dictionary.preferences_pb")
        }
        dataStore.edit {
            it[stringPreferencesKey("dictionary_json")] = """
                [
                    {"id":"aut-1","word":"user@example.test\nold.example","folder":"aut","shortcut":"autold","secretCipher":"opaque-test-value","updatedAtMillis":1}
                ]
            """.trimIndent()
        }
        val repository = SettingsRepository(dataStore)
        try {
            repository.upsertDictionaryEntry("", "", "id-ID", "aut-1", "aut", email = "ignored@example.test",
                website = "https://login.new.example/path")
            fail("Website A2F yang sudah tersimpan seharusnya tidak bisa diubah")
        } catch (_: IllegalArgumentException) {
        }
        val account = repository.dictionaryFlow.first().single { it.id == "aut-1" }
        assertEquals("user@example.test\nold.example", account.word)
    }

    @Test
    fun newPasswordEntryNeedsAtLeastTenCharacters() = runTest {
        val dir = temporaryFolder.newFolder()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("dictionary.preferences_pb")
        }
        val repository = SettingsRepository(dataStore)
        try {
            repository.upsertDictionaryEntry("abcdefghi", "", "id-ID", folder = "pw")
            fail("Kata sandi 9 karakter seharusnya ditolak")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(repository.dictionaryFlow.first().none { it.folder == "pw" })

        repository.upsertDictionaryEntry("abcdefghij", "", "id-ID", folder = "pw")
        val saved = repository.dictionaryFlow.first().single { it.folder == "pw" }
        assertEquals("abcdefghij", saved.word)
    }

    @Test
    fun newNumberEntryNeedsAtLeastTenDigits() = runTest {
        val dir = temporaryFolder.newFolder()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("dictionary.preferences_pb")
        }
        val repository = SettingsRepository(dataStore)
        try {
            repository.upsertDictionaryEntry("081234567", "", "id-ID", folder = "num")
            fail("Nomor 9 digit seharusnya ditolak")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(repository.dictionaryFlow.first().none { it.folder == "num" })

        repository.upsertDictionaryEntry("0812-3456-78", "", "id-ID", folder = "num")
        val saved = repository.dictionaryFlow.first().single { it.folder == "num" }
        assertEquals("0812-3456-78", saved.word)
    }

    @Test
    fun siteEntryMustLookLikeUrl() = runTest {
        val dir = temporaryFolder.newFolder()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("dictionary.preferences_pb")
        }
        val repository = SettingsRepository(dataStore)
        for (bad in listOf("kuramanime", "ab.ing", "ab.kuramanime.ing", "v20.k")) {
            try {
                repository.upsertDictionaryEntry(bad, "", "id-ID", folder = "site")
                fail("Entri site \"$bad\" seharusnya ditolak")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertTrue(repository.dictionaryFlow.first().none { it.folder == "site" })

        repository.upsertDictionaryEntry(
            "https://www.v20.kuramanime.ing/quick/ongoing?order_by=updated", "", "id-ID", folder = "site"
        )
        repository.upsertDictionaryEntry("runee.fun.site/", "", "id-ID", folder = "site")
        repository.upsertDictionaryEntry("v20.kuramanime.", "", "id-ID", folder = "site")
        val saved = repository.dictionaryFlow.first().filter { it.folder == "site" }.map { it.word }.toSet()
        assertEquals(
            setOf("v20.kuramanime.ing/quick/ongoing?order_by=updated", "runee.fun.site", "v20.kuramanime"),
            saved
        )
    }
}
