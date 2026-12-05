package runee.`fun`.keyboard.data

import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import java.util.Locale

data class SuggestionResult(
    val primaryAutoCorrect: String? = null,
    val suggestions: List<String> = emptyList(),
    /** Label chip -> teks yang disisipkan, hanya untuk chip yang isi sisipannya berbeda dari labelnya (entri multi-baris). */
    val insertTexts: Map<String, String> = emptyMap()
)

/**
 * Satu kata folder (num, pwd, env, phrs) beserta ID entri asalnya, untuk statistik pemakaian.
 * [word] adalah teks yang tampil di bilah; [insertText] adalah teks yang disisipkan (frasa: seluruh frasa).
 */
data class FolderChoice(
    val entryId: String,
    val word: String,
    val insertText: String = word
)

/** Akun totp/env dengan label domain dan huruf pertama email yang sudah dihitung. */
private class AccountRef(val entry: PersonalDictionaryEntry, val domain: String, val letter: Char?)

object DictionaryEngine {

    private val UNMODIFIABLE_LIST_MARKER: Class<*> =
        java.util.Collections.unmodifiableList(emptyList<PersonalDictionaryEntry>()).javaClass

    private const val MAX_INDEX_PREFIX_LEN = 16
    /** Saran kata dari kamus pribadi dan saran email baru muncul setelah sekian karakter diketik. */
    const val MIN_PREFIX_SUGGEST_LEN = 3
    /** Jumlah karakter awal kata sandi kredensial yang ditampilkan; sisanya disensor dengan "…". */
    const val ENV_VISIBLE_CHARS = 5

    /** Mengetik ini (utuh) menampilkan semua entri kredensial di bilah saran. */
    const val ENV_TRIGGER = "env"
    /** "em" + huruf a-z menyaring email dari folder totp dan env yang diawali huruf itu. "em" saja tidak menampilkan email. */
    const val EMAIL_TRIGGER = "em"
    private val EMAIL_PREFIX_KEY_REGEX = Regex("^em[a-z]+$")
    private val NOMOR_LAST_DIGIT_REGEX = Regex("^[0-9]$")
    private val EMAIL_LINE_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private const val SHORTCUT_PERSONALIZATION_BONUS = 25.0

    /** Folder yang sisipannya seluruh isi entri (termasuk baris baru), bukan hanya kolom pertama. */
    private val FULL_TEXT_INSERT_FOLDERS = setOf(
        SettingsRepository.FOLDER_PRIBADI,
        SettingsRepository.FOLDER_BALASAN_CEPAT
    )

    private class IndexedDictionary(
        val sourceIdentity: List<PersonalDictionaryEntry>,
        val isUnmodifiableSnapshot: Boolean,
        val sourceSnapshot: List<PersonalDictionaryEntry>,
        val shortcutMap: Map<String, List<PersonalDictionaryEntry>>,
        val wordsByPrefix: Map<String, List<Pair<String, String>>>,
        /** Label huruf kecil -> teks sisipan utuh, hanya untuk entri yang isinya lebih dari labelnya. */
        val fullTextByLowerLabel: Map<String, String>,
        val wordLowerSet: Set<String>,
        val shortcutOwnedLowerWords: Set<String>
    )

    @Volatile
    private var cachedIndex: IndexedDictionary? = null

    fun prewarmIndex(personalEntries: List<PersonalDictionaryEntry>) {
        getOrBuildIndex(personalEntries)
    }

    /** Kata yang ditampilkan untuk entri: kolom pertama. Kredensial menyimpan "kata\ndomain". */
    fun displayWord(entry: PersonalDictionaryEntry): String = entry.word.substringBefore('\n').trim()

    /** Teks yang disisipkan saat chip [label] disentuh: isi utuh untuk folder priv/snip, selain itu label. */
    private fun insertTextOf(entry: PersonalDictionaryEntry, label: String): String {
        if (SettingsRepository.normalizeFolderPath(entry.folder) !in FULL_TEXT_INSERT_FOLDERS) return label
        return entry.word.trim()
    }

    private fun isShortcutOnlyFolder(folder: String): Boolean {
        val norm = SettingsRepository.normalizeFolderPath(folder)
        return norm == SettingsRepository.FOLDER_KATA_SANDI ||
            norm == SettingsRepository.FOLDER_ENV ||
            norm == SettingsRepository.FOLDER_PHRS ||
            norm == SettingsRepository.FOLDER_A2F
    }

