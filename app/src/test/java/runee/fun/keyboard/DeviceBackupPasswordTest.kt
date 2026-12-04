package runee.`fun`.keyboard

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import runee.`fun`.keyboard.data.BackupCodec
import runee.`fun`.keyboard.data.BackupFolderException
import runee.`fun`.keyboard.data.BackupPasswordCipher
import runee.`fun`.keyboard.data.DeviceBackupStorage
import runee.`fun`.keyboard.data.DeviceDictionaryBackupManager
import runee.`fun`.keyboard.data.DeviceSyncResult
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.data.VxencBackupPayload
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pengganti Android Keystore: nilai "fake:<sandi>" bisa dibuka, selain itu dianggap rusak. */
internal object FakeCipher : BackupPasswordCipher {
    override fun encrypt(password: String): String = "fake:$password"
    override fun decryptOrNull(value: String): String? = value.takeIf { it.startsWith("fake:") }?.removePrefix("fake:")
}

private class FakeStorage(var bytes: ByteArray?) : DeviceBackupStorage {
    var replaceCalls = 0
    var failRead = false
    override fun read(folderUri: String): ByteArray? {
        if (failRead) throw BackupFolderException("Folder cadangan tidak dapat diakses.")
        return bytes
    }
    override fun replace(folderUri: String, bytes: ByteArray, expected: ByteArray?) {
        replaceCalls++
        this.bytes = bytes
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceBackupPasswordTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun TestScope.settings(): SettingsRepository {
        val dir = temporaryFolder.newFolder()
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("settings.preferences_pb")
        }
        return SettingsRepository(dataStore)
    }

    private fun vxencFile(password: String): ByteArray =
        BackupCodec.encode(VxencBackupPayload(1L, emptyList(), emptyList()).encode(), password.toByteArray())

    @Test
    fun autoUnlockOpensWithSavedPasswordAndKeepsIt() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        repo.saveDeviceBackupPassword("fake:pw-satu")
        val storage = FakeStorage(vxencFile("pw-satu"))
        val manager = DeviceDictionaryBackupManager(repo, storage, FakeCipher)

        assertTrue(manager.autoUnlock() is DeviceSyncResult.Synced)
        assertEquals("fake:pw-satu", repo.getDeviceBackupPasswordCipher())
    }

    @Test
    fun replacedFileWithOtherPasswordClearsSavedPasswordAndLeavesFileAlone() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        repo.saveDeviceBackupPassword("fake:pw-satu")
        val replacedFile = vxencFile("pw-dua")
        val storage = FakeStorage(replacedFile)
        val manager = DeviceDictionaryBackupManager(repo, storage, FakeCipher)

        assertTrue(manager.autoUnlock() is DeviceSyncResult.Error)
        assertNull(repo.getDeviceBackupPasswordCipher())
        assertEquals(0, storage.replaceCalls)
        assertArrayEquals(replacedFile, storage.bytes)
    }

    @Test
    fun nonVxencFileClearsSavedPasswordInsteadOfRetryingForever() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        repo.saveDeviceBackupPassword("fake:pw-satu")
        val storage = FakeStorage("bukan vxenc".toByteArray())
        val manager = DeviceDictionaryBackupManager(repo, storage, FakeCipher)

        val result = manager.autoUnlock()
        assertTrue(result is DeviceSyncResult.Error)
        assertEquals("The backup file could not be read as VXENC. The backup was not changed.", (result as DeviceSyncResult.Error).message)
        assertNull(repo.getDeviceBackupPasswordCipher())
        assertEquals(0, storage.replaceCalls)
    }

    @Test
    fun brokenStoredValueIsForgottenAndStaysLocked() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        repo.saveDeviceBackupPassword("rusak-tanpa-awalan")
        val manager = DeviceDictionaryBackupManager(repo, FakeStorage(vxencFile("pw-satu")), FakeCipher)

        assertTrue(manager.autoUnlock() is DeviceSyncResult.Locked)
        assertNull(repo.getDeviceBackupPasswordCipher())
    }

    @Test
    fun folderErrorKeepsSavedPassword() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        repo.saveDeviceBackupPassword("fake:pw-satu")
        val storage = FakeStorage(vxencFile("pw-satu")).apply { failRead = true }
        val manager = DeviceDictionaryBackupManager(repo, storage, FakeCipher)

        assertTrue(manager.autoUnlock() is DeviceSyncResult.Error)
        assertEquals("fake:pw-satu", repo.getDeviceBackupPasswordCipher())
    }

    @Test
    fun successfulManualUnlockSavesPasswordEncrypted() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        val manager = DeviceDictionaryBackupManager(repo, FakeStorage(vxencFile("pw-satu")), FakeCipher)

        assertTrue(manager.unlockAndSync("pw-satu") is DeviceSyncResult.Synced)
        assertEquals("fake:pw-satu", repo.getDeviceBackupPasswordCipher())
    }

    @Test
    fun forgetPasswordClearsStoredValue() = runTest {
        val repo = settings()
        repo.saveDeviceBackupTreeUri("content://backup")
        repo.saveDeviceBackupPassword("fake:pw-satu")
        DeviceDictionaryBackupManager(repo, FakeStorage(null), FakeCipher).forgetPassword()
        assertNull(repo.getDeviceBackupPasswordCipher())
    }
}
