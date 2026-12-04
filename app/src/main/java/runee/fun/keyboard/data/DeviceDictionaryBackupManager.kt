package runee.`fun`.keyboard.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import runee.`fun`.keyboard.KeyboardApp
import runee.`fun`.keyboard.R
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream

internal class BackupFolderException(message: String) : Exception(message)

/** Berkas di folder bukan VXENC yang valid (format, ukuran, atau parameter salah). */
internal class UnreadableBackupException(message: String) : Exception(message)

interface DeviceBackupStorage {
    fun read(folderUri: String): ByteArray?
    fun replace(folderUri: String, bytes: ByteArray, expected: ByteArray?)
    fun release(folderUri: String) = Unit
}

class AndroidDeviceBackupStorage(context: Context) : DeviceBackupStorage {
    private val resolver = context.applicationContext.contentResolver

    override fun release(folderUri: String) {
        resolver.releasePersistableUriPermission(Uri.parse(folderUri),
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    private fun read(uri: Uri): ByteArray = resolver.openInputStream(uri)?.use { it.readBounded() }
        ?: error(KeyboardApp.getString(R.string.err_backup_unreadable))

    override fun read(folderUri: String): ByteArray? = inFolder(folderUri) { tree, parent ->
        val files = lookup(tree, parent)
        (files[DeviceDictionaryBackupManager.FILE_NAME] ?: files[PREVIOUS])?.let(::read)
    }

    override fun replace(folderUri: String, bytes: ByteArray, expected: ByteArray?) = inFolder(folderUri) { tree, parent ->
        val files = lookup(tree, parent)
        val old = files[DeviceDictionaryBackupManager.FILE_NAME]
        var previous = files[PREVIOUS]
        val actual = (old ?: previous)?.let(::read)
        check(if (expected == null) actual == null else actual?.contentEquals(expected) == true) {
            KeyboardApp.getString(R.string.err_changed_outside)
        }
        // Only ciphertext is staged. Never truncate the existing backup to write a new one.
        files[STAGED]?.let { check(DocumentsContract.deleteDocument(resolver, it)) }
        val staged = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", STAGED)
            ?: error(KeyboardApp.getString(R.string.err_temp_create))
        var committed = false
        try {
            resolver.openOutputStream(staged, "wt")?.use { it.write(bytes) }
                ?: error(KeyboardApp.getString(R.string.err_temp_write))
            check(read(staged).contentEquals(bytes)) { KeyboardApp.getString(R.string.err_temp_incomplete) }
            if (old != null) {
                previous?.let { check(DocumentsContract.deleteDocument(resolver, it)) }
                previous = null
                previous = rename(old, PREVIOUS)
            }
            rename(staged, DeviceDictionaryBackupManager.FILE_NAME)
            committed = true
        } finally {
            if (!committed) {
                // If rollback is unavailable, a subsequent read still uses the previous VXENC.
                previous?.let { runCatching { rename(it, DeviceDictionaryBackupManager.FILE_NAME) } }
                runCatching { DocumentsContract.deleteDocument(resolver, staged) }
            }
        }
        previous?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        Unit
    }

    private fun rename(uri: Uri, name: String): Uri = DocumentsContract.renameDocument(resolver, uri, name)
        ?: error(KeyboardApp.getString(R.string.err_replace_unsafe))

    private fun lookup(tree: Uri, parent: Uri): Map<String, Uri> = buildMap<String, Uri> {
        for ((name, id) in listChildren(tree, parent)) {
            if (name == DeviceDictionaryBackupManager.FILE_NAME || name == STAGED || name == PREVIOUS) {
                put(name, DocumentsContract.buildDocumentUriUsingTree(tree, id))
            }
        }
    }

    // Daftar (nama, id) anak folder. Query yang melempar error atau mengembalikan null diulang
    // beberapa kali sebelum dianggap tidak bisa dibaca.
    private fun listChildren(tree: Uri, parent: Uri): List<Pair<String, String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        repeat(LIST_ATTEMPTS) { attempt ->
            val rows = try {
                resolver.query(children, columns, null, null, null)
            } catch (e: SecurityException) {
                throw e
            } catch (e: RuntimeException) {
                android.util.Log.w(TAG, "query isi folder gagal, percobaan ${attempt + 1}: ${e.javaClass.simpleName}", e)
                null
            }
            if (rows != null) {
                return rows.use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1))
                    }
                }
            }
            android.util.Log.w(TAG, "query isi folder null, percobaan ${attempt + 1}")
            if (attempt + 1 < LIST_ATTEMPTS) Thread.sleep(LIST_RETRY_MS)
        }
        throw BackupFolderException(KeyboardApp.getString(R.string.err_folder_unreadable))
    }

    private fun findChildId(tree: Uri, parent: Uri, name: String): String? =
        listChildren(tree, parent).firstOrNull { it.first == name }?.second

    private inline fun <T> inFolder(folderUri: String, action: (Uri, Uri) -> T): T {
        if (!DeviceDictionaryBackupManager.isValidFolderTreeUri(folderUri)) {
            throw BackupFolderException(KeyboardApp.getString(R.string.err_folder_not_device))
        }
        val tree = Uri.parse(folderUri)
        if (resolver.persistedUriPermissions.none { it.uri == tree && it.isReadPermission && it.isWritePermission }) {
            throw BackupFolderException(KeyboardApp.getString(R.string.err_folder_permission_lost))
        }
        return try {
            val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            action(tree, backupFolder(tree, root))
        } catch (_: SecurityException) {
            throw BackupFolderException(KeyboardApp.getString(R.string.err_folder_access_denied))
        }
    }

    // Folder cadangan otomatis: <folder pilihan>/keyboard_backup_vxenc. Dibuat jika belum ada, tanpa penomoran.
    private fun backupFolder(tree: Uri, root: Uri): Uri {
        findChildId(tree, root, DeviceDictionaryBackupManager.BACKUP_FOLDER_NAME)?.let {
            return DocumentsContract.buildDocumentUriUsingTree(tree, it)
        }
        DocumentsContract.createDocument(
            resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, DeviceDictionaryBackupManager.BACKUP_FOLDER_NAME
        )?.let { return it }
        // Pembuatan gagal: cek lagi, mungkin folder sudah ada sehingga tidak perlu dibuat ulang.
        findChildId(tree, root, DeviceDictionaryBackupManager.BACKUP_FOLDER_NAME)?.let {
            return DocumentsContract.buildDocumentUriUsingTree(tree, it)
        }
        throw BackupFolderException(KeyboardApp.getString(R.string.err_folder_create))
    }

    private fun InputStream.readBounded(): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var size = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) return output.toByteArray()
            size += read
            require(size <= BackupCodec.MAX_FILE) { KeyboardApp.getString(R.string.err_file_too_large) }
            output.write(buffer, 0, read)
        }
    }

    private companion object {
        const val PREVIOUS = ".keyboard-prev.vxenc"
        const val STAGED = ".keyboard-stage.vxenc"
        const val TAG = "DeviceBackup"
        const val LIST_ATTEMPTS = 3
        const val LIST_RETRY_MS = 300L
    }
}

