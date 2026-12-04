package runee.`fun`.keyboard.data

import androidx.annotation.StringRes
import runee.`fun`.keyboard.KeyboardApp
import runee.`fun`.keyboard.R
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** The UTF-8 JSON carried by a Keyboard VXENC container, never written as plaintext. */
internal data class VxencBackupPayload(
    val updatedAtMillis: Long,
    val folders: List<String>,
    val entries: List<PortableBackupEntry>
) {
    fun encode(): String = JSONObject()
        .put("format", FORMAT).put("schemaVersion", 1).put("updatedAtMillis", updatedAtMillis)
        .put("folders", JSONArray(folders))
        .put("entries", JSONArray(entries.sortedBy { it.entry.id }.map { it.toJson() }))
        .toString()

    companion object {
        private const val FORMAT = "keyboard-device-backup"

        fun decode(json: String): VxencBackupPayload {
            try {
                val parser = JSONTokener(json)
                val root = parser.nextValue() as JSONObject
                require(parser.nextClean() == '\u0000')
                require(root.get("format") == FORMAT && root.get("schemaVersion") == 1)
                val folders = root.getJSONArray("folders").let { array ->
                    (0 until array.length()).map { array.get(it) as String }
                }
                val seen = HashSet<String>()
                val entries = root.getJSONArray("entries").let { array ->
                    (0 until array.length()).map { index ->
                        PortableBackupEntry.fromJson(array.getJSONObject(index)).also {
                            require(seen.add(it.entry.id))
                        }
                    }
                }
                return VxencBackupPayload(root.timestamp(), folders, entries)
            } catch (_: Exception) {
                throw IllegalArgumentException(KeyboardApp.getString(R.string.err_vxenc_unsupported))
            }
        }
    }
}

/**
 * Rahasia yang dibawa cadangan VXENC: seed A2F (base32) atau frasa BIP39 (folder frasa).
 * Setiap jenis punya validasi dan kunci enkripsinya sendiri; isinya tidak pernah ditulis polos.
 */
internal enum class SecretKind(@param:StringRes val unreadableRes: Int) {
    SEED(R.string.err_seed_unreadable),
    PHRASE(R.string.err_phrase_unreadable_backup);

    fun isValid(secret: String): Boolean = when (this) {
        SEED -> TotpGenerator.isValidBase32Secret(secret)
        PHRASE -> Bip39.isValidPhrase(secret)
    }

    fun normalize(secret: String): String = when (this) {
        SEED -> TotpGenerator.normalizeBase32(secret)
        PHRASE -> Bip39.normalizePhrase(secret)
    }

    fun encrypt(secret: String): String = when (this) {
        SEED -> SecretVault.encrypt(secret)
        PHRASE -> SecretVault.encryptSecret(Bip39.normalizePhrase(secret))
    }

    /** Null jika ciphertext tidak bisa dibuka atau isinya bukan rahasia jenis ini. */
    fun decryptOrNull(cipher: String): String? = when (this) {
        SEED -> SecretVault.decryptOrNull(cipher)
        PHRASE -> SecretVault.decryptSecretOrNull(cipher)
            ?.let { Bip39.normalizePhrase(it) }
            ?.takeIf { Bip39.isValidPhrase(it) }
    }
}

/** Jenis rahasia entri ini, atau null jika entri tidak punya rahasia (termasuk entri Sampah yang asalnya bukan A2F/frasa). */
internal fun secretKindOf(entry: PersonalDictionaryEntry): SecretKind? {
    val folder = SettingsRepository.normalizeFolderPath(entry.folder)
    val origin = SettingsRepository.normalizeFolderPath(entry.trashedFrom)
    val inTrash = folder == SettingsRepository.FOLDER_SAMPAH
    return when {
        DictionaryEngine.isA2fEntry(entry) || (inTrash && origin == SettingsRepository.FOLDER_A2F) -> SecretKind.SEED
        folder == SettingsRepository.FOLDER_FRASA || (inTrash && origin == SettingsRepository.FOLDER_FRASA) -> SecretKind.PHRASE
        else -> null
    }
}

internal data class PortableBackupEntry(val entry: PersonalDictionaryEntry, val seed: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("id", entry.id).put("word", entry.word)
        .put("shortcut", entry.shortcut).put("folder", entry.folder).put("updatedAtMillis", entry.updatedAtMillis)
        .put("deleted", entry.deleted).apply {
            if (entry.trashedFrom.isNotEmpty()) put("trashedFrom", entry.trashedFrom)
            if (seed != null) put("seed", seed)
        }

    companion object {
        fun fromLocal(entry: PersonalDictionaryEntry): PortableBackupEntry {
            val kind = secretKindOf(entry)
            // Rahasia ikut disimpan untuk entri aktif dan yang ada di Sampah (A2F maupun frasa),
            // supaya bisa dipulihkan dari Sampah di perangkat lain. Entri aktif yang tidak terbaca tetap gagal.
            val seed = if (kind != null) {
                kind.decryptOrNull(entry.secretCipher)
                    ?: if (entry.deleted) null else error(KeyboardApp.getString(kind.unreadableRes))
            } else null
            return PortableBackupEntry(entry.copy(secretCipher = ""), seed)
        }

        fun fromJson(row: JSONObject): PortableBackupEntry {
            require(!row.has("secretCipher"))
            val id = row.get("id") as String
            val word = row.get("word") as String
            val folder = SettingsRepository.normalizeFolderPath(row.get("folder") as String)
            val trashedFrom = SettingsRepository.normalizeFolderPath(if (row.has("trashedFrom")) row.get("trashedFrom") as String else "")
            val deleted = row.get("deleted") as Boolean
            // Pintasan folder terkunci dihitung ulang dari isi entri, seperti saat disimpan di perangkat.
            // Nilai dari cadangan tidak dipercaya: website seperti my-bank.com punya "-" yang sah.
            val shortcut = if (!deleted && SettingsRepository.isShortcutLockedFolder(folder)) {
                SettingsRepository.autoShortcut(folder, word)
            } else {
                row.get("shortcut") as String
            }
            val entry = PersonalDictionaryEntry(
                id = id,
                word = word,
                shortcut = shortcut,
                folder = folder,
                trashedFrom = trashedFrom,
                updatedAtMillis = row.timestamp(),
                deleted = deleted
            )
            require(entry.id.isNotBlank() && (entry.deleted || entry.word.isNotBlank()))
            val seed = if (row.has("seed")) row.get("seed") as String else null
            val kind = secretKindOf(entry)
            require(seed == null || kind != null)
            require(entry.deleted || (seed != null) == (kind != null))
            val normalizedSeed = if (seed != null && kind != null) {
                require(kind.isValid(seed))
                kind.normalize(seed)
            } else null
            return PortableBackupEntry(entry, normalizedSeed)
        }
    }
}

private fun JSONObject.timestamp(): Long = when (val value = get("updatedAtMillis")) {
    is Int -> value.toLong()
    is Long -> value
    else -> error(KeyboardApp.getString(R.string.err_timestamp))
}.also { require(it >= 0) }