    /**
     * Entri A2F (kode 2FA) dipisah total dari indeks: tidak pernah jadi kata saran,
     * dan pintasannya hanya dibaca lewat [findA2fEntries].
     */
    fun isA2fEntry(entry: PersonalDictionaryEntry): Boolean =
        SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_A2F

    /**
     * Kata kontak yang boleh jadi saran: email dan website pada A2F (totp), website pada Kredensial (env).
     * Kata sandi (baris pertama env) dan pwd tidak pernah jadi saran.
     */
    fun contactWords(entry: PersonalDictionaryEntry): List<String> {
        val parts = entry.word.split('\n')
        val words = when (SettingsRepository.normalizeFolderPath(entry.folder)) {
            SettingsRepository.FOLDER_A2F -> listOf(
                parts.getOrElse(0) { "" }.trim(),
                SettingsRepository.normalizeWebsiteDomain(parts.getOrElse(1) { "" })
            )
            SettingsRepository.FOLDER_ENV -> listOf(
                SettingsRepository.normalizeWebsiteDomain(parts.getOrElse(1) { "" })
            )
            else -> emptyList()
        }
        return words.filter { it.isNotEmpty() }
    }

    /** Entri di Sampah tidak pernah muncul di saran. */
    fun isTrashEntry(entry: PersonalDictionaryEntry): Boolean =
        SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_SAMPAH

    /** Urutan folder: yang paling baru diubah dulu. */
    private fun rankByRecency(entries: List<PersonalDictionaryEntry>): List<PersonalDictionaryEntry> =
        entries.sortedByDescending { it.updatedAtMillis }

