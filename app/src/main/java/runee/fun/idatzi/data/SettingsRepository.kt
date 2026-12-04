package runee.fun.idatzi.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import runee.fun.idatzi.IdatziApp
import runee.fun.idatzi.R
import runee.fun.idatzi.model.ClipboardItem
import runee.fun.idatzi.model.KeyboardHeightPreset
import runee.fun.idatzi.model.KeyboardLanguage
import runee.fun.idatzi.model.KeyboardSettings
import runee.fun.idatzi.model.PersonalDictionaryEntry
import runee.fun.idatzi.model.SyncLocalState
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.util.UUID

val Context.idatziDataStore: DataStore<Preferences> by preferencesDataStore(name = "idatzi_prefs")

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val clipboardStore: ClipboardBackingStore = ClipboardMemory.store
) {

    constructor(context: Context) : this(
        dataStore = context.applicationContext.idatziDataStore
    ) {
        // Versi lama menyimpan papan klip ke SQLite. Hapus sisa berkasnya.
        runCatching { context.applicationContext.deleteDatabase(LEGACY_CLIPBOARD_DB_NAME) }
    }

    private val moshi: Moshi = Moshi.Builder().build()

    private val dictListType = Types.newParameterizedType(List::class.java, PersonalDictionaryEntry::class.java)
    private val dictListAdapter = moshi.adapter<List<PersonalDictionaryEntry>>(dictListType)

    private object Keys {
        val HEIGHT_PRESET = stringPreferencesKey("height_preset")
        val FLOATING_MODE_ENABLED = booleanPreferencesKey("floating_mode_enabled")
        val FLOATING_POS_X = floatPreferencesKey("floating_pos_x")
        val FLOATING_POS_Y = floatPreferencesKey("floating_pos_y")
        val HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
        val CLIPBOARD_HISTORY = booleanPreferencesKey("clipboard_history")
        val SERIF_MIRING_ENABLED = booleanPreferencesKey("serif_miring_enabled")
        val SWAP_PERIOD_COMMA = booleanPreferencesKey("swap_period_comma")
        val SWAP_SYMBOL_PANELS = booleanPreferencesKey("swap_symbol_panels")
        val SETTINGS_UPDATED_AT = longPreferencesKey("settings_updated_at")

        val DICTIONARY_JSON = stringPreferencesKey("dictionary_json")
        val FOLDERS_JSON = stringPreferencesKey("dictionary_folders_json")
        val FOLDER_RENAME_V2_DONE = booleanPreferencesKey("folder_rename_v2_done")
        val NUM_SHORTCUT_CLEARED_V1 = booleanPreferencesKey("num_shortcut_cleared_v1")
        val A2F_SHORTCUT_V3_DONE = booleanPreferencesKey("a2f_shortcut_v3_done")
        val KRED_DOMAIN_V4_DONE = booleanPreferencesKey("kred_domain_v4_done")
        val GM_RETIRED_V5_DONE = booleanPreferencesKey("gm_retired_v5_done")
        val SHORTCUT_LABEL_V6_DONE = booleanPreferencesKey("shortcut_label_v6_done")
        val PW_SHARED_SHORTCUT_V7_DONE = booleanPreferencesKey("pw_shared_shortcut_v7_done")
        val FRASA_V8_DONE = booleanPreferencesKey("frasa_v8_done")
        val A2F_EMAIL_V9_DONE = booleanPreferencesKey("a2f_email_v9_done")
        val KRED_LETTER_V10_DONE = booleanPreferencesKey("kred_letter_v10_done")
        val WEB_RETIRED_V11_DONE = booleanPreferencesKey("web_retired_v11_done")
        val PERSONALITY_JSON = stringPreferencesKey("suggestion_personality_json")
        val CLIPBOARD_REVISION = longPreferencesKey("clipboard_revision")
        val DISMISSED_CLIPBOARD_ID = stringPreferencesKey("dismissed_clipboard_id")
        val DISMISSED_CLIPBOARD_SIGNATURE = stringPreferencesKey("dismissed_clipboard_signature")

        val LAST_SYNCED_AT = longPreferencesKey("vxenc_last_synced_at")
        val LAST_TOMBSTONE_CLEANUP_AT = longPreferencesKey("last_tombstone_cleanup_at")
        val LAST_SYNC_MESSAGE = stringPreferencesKey("vxenc_last_sync_message")
        val DEVICE_BACKUP_TREE_URI = stringPreferencesKey("device_backup_tree_uri")
        val DEVICE_BACKUP_PASSWORD_CIPHER = stringPreferencesKey("device_backup_password_cipher")
        val PENDING_CHANGES = booleanPreferencesKey("pending_changes")
    }

    private val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
    private val stringListAdapter = moshi.adapter<List<String>>(stringListType)

    val settingsFlow: Flow<KeyboardSettings> = dataStore.data
        .map { prefs ->
            KeyboardSettings(
                heightPreset = KeyboardHeightPreset.fromName(prefs[Keys.HEIGHT_PRESET]).name,
                floatingModeEnabled = prefs[Keys.FLOATING_MODE_ENABLED] ?: false,
                floatingPosX = (prefs[Keys.FLOATING_POS_X] ?: 0.5f).coerceIn(0f, 1f),
                floatingPosY = (prefs[Keys.FLOATING_POS_Y] ?: 0.85f).coerceIn(0f, 1f),
                hapticEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
                clipboardHistoryEnabled = prefs[Keys.CLIPBOARD_HISTORY] ?: true,
                serifMiringEnabled = prefs[Keys.SERIF_MIRING_ENABLED] ?: false,
                swapPeriodCommaEnabled = prefs[Keys.SWAP_PERIOD_COMMA] ?: false,
                swapSymbolPanelsEnabled = prefs[Keys.SWAP_SYMBOL_PANELS] ?: false,
                updatedAtMillis = prefs[Keys.SETTINGS_UPDATED_AT] ?: 0L
            )
        }
        .distinctUntilChanged()

    val dictionaryFlow: Flow<List<PersonalDictionaryEntry>> = dataStore.data
        .onEach { prefs ->
            if (prefs[Keys.FOLDER_RENAME_V2_DONE] != true) migrateFolderNamesV2()
            if (prefs[Keys.NUM_SHORTCUT_CLEARED_V1] != true) clearNumShortcutsV1()
            if (prefs[Keys.A2F_SHORTCUT_V3_DONE] != true) migrateA2fShortcutsV3()
            if (prefs[Keys.KRED_DOMAIN_V4_DONE] != true) migrateKredShortcutsV4()
            if (prefs[Keys.GM_RETIRED_V5_DONE] != true) migrateGmailFolderRetiredV5()
            if (prefs[Keys.SHORTCUT_LABEL_V6_DONE] != true) migrateShortcutLabelV6()
            if (prefs[Keys.PW_SHARED_SHORTCUT_V7_DONE] != true) migratePwSharedShortcutV7()
            if (prefs[Keys.FRASA_V8_DONE] != true) migrateFrasaFolderV8()
            if (prefs[Keys.A2F_EMAIL_V9_DONE] != true) migrateA2fEmailShortcutsV9()
            if (prefs[Keys.KRED_LETTER_V10_DONE] != true) migrateKredEmailShortcutsV10()
            if (prefs[Keys.WEB_RETIRED_V11_DONE] != true) migrateWebFolderRetiredV11()
        }
        .map { prefs -> prefs[Keys.DICTIONARY_JSON] }
        .distinctUntilChanged()
        .map { raw ->
            val list = if (raw.isNullOrBlank()) {
                defaultDictionaryEntries()
            } else {
                runCatching { dictListAdapter.fromJson(raw) }.getOrNull() ?: defaultDictionaryEntries()
            }.map { entry ->
                val normalizedFolder = normalizeFolderPath(entry.folder)
                if (normalizedFolder == entry.folder) entry else entry.copy(folder = normalizedFolder)
            }
            java.util.Collections.unmodifiableList(list)
        }

    val foldersFlow: Flow<List<String>> = dataStore.data
        .map { prefs -> prefs[Keys.FOLDERS_JSON] to prefs[Keys.DICTIONARY_JSON] }
        .distinctUntilChanged()
        .map { (rawFolders, rawDict) ->
            val explicit = parseFolderList(rawFolders)
            val entries = parseDictionaryList(rawDict)
            val normalized = normalizeOrderedFolders(explicit, entries)
            java.util.Collections.unmodifiableList(normalized)
        }

    val clipboardFlow: Flow<List<ClipboardItem>> = dataStore.data
        .map { prefs -> prefs[Keys.CLIPBOARD_REVISION] ?: 0L }
        .distinctUntilChanged()
        .map {
            withContext(Dispatchers.IO) {
                runCatching { clipboardStore.getPreviews(ClipboardMemory.HISTORY_LIMIT) }
                    .getOrDefault(emptyList())
            }
        }

    val dismissedClipboardIdFlow: Flow<String?> = dataStore.data
        .map { prefs -> prefs[Keys.DISMISSED_CLIPBOARD_ID]?.takeIf { it.isNotBlank() } }
        .distinctUntilChanged()

    val dismissedClipboardSignatureFlow: Flow<String?> = dataStore.data
        .map { prefs -> prefs[Keys.DISMISSED_CLIPBOARD_SIGNATURE]?.takeIf { it.isNotBlank() } }
        .distinctUntilChanged()

    val syncLocalStateFlow: Flow<SyncLocalState> = dataStore.data
        .map { prefs ->
            SyncLocalState(
                lastSyncedAtMillis = prefs[Keys.LAST_SYNCED_AT] ?: 0L,
                lastSyncMessage = prefs[Keys.LAST_SYNC_MESSAGE] ?: IdatziApp.getString(R.string.sync_never),
                deviceBackupTreeUri = prefs[Keys.DEVICE_BACKUP_TREE_URI] ?: "",
                pendingChanges = prefs[Keys.PENDING_CHANGES] ?: false,
                hasSavedBackupPassword = !prefs[Keys.DEVICE_BACKUP_PASSWORD_CIPHER].isNullOrEmpty()
            )
        }
        .distinctUntilChanged()

    suspend fun getCurrentSettings(): KeyboardSettings = settingsFlow.first()

    suspend fun getCurrentDictionary(): List<PersonalDictionaryEntry> = dictionaryFlow.first()

    suspend fun getCurrentFolders(): List<String> = foldersFlow.first()

    suspend fun getCurrentSyncLocalState(): SyncLocalState = syncLocalStateFlow.first()

    /** Sekali jalan: folder num tidak punya pintasan otomatis, jadi pintasan num otomatis yang lama dikosongkan. */
    private suspend fun clearNumShortcutsV1() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.NUM_SHORTCUT_CLEARED_V1] == true) return@edit
            val raw = prefs[Keys.DICTIONARY_JSON]
            if (!raw.isNullOrBlank()) {
                val list = parseDictionaryList(raw)
                var changed = 0
                val updated = list.map { e ->
                    if (!e.deleted && normalizeFolderPath(e.folder) == FOLDER_NOMOR && e.shortcut.isNotEmpty()) {
                        changed++
                        e.copy(shortcut = "", updatedAtMillis = now)
                    } else e
                }
                if (changed > 0) {
                    prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updated)
                    prefs[Keys.PENDING_CHANGES] = true
                }
            }
            prefs[Keys.NUM_SHORTCUT_CLEARED_V1] = true
        }
    }

    /**
     * Sekali jalan: pintasan A2F pindah ke format `aut` + domain utama (autgoogle; dulu autgoogle.com).
     * Hanya entri A2F yang dibuat ulang; folder lain tidak disentuh.
     */
    private suspend fun migrateA2fShortcutsV3() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.A2F_SHORTCUT_V3_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val changed = regenerateAutoShortcutsIn(list, now, setOf(FOLDER_A2F))
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.A2F_SHORTCUT_V3_DONE] = true
        }
    }

    /**
     * Sekali jalan: pintasan A2F dapat huruf pertama email (autgoogle -> autgooglea).
     * Pintasan lama tidak dipertahankan; hanya entri A2F yang dibuat ulang.
     */
    private suspend fun migrateA2fEmailShortcutsV9() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.A2F_EMAIL_V9_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val changed = regenerateAutoShortcutsIn(list, now, setOf(FOLDER_A2F))
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.A2F_EMAIL_V9_DONE] = true
        }
    }

    /**
     * Sekali jalan: folder gm dihapus. Entri aktif di gm dipindah ke Sampah (asal = gm) supaya bisa dipulihkan.
     * Folder gm dibuang dari daftar folder. Entri yang diubah dapat updatedAtMillis baru supaya ikut sync.
     */
    private suspend fun migrateGmailFolderRetiredV5() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.GM_RETIRED_V5_DONE] == true) return@edit
            val raw = prefs[Keys.DICTIONARY_JSON]
            if (!raw.isNullOrBlank()) {
                // Dibaca mentah (bukan lewat parseDictionaryList) supaya perubahan terdeteksi dan tersimpan.
                val list = runCatching { dictListAdapter.fromJson(raw) }.getOrNull().orEmpty()
                var changed = false
                val updated = list.map { e ->
                    val moved = migrateRetiredFolderEntry(e, now)
                    if (moved !== e) {
                        changed = true
                        moved
                    } else {
                        e
                    }
                }
                if (changed) {
                    prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updated)
                    prefs[Keys.PENDING_CHANGES] = true
                }
            }
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(
                normalizeOrderedFolders(parseFolderList(prefs[Keys.FOLDERS_JSON]), parseDictionaryList(prefs[Keys.DICTIONARY_JSON]))
            )
            prefs[Keys.GM_RETIRED_V5_DONE] = true
        }
    }

    /** Sekali jalan: pintasan aut dan kred memakai nama domain tanpa TLD (autgoogle, kredgithub). */
    private suspend fun migrateShortcutLabelV6() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.SHORTCUT_LABEL_V6_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val changed = regenerateAutoShortcutsIn(list, now, setOf(FOLDER_A2F, FOLDER_KREDENSIAL))
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.SHORTCUT_LABEL_V6_DONE] = true
        }
    }

    private suspend fun migratePwSharedShortcutV7() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.PW_SHARED_SHORTCUT_V7_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val changed = regenerateAutoShortcutsIn(list, now, setOf(FOLDER_KATA_SANDI))
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.PW_SHARED_SHORTCUT_V7_DONE] = true
        }
    }

    /**
     * Sekali jalan: folder utama `frasa` (BIP39). Entri lama di folder kustom bernama frasa
     * kini ikut folder utama. Frasa yang valid dienkripsi (judul = kata pertama, pintasan dibuat ulang).
     * Entri yang bukan frasa valid dipindah ke Sampah tanpa asal, supaya tidak ada data yang hilang diam-diam.
     */
    private suspend fun migrateFrasaFolderV8() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.FRASA_V8_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            var changed = 0
            for (i in list.indices) {
                val e = list[i]
                if (e.deleted || normalizeFolderPath(e.folder) != FOLDER_FRASA) continue
                val phrase = Bip39.normalizePhrase(e.word.substringBefore('\n'))
                list[i] = if (Bip39.isValidPhrase(phrase)) {
                    e.copy(
                        word = Bip39.firstWord(phrase),
                        shortcut = autoShortcut(FOLDER_FRASA, Bip39.firstWord(phrase)),
                        secretCipher = SecretVault.encryptSecret(phrase),
                        updatedAtMillis = now
                    )
                } else {
                    e.copy(folder = FOLDER_SAMPAH, trashedFrom = "", shortcut = "", secretCipher = "", updatedAtMillis = now)
                }
                changed++
            }
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.FRASA_V8_DONE] = true
        }
    }

    /**
     * Sekali jalan: pintasan kredensial pindah ke `kred` + domain utama website (dulu kredgithub.com, sekarang kredgithub).
     * Entri lama tanpa website tidak punya pintasan lagi, tetapi tetap ada dan tetap bisa dilihat lewat "kred".
     */
    private suspend fun migrateKredShortcutsV4() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.KRED_DOMAIN_V4_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val changed = regenerateAutoShortcutsIn(list, now, setOf(FOLDER_KREDENSIAL))
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.KRED_DOMAIN_V4_DONE] = true
        }
    }

    /**
     * Sekali jalan: pintasan kredensial dapat huruf pertama email (kredgithub -> kredgithubb), sama seperti aut.
     * Hanya entri kred yang dibuat ulang. Pintasan kredensial lama tanpa huruf tetap bisa dicari lewat domain saja.
     */
    private suspend fun migrateKredEmailShortcutsV10() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.KRED_LETTER_V10_DONE] == true) return@edit
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val changed = regenerateAutoShortcutsIn(list, now, setOf(FOLDER_KREDENSIAL))
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
            prefs[Keys.KRED_LETTER_V10_DONE] = true
        }
    }

    /**
     * Sekali jalan: folder web dihapus. Entri aktif di web dipindah ke Sampah (asal = web) supaya bisa dipulihkan
     * dan ikut dihapus otomatis setelah 10 hari. Entri yang dipindah dapat updatedAtMillis baru supaya ikut sync.
     */
    private suspend fun migrateWebFolderRetiredV11() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.WEB_RETIRED_V11_DONE] == true) return@edit
            val raw = prefs[Keys.DICTIONARY_JSON]
            if (!raw.isNullOrBlank()) {
                // Dibaca mentah (bukan lewat parseDictionaryList) supaya perubahan terdeteksi dan tersimpan.
                val list = runCatching { dictListAdapter.fromJson(raw) }.getOrNull().orEmpty()
                var changed = false
                val updated = list.map { e ->
                    val moved = migrateRetiredFolderEntry(e, now)
                    if (moved !== e) {
                        changed = true
                        moved
                    } else {
                        e
                    }
                }
                if (changed) {
                    prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updated)
                    prefs[Keys.PENDING_CHANGES] = true
                }
            }
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(
                normalizeOrderedFolders(parseFolderList(prefs[Keys.FOLDERS_JSON]), parseDictionaryList(prefs[Keys.DICTIONARY_JSON]))
            )
            prefs[Keys.WEB_RETIRED_V11_DONE] = true
        }
    }

    /**
     * Sekali jalan: ganti nama folder tersimpan ke kode pendek, buat ulang pintasan otomatis,
     * dan tandai entri yang berubah (updatedAtMillis baru) supaya ikut sync.
     * Folder kustom yang bentrok dengan nama baru tidak digabung otomatis; hanya dicatat di log.
     */
    private suspend fun migrateFolderNamesV2() {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            if (prefs[Keys.FOLDER_RENAME_V2_DONE] == true) return@edit
            val rawList: List<PersonalDictionaryEntry> = prefs[Keys.DICTIONARY_JSON]?.takeIf { it.isNotBlank() }
                ?.let { runCatching { dictListAdapter.fromJson(it) }.getOrNull() }
                .orEmpty()
            val rawFolders = parseFolderList(prefs[Keys.FOLDERS_JSON])
            val clashes = customFoldersClashingWithPrimary(rawFolders + rawList.map { it.folder })
            if (clashes.isNotEmpty()) {
                android.util.Log.w("SettingsRepository", "Folder kustom bentrok dengan folder utama baru: $clashes")
            }
            val migrated = rawList.map { e ->
                val norm = normalizeFolderPath(e.folder)
                if (norm == e.folder) e else e.copy(folder = norm, updatedAtMillis = now)
            }.toMutableList()
            regenerateAutoShortcutsIn(migrated, now)
            val changedCount = migrated.indices.count { migrated[it] != rawList[it] }
            if (rawList.isNotEmpty()) prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(migrated)
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(normalizeOrderedFolders(rawFolders, migrated))
            if (changedCount > 0) prefs[Keys.PENDING_CHANGES] = true
            prefs[Keys.FOLDER_RENAME_V2_DONE] = true
        }
    }

    private fun parseDictionaryList(raw: String?): List<PersonalDictionaryEntry> {
        val list = if (raw.isNullOrBlank()) {
            defaultDictionaryEntries()
        } else {
            runCatching { dictListAdapter.fromJson(raw) }.getOrNull() ?: defaultDictionaryEntries()
        }
        return dedupeById(list).map { entry ->
            val moved = migrateRetiredFolderEntry(entry, entry.updatedAtMillis)
            val norm = normalizeFolderPath(moved.folder)
            if (norm == moved.folder) moved else moved.copy(folder = norm)
        }
    }

    /**
     * ID entri harus unik: LazyColumn memakai ID sebagai kunci dan crash jika ada dua kunci sama.
     * Data yang rusak (duplikat ID) dirapikan di sini: dipertahankan versi yang paling baru.
     */
    private fun dedupeById(list: List<PersonalDictionaryEntry>): List<PersonalDictionaryEntry> {
        if (list.map { it.id }.toSet().size == list.size) return list
        val byId = LinkedHashMap<String, PersonalDictionaryEntry>(list.size)
        for (item in list) {
            val existing = byId[item.id]
            if (existing == null || shouldUseBackupEntry(existing, item)) byId[item.id] = item
        }
        return byId.values.toList()
    }

    private fun parseFolderList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { stringListAdapter.fromJson(raw) }.getOrNull().orEmpty()
    }

    suspend fun updateSettings(
        markPendingSync: Boolean = true,
        transform: (KeyboardSettings) -> KeyboardSettings
    ): KeyboardSettings {
        val now = System.currentTimeMillis()
        var result = getCurrentSettings()
        dataStore.edit { prefs ->
            val current = KeyboardSettings(
                heightPreset = KeyboardHeightPreset.fromName(prefs[Keys.HEIGHT_PRESET]).name,
                floatingModeEnabled = prefs[Keys.FLOATING_MODE_ENABLED] ?: false,
                floatingPosX = (prefs[Keys.FLOATING_POS_X] ?: 0.5f).coerceIn(0f, 1f),
                floatingPosY = (prefs[Keys.FLOATING_POS_Y] ?: 0.85f).coerceIn(0f, 1f),
                hapticEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
                clipboardHistoryEnabled = prefs[Keys.CLIPBOARD_HISTORY] ?: true,
                serifMiringEnabled = prefs[Keys.SERIF_MIRING_ENABLED] ?: false,
                swapPeriodCommaEnabled = prefs[Keys.SWAP_PERIOD_COMMA] ?: false,
                swapSymbolPanelsEnabled = prefs[Keys.SWAP_SYMBOL_PANELS] ?: false,
                updatedAtMillis = prefs[Keys.SETTINGS_UPDATED_AT] ?: 0L
            )
            val updated = transform(current).copy(
                updatedAtMillis = if (markPendingSync) now else current.updatedAtMillis
            )
            result = updated
            writeSettingsToPrefs(prefs, updated)
        }
        return result
    }

    suspend fun upsertDictionaryEntry(
        word: String,
        shortcut: String,
        language: String,
        existingId: String? = null,
        folder: String = "",
        secretCipher: String? = null,
        email: String = "",
        website: String = "",
        frasaPhrase: String? = null
    ) {
        val now = System.currentTimeMillis()
        val trimmedWord = word.trim()
        val trimmedShortcut = shortcut.trim().lowercase(Locale.ROOT)
        val normalizedFolder = normalizeFolderPath(folder)
        val cleanEmail = email.trim()
        val cleanSite = normalizeWebsiteDomain(website)
        dataStore.edit { prefs ->
            val current = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
            val existing = existingId?.let { id -> current.firstOrNull { it.id == id && !it.deleted } }
            val id = existingId ?: UUID.randomUUID().toString().take(12)
            // Folder entri yang sudah ada tetap sama saat diedit.
            val targetFolder = existing?.let { normalizeFolderPath(it.folder) } ?: normalizedFolder
            require(targetFolder != FOLDER_SAMPAH) { IdatziApp.getString(R.string.err_trashed_restore_first) }
            require(targetFolder !in FOLDER_DIHAPUS) { IdatziApp.getString(R.string.err_folder_deleted) }
            val isA2f = targetFolder == FOLDER_A2F
            val isKred = targetFolder == FOLDER_KREDENSIAL
            val isFrasa = targetFolder == FOLDER_FRASA

            val wordStored: String
            var cipher = ""
            if (isFrasa) {
                // Judul = kata pertama frasa (tetap) + label opsional. Frasa hanya disimpan terenkripsi.
                val label = trimmedWord.replace('\n', ' ').trim()
                if (existing == null) {
                    val phrase = Bip39.normalizePhrase(frasaPhrase.orEmpty())
                    require(Bip39.isValidPhrase(phrase)) { IdatziApp.getString(R.string.err_phrase_min, Bip39.MIN_PHRASE_WORDS) }
                    val first = Bip39.firstWord(phrase)
                    wordStored = if (label.isEmpty()) first else "$first\n$label"
                    cipher = SecretVault.encryptSecret(phrase)
                    val dupKey = frasaPhraseKey(phrase)
                    require(current.none { other ->
                        other.id != id && !other.deleted && normalizeFolderPath(other.folder) == FOLDER_FRASA &&
                            frasaPhraseOf(other)?.let { frasaPhraseKey(it) } == dupKey
                    }) { IdatziApp.getString(R.string.err_phrase_exists) }
                } else {
                    // Frasa dan kata pertama terkunci; hanya label yang bisa diubah.
                    require(frasaPhrase == null) { IdatziApp.getString(R.string.err_phrase_locked) }
                    require(existing.secretCipher.isNotBlank()) { IdatziApp.getString(R.string.phrase_unreadable) }
                    wordStored = existing.word.substringBefore('\n').let { first ->
                        if (label.isEmpty()) first else "$first\n$label"
                    }
                    cipher = existing.secretCipher
                }
            } else if (isA2f) {
                require(cleanSite.isNotBlank()) { IdatziApp.getString(R.string.err_a2f_site_required) }
                if (existing == null) {
                    require(EMAIL_REGEX.matches(cleanEmail)) { IdatziApp.getString(R.string.err_a2f_email_required) }
                    require(!secretCipher.isNullOrBlank() && SecretVault.decryptOrNull(secretCipher) != null) { IdatziApp.getString(R.string.err_a2f_seed_required) }
                    wordStored = "$cleanEmail\n$cleanSite"
                    cipher = secretCipher
                } else {
                    // Website hanya bisa diisi selama masih kosong; setelah itu terkunci.
                    // Email dan seed tetap dari entri asli.
                    require(secretCipher == null) { IdatziApp.getString(R.string.err_a2f_seed_locked) }
                    val savedSite = normalizeWebsiteDomain(existing.word.split('\n').getOrElse(1) { "" })
                    require(savedSite.isBlank() || savedSite == cleanSite) { IdatziApp.getString(R.string.err_a2f_site_locked) }
                    wordStored = "${existing.word.substringBefore('\n')}\n$cleanSite"
                    cipher = existing.secretCipher
                }
            } else if (isKred && existing == null) {
                require(trimmedWord.isNotEmpty()) { IdatziApp.getString(R.string.err_word_required) }
                require(cleanSite.isNotBlank()) { IdatziApp.getString(R.string.err_cred_site_required) }
                require(EMAIL_REGEX.matches(cleanEmail)) { IdatziApp.getString(R.string.err_cred_email_required) }
                // Kata, domain utama, dan email disimpan bersama: "kata\ndomain\nemail".
                wordStored = "$trimmedWord\n$cleanSite\n$cleanEmail"
            } else if (existing != null && normalizeFolderPath(existing.folder) !in OPEN_FIELD_FOLDERS) {
                // Entri tersimpan terkunci (termasuk kred lama tanpa website).
                wordStored = existing.word
            } else {
                // Folder site: awalan https://, http://, www. dibuang.
                wordStored = if (targetFolder == FOLDER_SITUS) stripSitePrefix(trimmedWord) else trimmedWord
                require(wordStored.isNotEmpty()) { IdatziApp.getString(R.string.err_word_required) }
            }

            // Filter duplikat: entri baru (atau kata yang diubah) tidak boleh sama dengan entri aktif.
            // Frasa dicek lewat isi frasa di blok di atas, bukan judulnya.
            if (!isFrasa && (existing == null || wordStored != existing.word)) {
                val dupKey = duplicateKey(wordStored, targetFolder)
                require(current.none { other ->
                    other.id != id && !other.deleted && normalizeFolderPath(other.folder) != FOLDER_SAMPAH &&
                        duplicateKey(other.word, other.folder) == dupKey
                }) { IdatziApp.getString(R.string.err_entry_exists) }
            }

            val automatic = isShortcutLockedFolder(targetFolder)
            val finalShortcut = if (automatic) autoShortcut(targetFolder, wordStored) else trimmedShortcut
            if (isA2f) require(finalShortcut.isNotEmpty()) { IdatziApp.getString(R.string.err_a2f_shortcut_from_site) }
            val shortcutChanged = existing == null || !existing.shortcut.trim().equals(finalShortcut, ignoreCase = true)
            if (finalShortcut.isNotEmpty() && shortcutChanged && !automatic) {
                require(current.none { other ->
                    other.id != id && !other.deleted && normalizeFolderPath(other.folder) != FOLDER_SAMPAH &&
                        other.shortcut.trim().equals(finalShortcut, ignoreCase = true)
                }) { IdatziApp.getString(R.string.shortcut_used) }
            }

            val entry = PersonalDictionaryEntry(
                id = id,
                word = wordStored,
                shortcut = finalShortcut,
                folder = targetFolder,
                language = language,
                updatedAtMillis = now,
                deleted = false,
                secretCipher = if (isA2f || isFrasa) cipher else "",
                trashedFrom = ""
            )
            val updatedList = current.filterNot { it.id == id } + entry
            prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updatedList)
            val folderNames = buildList {
                if (targetFolder.isNotEmpty()) add(targetFolder)
            }
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(
                prependFoldersToStorage(
                    existingFolders = parseFolderList(prefs[Keys.FOLDERS_JSON]),
                    newFolderPaths = folderNames,
                    entries = updatedList
                )
            )
            prefs[Keys.PENDING_CHANGES] = true
        }
    }

    suspend fun createFolder(folderPath: String) {
        val normalized = normalizeFolderPath(folderPath)
        if (normalized.isEmpty() || normalized in FOLDER_DIHAPUS) return
        dataStore.edit { prefs ->
            val currentEntries = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
            val currentFolders = parseFolderList(prefs[Keys.FOLDERS_JSON])
            val updated = prependFoldersToStorage(
                existingFolders = currentFolders,
                newFolderPaths = listOf(normalized),
                entries = currentEntries
            )
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(updated)
            prefs[Keys.PENDING_CHANGES] = true
        }
    }

    suspend fun renameFolder(oldPath: String, newNameOrPath: String) {
        val normOld = normalizeFolderPath(oldPath)
        if (normOld.isEmpty() || isPrimaryFolder(normOld)) return
        val normNew = normalizeFolderPath(newNameOrPath)
        if (normNew.isEmpty() || normNew == normOld || normNew in FOLDER_DIHAPUS) return

        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val currentEntries = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
            val updatedEntries = currentEntries.map { entry ->
                val rewritten = rewriteFolderPrefix(entry.folder, normOld, normNew)
                if (rewritten != entry.folder) {
                    entry.copy(folder = rewritten, updatedAtMillis = now)
                } else {
                    entry
                }
            }
            val currentFolders = normalizeOrderedFolders(
                explicitFolders = parseFolderList(prefs[Keys.FOLDERS_JSON]),
                entries = currentEntries
            )
            val rewrittenFolders = currentFolders.map { path ->
                rewriteFolderPrefix(path, normOld, normNew)
            }
            val finalFolders = normalizeOrderedFolders(rewrittenFolders, updatedEntries)
            prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updatedEntries)
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(finalFolders)
            prefs[Keys.PENDING_CHANGES] = true
        }
    }

    /**
     * Hapus otomatis semua entri di Sampah yang sudah [TRASH_AUTO_PURGE_MILLIS] sejak dipindah ke Sampah.
     * Waktu pindah = updatedAtMillis. Ditulis sebagai tombstone supaya cadangan tidak mengembalikannya.
     * Mengembalikan jumlah entri yang dihapus.
     */
    /** True jika pembersihan tombstone terakhir sudah lewat [TOMBSTONE_CLEANUP_INTERVAL_MILLIS] (atau belum pernah). */
    suspend fun isTombstoneCleanupDue(nowMillis: Long): Boolean =
        tombstoneCleanupDue(dataStore.data.first()[Keys.LAST_TOMBSTONE_CLEANUP_AT] ?: 0L, nowMillis)

    /**
     * Buang tombstone (deleted=true) yang sudah lebih dari 10 hari dari data lokal.
     * Hanya dipanggil oleh sync cadangan setelah berkas VXENC juga dibersihkan, supaya tidak ada yang kembali.
     * Mengembalikan jumlah tombstone yang dibuang.
     */
    suspend fun purgeExpiredTombstones(nowMillis: Long = System.currentTimeMillis()): Int {
        var removed = 0
        dataStore.edit { prefs ->
            val current = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
            val kept = current.filterNot { isTombstoneExpired(it, nowMillis) }
            removed = current.size - kept.size
            if (removed > 0) prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(kept)
            prefs[Keys.LAST_TOMBSTONE_CLEANUP_AT] = nowMillis
        }
        return removed
    }

    suspend fun purgeExpiredTrash(nowMillis: Long = System.currentTimeMillis()): Int {
        var removed = 0
        dataStore.edit { prefs ->
            val current = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
            val targets = current.filter { isTrashAutoPurgeDue(it, nowMillis) }.map { it.id }.toSet()
            if (targets.isEmpty()) return@edit
            removed = targets.size
            val updated = current.map { e ->
                if (e.id in targets) {
                    PersonalDictionaryEntry(
                        id = e.id,
                        folder = FOLDER_SAMPAH,
                        updatedAtMillis = nowMillis,
                        deleted = true
                    )
                } else {
                    e
                }
            }
            prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updated)
            prefs[Keys.PENDING_CHANGES] = true
        }
        return removed
    }

    /** Hapus = pindah ke Sampah. Entri di Sampah dihapus otomatis setelah 10 hari. */
    suspend fun deleteEntriesAndFolders(
        entryIds: Set<String>,
        folderPaths: Set<String>
    ) {
        val normFolders = folderPaths
            .map(::normalizeFolderPath)
            .filter { it.isNotEmpty() && !isPrimaryFolder(it) }
            .toSet()
        if (entryIds.isEmpty() && normFolders.isEmpty()) return
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val currentEntries = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
            val updatedEntries = moveToTrash(currentEntries, entryIds, normFolders, now)
            val remainingFolders = parseFolderList(prefs[Keys.FOLDERS_JSON]).filterNot {
                normalizeFolderPath(it) in normFolders
            }
            val finalFolders = normalizeOrderedFolders(remainingFolders, updatedEntries)
            prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updatedEntries)
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(finalFolders)
            prefs[Keys.PENDING_CHANGES] = true
        }
    }

    /**
     * Generate ulang pintasan otomatis untuk semua entri aktif di folder pw, aut, dan kred.
     * Mengembalikan jumlah entri yang berubah.
     */
    suspend fun regenerateAutoShortcuts(): Int {
        val now = System.currentTimeMillis()
        var changed = 0
        dataStore.edit { prefs ->
            val list = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            changed = regenerateAutoShortcutsIn(list, now)
            if (changed > 0) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(list)
                prefs[Keys.PENDING_CHANGES] = true
            }
        }
        return changed
    }

    private fun regenerateAutoShortcutsIn(
        list: MutableList<PersonalDictionaryEntry>,
        now: Long,
        folders: Set<String> = AUTO_SHORTCUT_FOLDERS
    ): Int {
        var changed = 0
        for (i in list.indices) {
            val entry = list[i]
            if (entry.deleted || normalizeFolderPath(entry.folder) !in folders) continue
            val shortcut = autoShortcut(entry.folder, entry.word)
            if (shortcut != entry.shortcut) {
                list[i] = entry.copy(shortcut = shortcut, updatedAtMillis = now)
                changed++
            }
        }
        return changed
    }

    /** Pulihkan dari Sampah. Pintasan otomatis tetap dibagi; pintasan manual yang bentrok diberi angka. */
    suspend fun restoreFromTrash(entryIds: Set<String>) {
        if (entryIds.isEmpty()) return
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val updated = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).toMutableList()
            val restoredTargets = mutableListOf<String>()
            val activeKeys by lazy { activeTrashMatchKeys(updated) }
            for (i in updated.indices) {
                val e = updated[i]
                if (e.id !in entryIds || e.deleted || normalizeFolderPath(e.folder) != FOLDER_SAMPAH) continue
                val target = normalizeFolderPath(e.trashedFrom).let { if (it in FOLDER_DIHAPUS) "" else it }
                // Frasa tidak bisa dibaca atau sudah ada aktif di folder frasa: tetap di Sampah.
                if (target == FOLDER_FRASA) {
                    val key = frasaPhraseOf(e)?.let { frasaPhraseKey(it) } ?: continue
                    if (key in activeKeys) continue
                }
                val shortcut = if (isShortcutLockedFolder(target)) autoShortcut(target, e.word)
                else nextFreeShortcut(e.shortcut.trim().lowercase(Locale.ROOT), updated, e.id)
                updated[i] = e.copy(folder = target, trashedFrom = "", shortcut = shortcut, updatedAtMillis = now)
                if (target.isNotEmpty()) restoredTargets.add(target)
            }
            val finalFolders = normalizeOrderedFolders(
                parseFolderList(prefs[Keys.FOLDERS_JSON]) + restoredTargets,
                updated
            )
            prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(updated)
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(finalFolders)
            prefs[Keys.PENDING_CHANGES] = true
        }
    }

    /**
     * Entri aktif di folder yang sudah dihapus (gm, web) dipindah ke Sampah dengan asal folder itu.
     * Waktu pindah = [now], supaya masa 10 hari di Sampah dihitung dari sekarang.
     * Mengembalikan instance yang sama jika tidak ada yang perlu diubah.
     */
    private fun migrateRetiredFolderEntry(entry: PersonalDictionaryEntry, now: Long): PersonalDictionaryEntry {
        val origin = normalizeFolderPath(entry.folder)
        if (entry.deleted || origin !in FOLDER_DIHAPUS) return entry
        return entry.copy(folder = FOLDER_SAMPAH, trashedFrom = origin, updatedAtMillis = now)
    }

    private fun moveToTrash(
        current: List<PersonalDictionaryEntry>,
        ids: Set<String>,
        folders: Set<String>,
        now: Long
    ): List<PersonalDictionaryEntry> = current.map { entry ->
        val norm = normalizeFolderPath(entry.folder)
        if (!entry.deleted && norm != FOLDER_SAMPAH && (entry.id in ids || norm in folders)) {
            entry.copy(folder = FOLDER_SAMPAH, trashedFrom = norm, updatedAtMillis = now)
        } else {
            entry
        }
    }

    internal suspend fun mergeVxencBackup(remote: VxencBackupPayload?): LocalBackupSnapshot {
        fun snapshot(prefs: androidx.datastore.preferences.core.Preferences): LocalBackupSnapshot {
            val entriesRaw = prefs[Keys.DICTIONARY_JSON]
            val foldersRaw = prefs[Keys.FOLDERS_JSON]
            val entries = parseDictionaryList(entriesRaw)
            return LocalBackupSnapshot(entries, normalizeOrderedFolders(parseFolderList(foldersRaw), entries),
                prefs[Keys.LAST_SYNCED_AT] ?: 0L, entriesRaw, foldersRaw)
        }
        if (remote == null) return snapshot(dataStore.data.first())
        return snapshot(dataStore.edit { prefs ->
            val local = snapshot(prefs)
            val entries = local.entries.associateByTo(linkedMapOf()) { it.id }
            for (record in remote.entries) {
                val incoming = migrateRetiredFolderEntry(record.entry, System.currentTimeMillis())
                val existing = entries[incoming.id]
                if (existing != null && !existing.deleted && !incoming.deleted) {
                    require(secretKindOf(existing) == secretKindOf(incoming)) {
                        IdatziApp.getString(R.string.err_backup_id_conflict_a2f)
                    }
                }
                if (shouldUseBackupEntry(existing, incoming)) {
                    val kind = secretKindOf(incoming)
                    val seed = record.seed
                    val localCipher = existing?.secretCipher.orEmpty().takeIf {
                        kind != null && seed != null && kind.decryptOrNull(it) == seed && SecretVault.isDeviceCipher(it)
                    }
                    val cipher = if (kind == null || seed == null) "" else localCipher ?: kind.encrypt(seed)
                    entries[incoming.id] = incoming.copy(secretCipher = cipher)
                }
            }
            val merged = entries.values.toList()
            val baseFolders = when {
                prefs[Keys.PENDING_CHANGES] == true -> local.folders
                local.lastSyncedAt == 0L -> local.folders + remote.folders
                remote.updatedAtMillis > local.lastSyncedAt && remote.entries.isNotEmpty() -> remote.folders
                else -> local.folders
            }
            val folders = normalizeOrderedFolders(baseFolders, merged)
            if (merged != local.entries || folders != local.folders) {
                prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(merged)
                prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(folders)
            }
        })
    }

    internal suspend fun markVxencSynced(snapshot: LocalBackupSnapshot, at: Long, message: String) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_SYNCED_AT] = at
            prefs[Keys.LAST_SYNC_MESSAGE] = message
            prefs[Keys.PENDING_CHANGES] = (prefs[Keys.DICTIONARY_JSON] != snapshot.entriesRevision ||
                prefs[Keys.FOLDERS_JSON] != snapshot.foldersRevision)
        }
    }

    suspend fun replaceDictionaryAndFolders(
        entries: List<PersonalDictionaryEntry>,
        folders: List<String> = emptyList()
    ): Pair<List<PersonalDictionaryEntry>, List<String>> {
        val nowMillis = System.currentTimeMillis()
        var normalizedEntries = entries.map { migrateRetiredFolderEntry(it, nowMillis) }.map { entry ->
            val normFolder = normalizeFolderPath(entry.folder)
            if (normFolder == entry.folder) entry else entry.copy(folder = normFolder)
        }
        var normalizedFolders = normalizeOrderedFolders(folders, normalizedEntries)
        dataStore.edit { prefs ->
            // Generic automatic backups must not remove local secret entries (A2F seed, frasa BIP39).
            val existingSecret = parseDictionaryList(prefs[Keys.DICTIONARY_JSON]).filter { secretKindOf(it) != null }
            val protectedIds = existingSecret.map { it.id }.toSet()
            require(normalizedEntries.none { it.id in protectedIds && secretKindOf(it) == null }) { IdatziApp.getString(R.string.err_backup_id_conflict_secret) }
            // Automatic backup is never an authority for secrets, even when IDs match.
            normalizedEntries = normalizedEntries.filter { secretKindOf(it) == null } + existingSecret
            normalizedFolders = normalizeOrderedFolders(folders, normalizedEntries)
            prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(normalizedEntries)
            prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(normalizedFolders)
            prefs[Keys.PENDING_CHANGES] = false
        }
        return normalizedEntries to normalizedFolders
    }

    /** Hapus data kebiasaan lama (JSON personality di DataStore). Kata yang sering diketik kini di SQLite. */
    suspend fun dropLegacyPersonality() {
        runCatching {
            dataStore.edit { prefs -> prefs.remove(Keys.PERSONALITY_JSON) }
        }
    }

    suspend fun addClipboardText(text: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (start, end) = TextChunker.trimmedBounds(text)
            if (start >= end) return@runCatching
            if (clipboardStore.isLatestSame(text)) return@runCatching
            val now = System.currentTimeMillis()
            val saved = clipboardStore.saveClipboardText(text, now) ?: return@runCatching
            val newSignature = saved.dismissSignature()
            val autoEntries = extractAutoSavableCategorizedEntries(text)
            dataStore.edit { prefs ->
                prefs[Keys.CLIPBOARD_REVISION] = (prefs[Keys.CLIPBOARD_REVISION] ?: 0L) + 1L
                val dismissedSig = prefs[Keys.DISMISSED_CLIPBOARD_SIGNATURE]
                if (dismissedSig != newSignature) {
                    prefs.remove(Keys.DISMISSED_CLIPBOARD_ID)
                    prefs.remove(Keys.DISMISSED_CLIPBOARD_SIGNATURE)
                } else {
                    prefs[Keys.DISMISSED_CLIPBOARD_ID] = saved.id
                }

                if (autoEntries.isNotEmpty()) {
                    val currentDict = parseDictionaryList(prefs[Keys.DICTIONARY_JSON])
                    val existingActiveWords = currentDict
                        .filter { !it.deleted }
                        .map { it.word.trim().lowercase(Locale.ROOT) }
                        .toMutableSet()
                    val addedEntries = mutableListOf<PersonalDictionaryEntry>()
                    val newAutoFolders = linkedSetOf<String>()
                    for (candidate in autoEntries) {
                        val cleanWord = candidate.word.trim()
                        val key = cleanWord.lowercase(Locale.ROOT)
                        if (key.isNotEmpty() && existingActiveWords.add(key)) {
                            val targetFolder = normalizeFolderPath(candidate.folder)
                            if (targetFolder.isNotEmpty()) {
                                newAutoFolders.add(targetFolder)
                            }
                            addedEntries.add(
                                PersonalDictionaryEntry(
                                    id = "auto_${UUID.randomUUID().toString().take(8)}",
                                    word = cleanWord,
                                    shortcut = "",
                                    folder = targetFolder,
                                    language = KeyboardLanguage.INDONESIAN.code,
                                    updatedAtMillis = now,
                                    deleted = false
                                )
                            )
                        }
                    }
                    if (addedEntries.isNotEmpty()) {
                        val combinedDict = currentDict + addedEntries
                        prefs[Keys.DICTIONARY_JSON] = dictListAdapter.toJson(combinedDict)
                        val updatedFolders = prependFoldersToStorage(
                            existingFolders = parseFolderList(prefs[Keys.FOLDERS_JSON]),
                            newFolderPaths = newAutoFolders.toList(),
                            entries = combinedDict
                        )
                        prefs[Keys.FOLDERS_JSON] = stringListAdapter.toJson(updatedFolders)
                        prefs[Keys.PENDING_CHANGES] = true
                    }
                }
            }
            Unit
        }
    }

    suspend fun getClipboardFullText(clipboardId: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            clipboardStore.getFullText(clipboardId)
        }
    }

    suspend fun getLatestClipboardFullText(): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            clipboardStore.getLatestFullText()
        }
    }

    suspend fun dismissRecentClipboard(clipboardId: String, signature: String? = null) {
        if (clipboardId.isBlank() && signature.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                val resolvedSig = signature?.takeIf { it.isNotBlank() }
                    ?: clipboardId.takeIf { it.isNotBlank() }?.let { clipboardStore.getContentHash(it) }
                dataStore.edit { prefs ->
                    if (clipboardId.isNotBlank()) {
                        prefs[Keys.DISMISSED_CLIPBOARD_ID] = clipboardId
                    }
                    if (!resolvedSig.isNullOrBlank()) {
                        prefs[Keys.DISMISSED_CLIPBOARD_SIGNATURE] = resolvedSig
                    }
                }
            }
        }
    }

    suspend fun clearAllClipboard(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            clipboardStore.clearAll()
            dataStore.edit { prefs ->
                prefs[Keys.CLIPBOARD_REVISION] = (prefs[Keys.CLIPBOARD_REVISION] ?: 0L) + 1L
                prefs.remove(Keys.DISMISSED_CLIPBOARD_ID)
                prefs.remove(Keys.DISMISSED_CLIPBOARD_SIGNATURE)
            }
            Unit
        }
    }

    /** Kata sandi cadangan terenkripsi (lihat BackupPasswordVault). Null untuk menghapus. */
    suspend fun saveDeviceBackupPassword(cipher: String?) {
        dataStore.edit { prefs ->
            if (cipher == null) prefs.remove(Keys.DEVICE_BACKUP_PASSWORD_CIPHER)
            else prefs[Keys.DEVICE_BACKUP_PASSWORD_CIPHER] = cipher
        }
    }

    suspend fun getDeviceBackupPasswordCipher(): String? =
        dataStore.data.map { it[Keys.DEVICE_BACKUP_PASSWORD_CIPHER] }.first()

    suspend fun saveDeviceBackupTreeUri(treeUri: String) {
        dataStore.edit { prefs ->
            if (prefs[Keys.DEVICE_BACKUP_TREE_URI] != treeUri) {
                prefs[Keys.DEVICE_BACKUP_TREE_URI] = treeUri
                prefs.remove(Keys.LAST_SYNCED_AT)
                prefs.remove(Keys.LAST_SYNC_MESSAGE)
            }
        }
    }

    private fun writeSettingsToPrefs(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        s: KeyboardSettings
    ) {
        prefs[Keys.HEIGHT_PRESET] = KeyboardHeightPreset.fromName(s.heightPreset).name
        prefs[Keys.FLOATING_MODE_ENABLED] = s.floatingModeEnabled
        prefs[Keys.FLOATING_POS_X] = s.floatingPosX.coerceIn(0f, 1f)
        prefs[Keys.FLOATING_POS_Y] = s.floatingPosY.coerceIn(0f, 1f)
        prefs[Keys.HAPTIC_ENABLED] = s.hapticEnabled
        prefs[Keys.CLIPBOARD_HISTORY] = s.clipboardHistoryEnabled
        prefs[Keys.SERIF_MIRING_ENABLED] = s.serifMiringEnabled
        prefs[Keys.SWAP_PERIOD_COMMA] = s.swapPeriodCommaEnabled
        prefs[Keys.SWAP_SYMBOL_PANELS] = s.swapSymbolPanelsEnabled
        prefs[Keys.SETTINGS_UPDATED_AT] = s.updatedAtMillis
    }

    data class AutoSavableCandidate(
        val word: String,
        val folder: String
    )

    companion object {
        private const val LEGACY_CLIPBOARD_DB_NAME = "idatzi_clipboard.db"
        /** Folder gm sudah dihapus. Kodenya hanya dipakai untuk migrasi entri lama dan tidak bisa dibuat lagi. */
        private const val FOLDER_GMAIL_DIHAPUS = "gm"
        /** Folder web sudah dihapus (v11). Entri lamanya dipindah ke Sampah; kodenya tidak bisa dibuat lagi. */
        private const val FOLDER_WEB_DIHAPUS = "web"
        /** Semua folder yang sudah dihapus. Tidak masuk daftar folder dan tidak bisa dibuat atau diganti nama. */
        private val FOLDER_DIHAPUS = setOf(FOLDER_GMAIL_DIHAPUS, FOLDER_WEB_DIHAPUS)
        const val FOLDER_NOMOR = "num"
        const val FOLDER_PRIBADI = "prib"
        const val FOLDER_KATA_SANDI = "pw"
        /** Frasa pemulihan BIP39. Judul = kata pertama (tetap) + label opsional; frasa tersimpan terenkripsi. */
        const val FOLDER_FRASA = "frasa"
        const val FOLDER_KREDENSIAL = "kred"
        const val FOLDER_A2F = "aut"
        const val FOLDER_SAMPAH = "tras"

        /** Entri di Sampah dihapus otomatis setelah 10 hari sejak dipindah ke Sampah. */
        const val TRASH_AUTO_PURGE_MILLIS = 10L * 24 * 60 * 60 * 1000

        /** Entri di Sampah yang sudah melewati [TRASH_AUTO_PURGE_MILLIS] dan belum dihapus. */
        fun isTrashAutoPurgeDue(entry: PersonalDictionaryEntry, nowMillis: Long): Boolean =
            !entry.deleted &&
                normalizeFolderPath(entry.folder) == FOLDER_SAMPAH &&
                nowMillis - entry.updatedAtMillis >= TRASH_AUTO_PURGE_MILLIS

        /** Pembersihan tombstone dijalankan paling sering tiap 10 hari, saat sync cadangan. */
        const val TOMBSTONE_CLEANUP_INTERVAL_MILLIS = 10L * 24 * 60 * 60 * 1000

        /** Tombstone (deleted=true) yang sudah lebih dari 10 hari sejak ditandai. Dibuang dari data dan berkas. */
        fun isTombstoneExpired(entry: PersonalDictionaryEntry, nowMillis: Long): Boolean =
            entry.deleted && nowMillis - entry.updatedAtMillis >= TOMBSTONE_CLEANUP_INTERVAL_MILLIS

        fun tombstoneCleanupDue(lastCleanupMillis: Long, nowMillis: Long): Boolean =
            nowMillis - lastCleanupMillis >= TOMBSTONE_CLEANUP_INTERVAL_MILLIS
        const val FOLDER_BALASAN_CEPAT = "bc"

        /** Folder "site" di root (Utama). Hanya kolom kata (tanpa pintasan, tanpa web). Dikunci seperti folder utama. */
        const val FOLDER_SITUS = "site"

        /** Folder umum yang semua fieldnya (termasuk kata) boleh diubah setelah disimpan. */
        val OPEN_FIELD_FOLDERS = setOf(FOLDER_NOMOR, FOLDER_PRIBADI, FOLDER_BALASAN_CEPAT, FOLDER_SITUS)
        private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        val PRIMARY_FOLDERS: List<String> = listOf(
            FOLDER_A2F,
            FOLDER_KREDENSIAL,
            FOLDER_KATA_SANDI,
            FOLDER_FRASA,
            FOLDER_NOMOR,
            FOLDER_PRIBADI,
            FOLDER_BALASAN_CEPAT,
            FOLDER_SAMPAH
        )

        /**
         * Dasar pintasan otomatis (prefix folder + huruf). Folder gm sudah dihapus.
         * pw + huruf/angka pertama kata (Github -> pwg)
         * num + 4 digit pertama nomor (081234567890 -> num0812)
         * aut + nama domain utama tanpa TLD + huruf pertama email (word = "email\nwebsite"; budi@x.com + github.com -> autgithubb; myaccount.google.com + anisa@x.com -> autgooglea). Huruf pertama yang dipakai adalah huruf atau angka pertama email, kecil. Kosong jika website kosong.
         * kred + nama domain utama tanpa TLD + huruf pertama email (word = "kata\nwebsite\nemail"; github.com + budi@x.com -> kredgithubb; tanpa email -> kredgithub). Kosong jika website kosong.
         * frasa + huruf pertama kata pertama frasa (judul = "kata pertama\nlabel"; abandon -> frasaa).
         */
        fun autoShortcut(folder: String, word: String): String {
            val w = word.trim()
            return when (normalizeFolderPath(folder)) {
                FOLDER_KATA_SANDI -> w.firstOrNull { it.isLetterOrDigit() }
                    ?.lowercaseChar()?.let { "pw$it" }.orEmpty()
                FOLDER_FRASA -> Bip39.firstWord(w.substringBefore('\n')).firstOrNull()
                    ?.let { "frasa$it" }.orEmpty()
                FOLDER_A2F, FOLDER_KREDENSIAL -> {
                    val label = accountDomainLabelOf(w)
                    val letter = accountLetterOf(accountEmailOf(folder, w))
                    if (label.isEmpty()) "" else "${normalizeFolderPath(folder)}$label${letter ?: ""}"
                }
                else -> ""
            }
        }

        /** Alamat email yang ditampilkan di bilah saran A2F: dipotong supaya tetap satu baris. */
        fun shortA2fEmail(email: String, maxChars: Int = 16): String {
            val clean = email.trim()
            return if (clean.length <= maxChars) clean else clean.take(maxChars - 1) + "\u2026"
        }

        /**
         * Email akun aut (baris pertama) atau kred (baris ketiga, "kata\nwebsite\nemail"). Kosong jika tidak ada.
         */
        fun accountEmailOf(folder: String, word: String): String {
            val parts = word.split('\n')
            val raw = when (normalizeFolderPath(folder)) {
                FOLDER_A2F -> parts.getOrElse(0) { "" }
                FOLDER_KREDENSIAL -> parts.getOrElse(2) { "" }
                else -> ""
            }
            return raw.trim()
        }

        /** Label domain utama akun aut/kred (baris kedua). Kosong jika tanpa website. "google.com" -> "google". */
        fun accountDomainLabelOf(word: String): String {
            val domain = normalizeWebsiteDomain(word.split('\n').getOrElse(1) { "" })
            return if (domain.isEmpty()) "" else mainDomainLabel(domain)
        }

        /** Huruf atau angka pertama email, kecil. Null jika email kosong atau tidak punya huruf/angka. */
        fun accountLetterOf(email: String): Char? =
            email.trim().firstOrNull { it.isLetterOrDigit() }?.lowercaseChar()

        /** Label kedua-tingkat yang diikuti TLD 2 huruf negara (bbc.co.uk, example.com.au). */
        private val SECOND_LEVEL_LABELS = setOf("co", "com", "net", "org", "gov", "ac", "edu", "or", "ne", "go")

        /**
         * Kunci urut untuk entri A2F dan Kredensial yang punya website: nama domain utama tanpa TLD.
         * "google.com" -> "google"; "bbc.co.uk" -> "bbc". Entri lain, atau tanpa website, -> "".
         */
        fun mainDomainSortKey(entry: PersonalDictionaryEntry): String {
            val norm = normalizeFolderPath(entry.folder)
            if (norm != FOLDER_A2F && norm != FOLDER_KREDENSIAL) return ""
            val domain = normalizeWebsiteDomain(entry.word.split('\n').getOrElse(1) { "" })
            if (domain.isEmpty()) return ""
            return mainDomainLabel(domain)
        }

        /** Nama domain utama tanpa TLD dari domain yang sudah dinormalisasi: "google.com" -> "google", "bbc.co.uk" -> "bbc". */
        fun mainDomainLabel(domain: String): String {
            val labels = domain.split('.')
            val index = when {
                labels.size >= 3 && labels[labels.size - 2] in SECOND_LEVEL_LABELS -> labels.size - 3
                labels.size >= 2 -> labels.size - 2
                else -> 0
            }
            return labels[index]
        }

        /**
         * Simpan website hanya sebagai domain utama. Scheme, user info, path, port, dan subdomain dibuang.
         * "https://myaccount.google.com/" -> "google.com"; "www.bbc.co.uk/news" -> "bbc.co.uk".
         */
        fun normalizeWebsiteDomain(site: String): String {
            val labels = websiteHostOf(site).split('.').filter { it.isNotEmpty() }
            if (labels.size <= 2) return labels.joinToString(".")
            val sld = labels[labels.size - 2]
            val tld = labels.last()
            return if (sld in SECOND_LEVEL_LABELS && tld.length == 2 && labels.size >= 3) {
                labels.takeLast(3).joinToString(".")
            } else {
                labels.takeLast(2).joinToString(".")
            }
        }

        /** Bagian host dari website: scheme, user info, path, query, port dibuang. Huruf kecil. */
        private fun websiteHostOf(site: String): String =
            site.trim().lowercase(Locale.ROOT)
                .substringAfter("://", site.trim().lowercase(Locale.ROOT))
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .substringBefore(':')
                .trim('.')

        /** Pintasan pertama yang belum dipakai entri aktif lain (entri Sampah tidak dihitung). */
        fun nextFreeShortcut(
            base: String,
            others: List<PersonalDictionaryEntry>,
            selfId: String?
        ): String {
            if (base.isEmpty()) return base
            val taken = others.asSequence()
                .filter { it.id != selfId && !it.deleted && normalizeFolderPath(it.folder) != FOLDER_SAMPAH }
                .map { it.shortcut.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .toSet()
            if (base !in taken) return base
            var n = 2
            while ("$base$n" in taken) n++
            return "$base$n"
        }

        fun isPrimaryFolder(name: String?): Boolean {
            val norm = normalizeFolderPath(name)
            return norm in PRIMARY_FOLDERS || norm == FOLDER_SITUS
        }

        /** Awalan yang dibuang saat menyimpan entri folder site: https://, http://, www. (tanpa peduli huruf besar/kecil). */
        private val SITE_PREFIX_REGEX = Regex("^(https?://)?(www\\.)?", RegexOption.IGNORE_CASE)

        fun stripSitePrefix(raw: String): String = raw.trim().replace(SITE_PREFIX_REGEX, "").trim()

        /** Folder auto-pintasan: pintasan dibuat ulang saat entri ditambah atau diubah di sini. */
        private val AUTO_SHORTCUT_FOLDERS = setOf(FOLDER_KATA_SANDI, FOLDER_FRASA, FOLDER_A2F, FOLDER_KREDENSIAL)

        /** Folder dengan pintasan otomatis yang tidak bisa diedit langsung. */
        fun isShortcutLockedFolder(folder: String): Boolean = normalizeFolderPath(folder) in AUTO_SHORTCUT_FOLDERS

        /** Kunci pembanding duplikat. A2F dan kred pakai email + website; entri lain pakai kata. */
        private fun duplicateKey(word: String, folder: String): String {
            val norm = normalizeFolderPath(folder)
            if (norm == FOLDER_A2F || norm == FOLDER_KREDENSIAL) {
                val parts = word.split('\n')
                return "$norm:" + parts.getOrElse(0) { "" }.trim().lowercase(Locale.ROOT) + "\n" +
                    parts.getOrElse(1) { "" }.trim().lowercase(Locale.ROOT)
            }
            return "$norm:" + word.trim().lowercase(Locale.ROOT)
        }

        /**
         * Kunci pencocokan untuk Sampah: aut memakai seed (base32 terdekripsi), pw dan kred memakai kata/frasa.
         * Kunci aut dan kata dipisah awalannya, jadi seed tidak pernah cocok dengan kata.
         */
        private fun trashMatchKey(entry: PersonalDictionaryEntry, folder: String): String? {
            // Awalan folder: kata yang sama di folder berbeda bukan duplikat (cek per folder).
            val norm = normalizeFolderPath(folder)
            return when (norm) {
                // A2F tidak pernah dicek duplikatnya (seed hanya bisa dibuka lewat Keystore), jadi tidak punya kunci.
                FOLDER_A2F -> null
                // Frasa dicek lewat isinya (terdekripsi), bukan judulnya.
                FOLDER_FRASA -> frasaPhraseOf(entry)?.let { frasaPhraseKey(it) }
                FOLDER_KATA_SANDI, FOLDER_KREDENSIAL -> entry.word.split('\n').firstOrNull()
                    ?.trim()?.lowercase(Locale.ROOT)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { "$norm:kata:$it" }
                else -> entry.word.trim().lowercase(Locale.ROOT)
                    .takeIf { it.isNotEmpty() }
                    ?.let { "$norm:kata:$it" }
            }
        }

        /**
         * Kunci pencocokan semua entri aktif (bukan Sampah). Dihitung sekali per aksi:
         * dekripsi seed A2F memakai Keystore, jadi jangan diulang untuk setiap entri Sampah.
         */
        fun activeTrashMatchKeys(all: List<PersonalDictionaryEntry>): Set<String> {
            val keys = HashSet<String>()
            for (other in all) {
                if (other.deleted || normalizeFolderPath(other.folder) == FOLDER_SAMPAH) continue
                trashMatchKey(other, other.folder)?.let { keys.add(it) }
            }
            return keys
        }

        /** Frasa BIP39 yang sudah dibuka dari secretCipher, dalam bentuk normal. Null jika tidak bisa dibaca atau tidak valid. */
        internal fun frasaPhraseOf(entry: PersonalDictionaryEntry): String? {
            if (entry.secretCipher.isBlank()) return null
            val phrase = SecretVault.decryptSecretOrNull(entry.secretCipher)
                ?.let { Bip39.normalizePhrase(it) } ?: return null
            return phrase.takeIf { Bip39.isValidPhrase(it) }
        }

        /** Kunci duplikat frasa: frasa yang sama (tanpa peduli huruf dan spasi ganda) dianggap satu. */
        internal fun frasaPhraseKey(phrase: String): String = "$FOLDER_FRASA:kata:" + Bip39.normalizePhrase(phrase)

        fun normalizeFolderPath(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            // Folder site dikenali tanpa memperhatikan huruf besar/kecil.
            if (raw.trim().lowercase(Locale.ROOT) == FOLDER_SITUS) return FOLDER_SITUS
            val cleaned = raw.replace('\\', ' ')
                .replace('/', ' ')
                .trim()
                .replace(Regex("\\s+"), " ")
            if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return ""
            val lower = cleaned.lowercase(Locale.ROOT)
            // Hanya kode folder utama yang dikenali (tanpa memperhatikan huruf besar/kecil); nama lain tetap folder kustom.
            PRIMARY_FOLDERS.firstOrNull { it == lower }?.let { return it }
            if (lower in FOLDER_DIHAPUS) return lower
            return cleaned
        }

        /** Folder kustom yang namanya sama dengan folder utama baru (tanpa memperhatikan huruf besar/kecil). Dipakai migrasi untuk laporan. */
        fun customFoldersClashingWithPrimary(rawFolders: Collection<String>): Set<String> =
            rawFolders.asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.lowercase(Locale.ROOT) in PRIMARY_FOLDERS }
                .toSet()

        fun isSameOrDescendantFolder(path: String, parent: String): Boolean {
            val normPath = normalizeFolderPath(path)
            val normParent = normalizeFolderPath(parent)
            if (normParent.isEmpty()) return false
            return normPath == normParent
        }

        fun rewriteFolderPrefix(path: String, oldPrefix: String, newPrefix: String): String {
            val normPath = normalizeFolderPath(path)
            val normOld = normalizeFolderPath(oldPrefix)
            val normNew = normalizeFolderPath(newPrefix)
            if (normOld.isEmpty() || normNew.isEmpty()) return normPath
            return if (normPath == normOld) normNew else normPath
        }

        /**
         * Preserves ordered single-level folder list (no subfolders):
         * - 9 permanent primary folders pinned at top in exact order (kode folder):
         *   aut, kred, pw, frasa, num, prib, bc, tras. Folder gm dan web sudah dihapus dan tidak pernah masuk daftar.
         * - All other custom folders preserve existing order (newest-first on creation).
         */
        fun normalizeOrderedFolders(
            explicitFolders: List<String>,
            entries: List<PersonalDictionaryEntry>
        ): List<String> {
            val orderedAll = linkedSetOf<String>()
            orderedAll.addAll(PRIMARY_FOLDERS)
            orderedAll.add(FOLDER_SITUS)

            explicitFolders.forEach { raw ->
                val norm = normalizeFolderPath(raw)
                if (norm.isNotEmpty() && norm !in FOLDER_DIHAPUS) orderedAll.add(norm)
            }
            entries.forEach { entry ->
                if (!entry.deleted && entry.folder.isNotBlank()) {
                    val norm = normalizeFolderPath(entry.folder)
                    if (norm.isNotEmpty() && norm !in FOLDER_DIHAPUS) orderedAll.add(norm)
                }
            }

            // Urutan tetap: folder utama, lalu site tepat di bawah bc (keduanya di root).
            val pinned = PRIMARY_FOLDERS.flatMap { p -> if (p == FOLDER_BALASAN_CEPAT) listOf(p, FOLDER_SITUS) else listOf(p) }
            val result = ArrayList<String>(orderedAll.size)
            pinned.forEach { p ->
                if (orderedAll.contains(p)) result.add(p)
            }
            orderedAll.forEach { path ->
                if (path !in pinned) {
                    result.add(path)
                }
            }
            return result
        }

        fun prependFoldersToStorage(
            existingFolders: List<String>,
            newFolderPaths: List<String>,
            entries: List<PersonalDictionaryEntry>
        ): List<String> {
            val existingNorm = existingFolders.map(::normalizeFolderPath).filter { it.isNotEmpty() }
            val existingSet = existingNorm.toHashSet()
            val addedInOrder = linkedSetOf<String>()
            newFolderPaths.asReversed().forEach { raw ->
                val norm = normalizeFolderPath(raw)
                if (norm.isNotEmpty() && !existingSet.contains(norm)) {
                    addedInOrder.add(norm)
                }
            }
            // Newly created custom folders go before existing custom folders (folder utama tetap di atas lewat normalizeOrderedFolders)
            val combined = addedInOrder.toList() + existingNorm
            return normalizeOrderedFolders(combined, entries)
        }

        fun mergeDictionaryLists(
            local: List<PersonalDictionaryEntry>,
            remote: List<PersonalDictionaryEntry>
        ): List<PersonalDictionaryEntry> {
            val byId = linkedMapOf<String, PersonalDictionaryEntry>()
            for (item in local) {
                byId[item.id] = item
            }
            for (remoteItem in remote) {
                val existing = byId[remoteItem.id]
                if (shouldUseBackupEntry(existing, remoteItem)) {
                    byId[remoteItem.id] = remoteItem
                }
            }
            return byId.values.toList()
        }

        private fun shouldUseBackupEntry(local: PersonalDictionaryEntry?, incoming: PersonalDictionaryEntry): Boolean =
            local == null || incoming.updatedAtMillis > local.updatedAtMillis ||
                (incoming.updatedAtMillis == local.updatedAtMillis && incoming.deleted && !local.deleted)

        private fun defaultDictionaryEntries(): List<PersonalDictionaryEntry> = listOf(
            PersonalDictionaryEntry(
                id = "preset_ttd",
                word = "Terima kasih, salam hangat",
                shortcut = "ttd",
                folder = FOLDER_PRIBADI,
                language = KeyboardLanguage.INDONESIAN.code,
                updatedAtMillis = 1L
            ),
            PersonalDictionaryEntry(
                id = "preset_omw",
                word = "Sedang dalam perjalanan",
                shortcut = "omw",
                folder = FOLDER_PRIBADI,
                language = KeyboardLanguage.INDONESIAN.code,
                updatedAtMillis = 1L
            ),
            PersonalDictionaryEntry(
                id = "preset_asap",
                word = "As soon as possible",
                shortcut = "asap",
                folder = FOLDER_PRIBADI,
                language = KeyboardLanguage.ENGLISH.code,
                updatedAtMillis = 1L
            )
        )

        private val GMAIL_REGEX = Regex(
            "(?<![A-Za-z0-9._%+-])([A-Za-z0-9._%+-]{1,244}@gmail\\.com)(?![A-Za-z0-9._%+-])",
            RegexOption.IGNORE_CASE
        )
        private val NUMBER_REGEX = Regex(
            "(?<![A-Za-z0-9._%+@-])((?:\\+62|62|08)[\\d\\s-]{8,30}\\d)(?![A-Za-z0-9._%+@-])"
        )

        /**
         * Mengekstrak kandidat yang otomatis disimpan ke Kamus Pribadi (beserta folder otomatisnya):
         * Alamat @gmail.com tidak lagi disimpan otomatis (folder gm dihapus). Hanya nomor telepon:
         * berawalan +62, 62, atau 08 (>= 11 digit) -> folder "num".
         */
        fun extractAutoSavableCategorizedEntries(rawText: String): List<AutoSavableCandidate> {
            val (start, end) = TextChunker.trimmedBounds(rawText)
            if (start >= end) return emptyList()

            val results = linkedMapOf<String, AutoSavableCandidate>()
            // Rentang email tetap dicatat supaya angka di dalam alamat email tidak tersimpan sebagai nomor.
            val emailRanges = mutableListOf<IntRange>()

            GMAIL_REGEX.findAll(rawText, start).forEach { match ->
                if (match.range.first >= end) return@forEach
                emailRanges.add(match.range)
            }

            NUMBER_REGEX.findAll(rawText, start).forEach { match ->
                if (match.range.first >= end) return@forEach
                val overlapsEmail = emailRanges.any { er ->
                    match.range.first <= er.last && match.range.last >= er.first
                }
                if (overlapsEmail) return@forEach
                val rawNumber = match.value.trim()
                val hasValidPrefix = rawNumber.startsWith("+62") ||
                    rawNumber.startsWith("62") ||
                    rawNumber.startsWith("08")
                val digitCount = rawNumber.count { it.isDigit() }
                if (hasValidPrefix && digitCount >= 11 && rawNumber.length >= 11) {
                    results.putIfAbsent(rawNumber.lowercase(Locale.ROOT), AutoSavableCandidate(rawNumber, FOLDER_NOMOR))
                }
            }
            return results.values.toList()
        }

        fun extractAutoSavableEntries(rawText: String): List<String> =
            extractAutoSavableCategorizedEntries(rawText).map { it.word }
    }
}