internal data class LocalBackupSnapshot(
    val entries: List<PersonalDictionaryEntry>,
    val folders: List<String>,
    val lastSyncedAt: Long,
    val entriesRevision: String?,
    val foldersRevision: String?
)

sealed interface DeviceSyncResult {
    data object Locked : DeviceSyncResult
    data class Synced(val message: String) : DeviceSyncResult
    data class Error(val message: String) : DeviceSyncResult
}

class DeviceDictionaryBackupManager(
    private val settingsRepository: SettingsRepository,
    private val storage: DeviceBackupStorage,
    private val passwordCipher: BackupPasswordCipher = BackupPasswordVault
) {
    private val mutex = Mutex()
    private var key: ByteArray? = null

    suspend fun unlockAndSync(password: String): DeviceSyncResult = mutex.withLock {
        clearPassword()
        if (!BackupCodec.isValidPassword(password)) return@withLock DeviceSyncResult.Error(KeyboardApp.getString(R.string.err_password_empty))
        unlockWith(BackupCodec.trimPassword(password))
    }

    /** Dipakai saat aplikasi dibuka: memakai kata sandi tersimpan di perangkat. */
    suspend fun autoUnlock(): DeviceSyncResult = mutex.withLock {
        clearPassword()
        val stored = settingsRepository.getDeviceBackupPasswordCipher().orEmpty()
        if (stored.isEmpty()) return@withLock DeviceSyncResult.Locked
        val password = withContext(Dispatchers.IO) { passwordCipher.decryptOrNull(stored) }
        // Kunci Keystore hilang atau nilai rusak: kata sandi tersimpan tidak berguna lagi.
        if (password == null || !BackupCodec.isValidPassword(password)) {
            settingsRepository.saveDeviceBackupPassword(null)
            return@withLock DeviceSyncResult.Locked
        }
        unlockWith(BackupCodec.trimPassword(password))
    }

    suspend fun forgetPassword() = mutex.withLock {
        clearPassword()
        settingsRepository.saveDeviceBackupPassword(null)
    }

    private suspend fun unlockWith(password: String): DeviceSyncResult {
        val candidate = password.toByteArray(Charsets.UTF_8)
        try {
            return sync(candidate).also {
                if (it is DeviceSyncResult.Synced) {
                    key = candidate
                    settingsRepository.saveDeviceBackupPassword(
                        withContext(Dispatchers.IO) { passwordCipher.encrypt(password) }
                    )
                }
            }
        } finally {
            if (key !== candidate) candidate.fill(0)
        }
    }

    suspend fun syncNow(): DeviceSyncResult = mutex.withLock {
        val password = key ?: return@withLock DeviceSyncResult.Locked
        sync(password).also { if (it is DeviceSyncResult.Error) clearPassword() }
    }

    suspend fun lock() = mutex.withLock { clearPassword() }

    suspend fun selectFolder(treeUri: String) = mutex.withLock {
        clearPassword()
        val previous = settingsRepository.getCurrentSyncLocalState().deviceBackupTreeUri
        settingsRepository.saveDeviceBackupTreeUri(treeUri)
        if (previous.isNotEmpty() && previous != treeUri) runCatching { storage.release(previous) }
        Unit
    }

    private fun clearPassword() {
        key?.fill(0)
        key = null
    }

    private suspend fun sync(password: ByteArray): DeviceSyncResult = withContext(Dispatchers.IO) {
        try {
            val folder = settingsRepository.getCurrentSyncLocalState().deviceBackupTreeUri
            val existing = storage.read(folder)
            // Authenticate and validate the entire file before changing local data or replacing the file.
            val remote = existing?.let { decodeRemote(it, password) }
            val now = System.currentTimeMillis()
            // Pembersihan tombstone tiap 10 hari. Berkas lama dibersihkan dulu supaya merge tidak mengembalikannya.
            val cleanup = settingsRepository.isTombstoneCleanupDue(now)
            val remoteForMerge = if (cleanup && remote != null) {
                remote.copy(entries = remote.entries.filterNot { SettingsRepository.isTombstoneExpired(it.entry, now) })
            } else remote
            val local = settingsRepository.mergeVxencBackup(remoteForMerge)
            val localForFile = if (cleanup) {
                local.entries.filterNot { SettingsRepository.isTombstoneExpired(it, now) }
            } else local.entries
            val entries = localForFile.map(PortableBackupEntry::fromLocal).sortedBy { it.entry.id }
            // Dibandingkan dengan berkas asli, sehingga tombstone kedaluwarsa di berkas memicu penulisan ulang.
            val changed = remote == null || local.folders != remote.folders || entries != remote.entries.sortedBy { it.entry.id }
            val updatedAt = maxOf(System.currentTimeMillis(), local.lastSyncedAt, remote?.updatedAtMillis ?: 0)
            if (changed) {
                val payload = VxencBackupPayload(updatedAt, local.folders, entries)
                storage.replace(folder, BackupCodec.encode(payload.encode(), password), existing)
            }
            // Hanya setelah berkas berhasil ditulis, tombstone kedaluwarsa dibuang dari data lokal.
            if (cleanup) settingsRepository.purgeExpiredTombstones(now)
            val message = when {
                existing == null -> KeyboardApp.getString(R.string.sync_created)
                changed -> KeyboardApp.getString(R.string.sync_updated)
                else -> KeyboardApp.getString(R.string.sync_up_to_date)
            }
            settingsRepository.markVxencSynced(local, if (changed) updatedAt else requireNotNull(remote).updatedAtMillis, message)
            DeviceSyncResult.Synced(message)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = when (e) {
                is BackupFolderException, is BackupCodec.AuthenticationException, is UnreadableBackupException -> e.message
                is IllegalStateException, is IllegalArgumentException -> e.message?.takeIf { message ->
                    SAFE_ERRORS.any { KeyboardApp.getString(it) == message }
                }
                else -> null
            }
            // Kata sandi tersimpan tidak bisa dipakai lagi (salah, atau berkas bukan VXENC): hapus agar
            // tidak terus dicoba otomatis. Error folder atau izin tidak menghapus kata sandi.
            if (e is BackupCodec.AuthenticationException || e is UnreadableBackupException) {
                settingsRepository.saveDeviceBackupPassword(null)
            }
            DeviceSyncResult.Error(message ?: KeyboardApp.getString(R.string.err_sync_generic))
        }
    }

    private fun decodeRemote(file: ByteArray, password: ByteArray): VxencBackupPayload {
        val json = try {
            BackupCodec.decode(file, password)
        } catch (e: IllegalArgumentException) {
            throw UnreadableBackupException(KeyboardApp.getString(R.string.err_not_readable_vxenc))
        }
        return VxencBackupPayload.decode(json)
    }

    companion object {
        const val FILE_NAME = "keyboard.vxenc"
        // Nama folder = nama apk + jenis file + format file.
        const val BACKUP_FOLDER_NAME = "keyboard_backup_vxenc"
        // Lokasi awal pemilih folder: /storage/emulated/0/documents.
        const val DOCUMENTS_VOLUME_ID = "primary:Documents"
        private const val AUTHORITY = "com.android.externalstorage.documents"
        // Pesan dari kode sendiri yang boleh ditampilkan. Dibandingkan dengan teks resource bahasa aktif.
        private val SAFE_ERRORS = setOf(
            R.string.err_seed_unreadable,
            R.string.err_changed_outside,
            R.string.err_vxenc_unsupported,
            R.string.err_not_vxenc_v1,
            R.string.err_vxenc_algorithm,
            R.string.err_vxenc_params,
            R.string.err_file_too_large,
            R.string.err_data_too_large,
            R.string.err_backup_id_conflict_a2f
        )

        fun folderPath(treeUri: String): String? = runCatching {
            val uri = Uri.parse(treeUri)
            require(uri.scheme == "content" && uri.authority == AUTHORITY && DocumentsContract.isTreeUri(uri))
            val id = DocumentsContract.getTreeDocumentId(uri)
            val colon = id.indexOf(':')
            require(colon > 0)
            val volume = id.substring(0, colon)
            val segments = id.substring(colon + 1).split('/').filter { it.isNotEmpty() }
            require(segments.none { it == "." || it == ".." })
            val relative = segments.joinToString("/")
            if (volume == "primary") {
                relative.ifEmpty { KeyboardApp.getString(R.string.storage_internal) }
            } else {
                KeyboardApp.getString(R.string.storage_sd_card, volume) + if (relative.isEmpty()) "" else "/$relative"
            }
        }.getOrNull()

        fun isValidFolderTreeUri(treeUri: String): Boolean = folderPath(treeUri) != null
    }
}