    /**
     * Akun A2F aktif yang cocok dengan [currentWord]. Bentuk kunci dan aturannya: lihat [accountMatches].
     * "totpgoogle" tidak cocok; "totpgooglea" -> akun google yang emailnya diawali a.
     * Pintasan dihitung ulang dari isi entri, jadi kolom pintasan yang tersimpan tidak dipakai untuk mencocokkan.
     * Urutan: yang paling baru diubah.
     */
    fun findA2fEntries(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<PersonalDictionaryEntry> {
        val matches = accountMatches(
            currentWord.trim().lowercase(Locale.ROOT),
            SettingsRepository.FOLDER_A2F,
            personalEntries
        ) { entry -> entry.secretCipher.isNotBlank() }
        return rankByRecency(matches)
    }

    /**
     * Akun di [folder] (totp atau env) yang cocok dengan [key] yang sudah huruf kecil. Kode folder = awalan pintasan.
     * - Awalan saja ("totp") tidak cocok dengan apa pun.
     * - Totp: awalan + label domain + satu huruf ("totpgooglea") cocok dengan akun domain itu yang huruf pertama emailnya a.
     *   Awalan + label domain saja ("totpgoogle") tidak cocok; tidak ada pintasan totp yang hanya domain.
     * - Env: awalan + label domain ("envgithub") cocok dengan semua akun domain itu. Env + huruf ("envgithubb")
     *   cocok dengan akun domain itu yang huruf pertama emailnya b. Huruf ini hanya dicari kalau tidak ada domain
     *   yang labelnya persis sama dengan sisa kunci.
     * Label domain dicocokkan utuh: "totpgoogle" tidak cocok dengan domain googleplay. Akun tanpa website tidak pernah cocok.
     * Akun tanpa email tidak punya huruf, jadi tidak pernah cocok dengan kunci totp yang diakhiri huruf.
     * Entri yang dihapus atau di Sampah tidak ikut. [extraFilter] untuk syarat tambahan per entri.
     */
    private fun accountMatches(
        key: String,
        folder: String,
        personalEntries: List<PersonalDictionaryEntry>,
        extraFilter: (PersonalDictionaryEntry) -> Boolean = { true }
    ): List<PersonalDictionaryEntry> {
        if (!key.startsWith(folder)) return emptyList()
        val rest = key.substring(folder.length)
        if (rest.isEmpty()) return emptyList()
        val accounts = ArrayList<AccountRef>()
        for (entry in personalEntries) {
            if (entry.deleted || SettingsRepository.normalizeFolderPath(entry.folder) != folder || !extraFilter(entry)) continue
            val domain = SettingsRepository.accountDomainLabelOf(entry.word)
            if (domain.isEmpty()) continue
            val letter = SettingsRepository.accountLetterOf(SettingsRepository.accountEmailOf(folder, entry.word))
            accounts.add(AccountRef(entry, domain, letter))
        }
        // Totp tidak punya pintasan yang hanya domain: kuncinya selalu domain + huruf email.
        if (folder != SettingsRepository.FOLDER_A2F) {
            val byDomain = accounts.filter { it.domain == rest }
            if (byDomain.isNotEmpty()) return byDomain.map { it.entry }
        }
        val domainPart = rest.dropLast(1)
        val letterPart = rest.last()
        return accounts.filter { it.domain == domainPart && it.letter == letterPart }.map { it.entry }
    }

    /**
     * Pasangan (ID entri, kata) untuk folder `num`. Kosong untuk kata lain.
     * "num" menampilkan semua entri; "num" + 1 digit terakhir (mis. num6) menyaring entri yang nomornya berakhiran digit itu.
     */
    fun findFolderEntryChoices(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<FolderChoice> {
        val nomor = SettingsRepository.FOLDER_NOMOR
        val key = currentWord.trim().lowercase(Locale.ROOT)
        val lastDigits: String? = when {
            key == nomor -> null
            key.startsWith(nomor) && NOMOR_LAST_DIGIT_REGEX.matches(key.removePrefix(nomor)) -> key.removePrefix(nomor)
            else -> return emptyList()
        }
        val matches = personalEntries.filter { entry ->
            !entry.deleted &&
                entry.word.isNotBlank() &&
                SettingsRepository.normalizeFolderPath(entry.folder) == nomor &&
                (lastDigits == null || entry.word.filter { it.isDigit() }.endsWith(lastDigits))
        }
        return rankByRecency(matches)
            .map { FolderChoice(it.id, it.word.trim()) }
            .distinctBy { it.word }
    }

    /**
     * Mengetik persis nama folder [SettingsRepository.FOLDER_NOMOR] ("num") menampilkan semua kata di folder itu.
     * Kosong untuk kata lain.
     */
    fun findFolderEntryWords(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<String> = findFolderEntryChoices(currentWord, personalEntries).map { it.word }

    /** Pasangan (ID entri, kata) untuk pintasan pwd/env. */
    fun findPagedShortcutChoices(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<FolderChoice> {
        val key = currentWord.trim().lowercase(Locale.ROOT)
        // "em" + huruf (mis. "ema") menyaring email; pintasan pribadi yang persis cocok tetap didahulukan.
        if (EMAIL_PREFIX_KEY_REGEX.matches(key) && personalEntries.none { entry ->
                !entry.deleted && (entry.shortcut.trim().equals(key, ignoreCase = true) ||
                    SettingsRepository.autoShortcut(entry.folder, entry.word).equals(key, ignoreCase = true))
            }
        ) {
            return emailChoices(personalEntries, key.removePrefix(EMAIL_TRIGGER))
        }
        // Frasa: pintasan phrs + huruf pertama kata pertama (mis. phrsa). Tampil sebagai kata pertama, sisipan seluruh frasa.
        if (key.startsWith(SettingsRepository.FOLDER_PHRS) && key.length > SettingsRepository.FOLDER_PHRS.length) {
            return frasaChoices(key, personalEntries)
        }
        // Kredensial: "env" menampilkan semua; "env" + domain (+ huruf email) menyaring. Lihat accountMatches.
        if (key.startsWith(ENV_TRIGGER)) {
            val matches = if (key == ENV_TRIGGER) {
                personalEntries.filter { entry ->
                    !entry.deleted && SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_ENV
                }
            } else {
                accountMatches(key, SettingsRepository.FOLDER_ENV, personalEntries)
            }
            // Tampilan disensor; sisipan tetap kata sandi utuh.
            return rankByRecency(matches)
                .map { FolderChoice(it.id, maskedEnvWord(displayWord(it)), displayWord(it)) }
                .filter { it.insertText.isNotEmpty() }
        }
        // "pwd" sendiri: pintasan pribadi yang persis "pwd" (folder apa pun) juga disensor, agar sandi tidak tampil utuh di bilah.
        if (key == SettingsRepository.FOLDER_KATA_SANDI) {
            val exact = personalEntries.filter { entry ->
                !entry.deleted && !isA2fEntry(entry) && !isTrashEntry(entry) &&
                    entry.shortcut.trim().equals(key, ignoreCase = true)
            }
            return rankByRecency(exact)
                .map { FolderChoice(it.id, maskedEnvWord(displayWord(it)), displayWord(it)) }
                .filter { it.insertText.isNotEmpty() }
        }
        if (!(key.startsWith(SettingsRepository.FOLDER_KATA_SANDI) && key.length > 2)) return emptyList()
        val matches = personalEntries.filter { entry ->
            !entry.deleted && SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_KATA_SANDI &&
                (SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KATA_SANDI, entry.word) == key ||
                    entry.shortcut.trim().equals(key, ignoreCase = true))
        }
        // Tampilan disensor seperti kredensial; sisipan tetap kata sandi utuh.
        return rankByRecency(matches)
            .map { FolderChoice(it.id, maskedEnvWord(displayWord(it)), displayWord(it)) }
            .filter { it.insertText.isNotEmpty() }
    }

    /** Frasa BIP39 yang pintasannya cocok. Frasa yang tidak bisa dibuka dilewati. */
    private fun frasaChoices(
        key: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<FolderChoice> {
        val matches = personalEntries.filter { entry ->
            !entry.deleted && SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_PHRS &&
                (SettingsRepository.autoShortcut(SettingsRepository.FOLDER_PHRS, entry.word) == key ||
                    entry.shortcut.trim().equals(key, ignoreCase = true))
        }
        return rankByRecency(matches).mapNotNull { entry ->
            val phrase = SettingsRepository.frasaPhraseOf(entry) ?: return@mapNotNull null
            FolderChoice(entry.id, displayWord(entry), phrase)
        }.filter { it.word.isNotEmpty() }
    }

    /**
     * Saran email untuk teks yang sudah diketik sepanjang [MIN_PREFIX_SUGGEST_LEN] karakter atau lebih,
     * mis. "joh" -> johnny@mail.com dari totp atau env.
     */
    fun findEmailPrefixChoices(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<FolderChoice> {
        val key = currentWord.trim().lowercase(Locale.ROOT)
        if (key.length < MIN_PREFIX_SUGGEST_LEN || key.any { it.isWhitespace() }) return emptyList()
        return emailChoices(personalEntries, key)
    }

    /** Kata sandi kredensial untuk tampilan saran: [ENV_VISIBLE_CHARS] karakter awal lalu "…". */
    internal fun maskedEnvWord(password: String): String =
        password.take(ENV_VISIBLE_CHARS) + "…"

    /** Email dari folder totp dan env, unik (tanpa huruf besar/kecil), diurutkan abjad. */
    private fun emailChoices(
        personalEntries: List<PersonalDictionaryEntry>,
        emailPrefix: String = ""
    ): List<FolderChoice> {
        val prefix = emailPrefix.lowercase(Locale.ROOT)
        return personalEntries
            .asSequence()
            .filter { entry ->
                val norm = SettingsRepository.normalizeFolderPath(entry.folder)
                !entry.deleted &&
                    (norm == SettingsRepository.FOLDER_A2F || norm == SettingsRepository.FOLDER_ENV)
            }
            // Kredensial menyimpan "kata sandi\ndomain\nemail": email ada di kolom ketiga, bukan kata pertama.
            .map { entry -> entry.id to SettingsRepository.accountEmailOf(entry.folder, entry.word) }
            .filter { (_, email) -> EMAIL_LINE_REGEX.matches(email) }
            .filter { (_, email) -> email.lowercase(Locale.ROOT).startsWith(prefix) }
            .distinctBy { (_, email) -> email.lowercase(Locale.ROOT) }
            .sortedBy { (_, email) -> email.lowercase(Locale.ROOT) }
            .map { (id, email) -> FolderChoice(id, email) }
            .toList()
    }

    /** Hasil lengkap untuk pintasan pwd/env, terpisah dari tiga saran kata biasa. */
    fun findPagedShortcutWords(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<String> = findPagedShortcutChoices(currentWord, personalEntries).map { it.word }

    private fun getOrBuildIndex(personalEntries: List<PersonalDictionaryEntry>): IndexedDictionary {
        val current = cachedIndex
        val isUnmodifiable = UNMODIFIABLE_LIST_MARKER.isInstance(personalEntries)
        if (current != null) {
            if (isUnmodifiable && current.isUnmodifiableSnapshot && current.sourceIdentity === personalEntries) {
                return current
            }
            if (current.sourceSnapshot == personalEntries) {
                return current
            }
        }

        val snapshot = personalEntries.toList()
        val active = ArrayList<PersonalDictionaryEntry>(snapshot.size)
        for (entry in snapshot) {
            if (!entry.deleted && !isA2fEntry(entry) && !isTrashEntry(entry)) active.add(entry)
        }
        // Place shortcut-bearing entries first so they take priority in defaults and prefix buckets.
        active.sortByDescending { it.shortcut.isNotBlank() }

        val shortcutMap = HashMap<String, MutableList<PersonalDictionaryEntry>>(active.size)
        val shortcutWordsSeen = HashMap<String, MutableSet<String>>(active.size)
        val seenLowerWords = HashSet<String>(active.size)
        val shortcutOwnedLowerWords = HashSet<String>(active.size)
        val wordsByPrefix = HashMap<String, MutableList<Pair<String, String>>>(active.size * 4)
        val fullTextByLowerLabel = HashMap<String, String>()

        for (entry in active) {
            val trimmedWord = displayWord(entry)
            if (trimmedWord.isBlank()) continue
            val lowerWord = trimmedWord.lowercase(Locale.ROOT)
            val shortcutOnly = isShortcutOnlyFolder(entry.folder)
            val insertText = insertTextOf(entry, trimmedWord)
            // Frasa tidak pernah masuk peta pintasan biasa; hanya lewat findPagedShortcutChoices.
            val isFrasa = SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_PHRS

            if (entry.shortcut.isNotBlank() && !isFrasa) {
                if (!shortcutOnly) {
                    shortcutOwnedLowerWords.add(lowerWord)
                }
                val key = entry.shortcut.trim().lowercase(Locale.ROOT)
                val seenForKey = shortcutWordsSeen.getOrPut(key) { HashSet(4) }
                if (seenForKey.add(lowerWord)) {
                    shortcutMap.getOrPut(key) { ArrayList(2) }.add(entry.copy(word = insertText))
                }
            }

            // Sensitive folders (pwd & env) must NEVER leak into idle, exact, or prefix suggestions.
            if (shortcutOnly) continue

            if (seenLowerWords.add(lowerWord)) {
                if (insertText != trimmedWord) fullTextByLowerLabel[lowerWord] = insertText
                val maxLen = minOf(lowerWord.length, MAX_INDEX_PREFIX_LEN)
                for (length in 1..maxLen) {
                    wordsByPrefix.getOrPut(lowerWord.substring(0, length)) { ArrayList(4) }.add(lowerWord to trimmedWord)
                }
            }
        }

        // Email (A2F) dan website (A2F, Kredensial) ikut jadi saran setelah MIN_PREFIX_SUGGEST_LEN karakter.
        // Hanya masuk indeks prefix; tidak masuk defaults (idle) dan tidak mengubah pintasan.
        for (entry in snapshot) {
            if (entry.deleted || isTrashEntry(entry)) continue
            for (contact in contactWords(entry)) {
                val lowerContact = contact.lowercase(Locale.ROOT)
                if (!seenLowerWords.add(lowerContact)) continue
                val maxLen = minOf(lowerContact.length, MAX_INDEX_PREFIX_LEN)
                for (length in 1..maxLen) {
                    wordsByPrefix.getOrPut(lowerContact.substring(0, length)) { ArrayList(4) }.add(lowerContact to contact)
                }
            }
        }

        val built = IndexedDictionary(
            sourceIdentity = personalEntries,
            isUnmodifiableSnapshot = isUnmodifiable,
            sourceSnapshot = snapshot,
            shortcutMap = shortcutMap,
            wordsByPrefix = wordsByPrefix,
            fullTextByLowerLabel = fullTextByLowerLabel,
            wordLowerSet = seenLowerWords,
            shortcutOwnedLowerWords = shortcutOwnedLowerWords
        )
        cachedIndex = built
        return built
    }

    /** Pasangan (label, teks sisipan) untuk pintasan biasa, urut dari yang paling baru diubah. */
    private fun shortcutCandidates(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<Pair<String, String>> {
        if (currentWord.isEmpty() || personalEntries.isEmpty()) return emptyList()
        if (currentWord.trim().lowercase(Locale.ROOT) == ENV_TRIGGER) {
            return findPagedShortcutWords(currentWord, personalEntries).distinct().map { it to it }
        }
        val index = getOrBuildIndex(personalEntries)
        val rawMatches = index.shortcutMap[currentWord.trim().lowercase(Locale.ROOT)] ?: return emptyList()
        val ordered = if (rawMatches.size <= 1) rawMatches else rawMatches.sortedByDescending { it.updatedAtMillis }
        return ordered.map { displayWord(it) to it.word }
    }

    fun findShortcutMatches(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<String> = shortcutCandidates(currentWord, personalEntries).map { it.first }

    fun findShortcutMatch(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): String? {
        val matches = findShortcutMatches(currentWord, personalEntries)
        return if (matches.size == 1) matches.first() else null
    }

    fun getSuggestions(
        currentWord: String,
        previousWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): SuggestionResult {
        val index = getOrBuildIndex(personalEntries)
        val boundedWord = if (currentWord.length > 30) currentWord.takeLast(30) else currentWord
        // Tidak sedang mengetik (kosong, atau baru selesai spasi): bilah saran dikosongkan.
        if (boundedWord.isEmpty() || boundedWord.isBlank()) {
            return SuggestionResult(primaryAutoCorrect = null, suggestions = emptyList())
        }

        val lowerWord = boundedWord.lowercase(Locale.ROOT)
        val shortcutMatches = shortcutCandidates(boundedWord, personalEntries)
        val primaryShortcut = if (shortcutMatches.size == 1) shortcutMatches.first().first else null
        // Kamus pribadi baru menyarankan kata setelah MIN_PREFIX_SUGGEST_LEN karakter (pintasan tetap berlaku dari huruf pertama).
        val prefixSuggestAllowed = boundedWord.length >= MIN_PREFIX_SUGGEST_LEN
        val exactPersonalExists = prefixSuggestAllowed && index.wordLowerSet.contains(lowerWord)

        val preserveCaps = boundedWord[0].isUpperCase()
        fun applyCase(w: String): String =
            if (preserveCaps && w.isNotEmpty()) w.replaceFirstChar { it.uppercaseChar() } else w

        // Pasangan (label, teks sisipan). Label = yang tampil di bilah; sisipan = isi utuh untuk entri multi-baris.
        val candidates = ArrayList<Pair<String, String>>(3)
        val seenLowerCandidates = HashSet<String>(6)

        fun addCandidate(label: String, insert: String): Boolean {
            if (candidates.size >= 3) return false
            val lower = label.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty() || !seenLowerCandidates.add(lower)) return false
            candidates.add(label to insert)
            return true
        }

        fun result() = SuggestionResult(
            primaryAutoCorrect = primaryShortcut,
            suggestions = candidates.map { it.first },
            insertTexts = candidates.filter { it.second != it.first }.associate { it.first to it.second }
        )

        // Priority 1: Personal dictionary shortcut matches (including pwd & env).
        for ((label, insert) in shortcutMatches) {
            if (!addCandidate(label, insert)) break
        }
        if (candidates.size >= 3) return result()

        val lookupPrefix = if (lowerWord.length > MAX_INDEX_PREFIX_LEN) {
            lowerWord.substring(0, MAX_INDEX_PREFIX_LEN)
        } else {
            lowerWord
        }

        // Gather non-sensitive matches strictly from Kamus Pribadi
        val rankedPool = ArrayList<Pair<Pair<String, String>, Double>>(16)
        val seenPoolLower = HashSet<String>(16)

        if (exactPersonalExists) {
            seenPoolLower.add(lowerWord)
            val shortcutBonus = if (index.shortcutOwnedLowerWords.contains(lowerWord)) {
                SHORTCUT_PERSONALIZATION_BONUS
            } else {
                0.0
            }
            val insert = index.fullTextByLowerLabel[lowerWord] ?: boundedWord
            rankedPool.add((boundedWord to insert) to (shortcutBonus + 5.0))
        }

        val personalBucket = if (prefixSuggestAllowed) index.wordsByPrefix[lookupPrefix] else null
        if (personalBucket != null) {
            for ((lowerDict, rawDict) in personalBucket) {
                if (lowerDict != lowerWord && lowerDict.startsWith(lowerWord) && seenPoolLower.add(lowerDict)) {
                    val styled = applyCase(rawDict)
                    val fullText: String? = index.fullTextByLowerLabel[lowerDict]
                    val insert: String = if (fullText != null) applyCase(fullText) else styled
                    val shortcutBonus = if (index.shortcutOwnedLowerWords.contains(lowerDict)) {
                        SHORTCUT_PERSONALIZATION_BONUS
                    } else {
                        0.0
                    }
                    // Kata yang panjangnya paling dekat dengan ketikan lebih dulu (mis. "ter" -> "terima" sebelum "terima kasih").
                    val closeness = 3.0 / (1.0 + (lowerDict.length - lowerWord.length).coerceAtLeast(0))
                    rankedPool.add((styled to insert) to (shortcutBonus + 2.0 + closeness))
                }
            }
        }

        rankedPool.sortByDescending { it.second }
        for ((pair, _) in rankedPool) {
            if (!addCandidate(pair.first, pair.second)) break
        }

        return result()
    }
}
