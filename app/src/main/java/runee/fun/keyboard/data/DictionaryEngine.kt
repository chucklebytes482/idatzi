package runee.`fun`.keyboard.data

import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import runee.`fun`.keyboard.model.WordPersonalityStat
import java.util.Locale

data class SuggestionResult(
    val primaryAutoCorrect: String? = null,
    val suggestions: List<String> = emptyList()
)

/**
 * Satu kata folder (num, pw, kred, frasa) beserta ID entri asalnya, untuk statistik pemakaian.
 * [word] adalah teks yang tampil di bilah; [insertText] adalah teks yang disisipkan (frasa: seluruh frasa).
 */
data class FolderChoice(
    val entryId: String,
    val word: String,
    val insertText: String = word,
    /** Entri folder situs: tap harus mengganti awalan yang sudah diketik dengan seluruh entri. */
    val siteEntry: Boolean = false
)

/** Akun aut/kred dengan label domain dan huruf pertama email yang sudah dihitung. */
private class AccountRef(val entry: PersonalDictionaryEntry, val domain: String, val letter: Char?)

object DictionaryEngine {

    private val UNMODIFIABLE_LIST_MARKER: Class<*> =
        java.util.Collections.unmodifiableList(emptyList<PersonalDictionaryEntry>()).javaClass

    private const val MAX_INDEX_PREFIX_LEN = 16
    /** Saran kata dari kamus pribadi dan saran email/situs baru muncul setelah sekian karakter diketik. */
    const val MIN_PREFIX_SUGGEST_LEN = 5
    /** Token setelah titik (mis. "dc.") atau token situs mulai disarankan dari sekian karakter. */
    const val SITE_TOKEN_MIN_LEN = 5
    /** Jumlah karakter awal kata sandi kredensial yang ditampilkan; sisanya disensor dengan "…". */
    const val KRED_VISIBLE_CHARS = 5

    /** Mengetik ini (utuh) menampilkan semua entri kredensial di bilah saran. */
    const val KRED_TRIGGER = "kred"
    /** "em" + huruf a-z menyaring email dari folder aut dan kred yang diawali huruf itu. "em" saja tidak menampilkan email. */
    const val EMAIL_TRIGGER = "em"
    private val EMAIL_PREFIX_KEY_REGEX = Regex("^em[a-z]+$")
    private val NOMOR_LAST_DIGIT_REGEX = Regex("^[0-9]$")
    private val EMAIL_LINE_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private const val SHORTCUT_PERSONALIZATION_BONUS = 25.0

    private class IndexedDictionary(
        val sourceIdentity: List<PersonalDictionaryEntry>,
        val isUnmodifiableSnapshot: Boolean,
        val sourceSnapshot: List<PersonalDictionaryEntry>,
        val shortcutMap: Map<String, List<PersonalDictionaryEntry>>,
        val wordsByPrefix: Map<String, List<Pair<String, String>>>,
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

    private fun isShortcutOnlyFolder(folder: String): Boolean {
        val norm = SettingsRepository.normalizeFolderPath(folder)
        return norm == SettingsRepository.FOLDER_KATA_SANDI ||
            norm == SettingsRepository.FOLDER_KREDENSIAL ||
            norm == SettingsRepository.FOLDER_FRASA ||
            norm == SettingsRepository.FOLDER_A2F
    }

    /**
     * Entri A2F (kode 2FA) dipisah total dari indeks: tidak pernah jadi kata saran,
     * dan pintasannya hanya dibaca lewat [findA2fEntries].
     */
    fun isA2fEntry(entry: PersonalDictionaryEntry): Boolean =
        SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_A2F

    /**
     * Kata kontak yang boleh jadi saran: email dan website pada A2F (aut), website pada Kredensial (kred).
     * Kata sandi (baris pertama kred) dan pw tidak pernah jadi saran.
     */
    fun contactWords(entry: PersonalDictionaryEntry): List<String> {
        val parts = entry.word.split('\n')
        val words = when (SettingsRepository.normalizeFolderPath(entry.folder)) {
            SettingsRepository.FOLDER_A2F -> listOf(
                parts.getOrElse(0) { "" }.trim(),
                SettingsRepository.normalizeWebsiteDomain(parts.getOrElse(1) { "" })
            )
            SettingsRepository.FOLDER_KREDENSIAL -> listOf(
                SettingsRepository.normalizeWebsiteDomain(parts.getOrElse(1) { "" })
            )
            else -> emptyList()
        }
        return words.filter { it.isNotEmpty() }
    }

    /** Entri di Sampah tidak pernah muncul di saran. */
    fun isTrashEntry(entry: PersonalDictionaryEntry): Boolean =
        SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_SAMPAH

    /** Kunci pemakaian entri di peta personalitas. Hanya ID, tanpa isi kredensial. */
    fun entryUsageKey(entryId: String): String = "entry:${entryId.trim()}".lowercase(Locale.ROOT)

    /** Urutan folder: paling sering dipakai dulu, lalu yang paling baru diubah. */
    private fun rankByUsage(
        entries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat>,
        nowMillis: Long
    ): List<PersonalDictionaryEntry> {
        if (personality.isEmpty()) return entries.sortedByDescending { it.updatedAtMillis }
        return entries.sortedWith(
            compareByDescending<PersonalDictionaryEntry> {
                personalityScore(entryUsageKey(it.id), personality, nowMillis)
            }.thenByDescending { it.updatedAtMillis }
        )
    }

    /**
     * Akun A2F aktif yang cocok dengan [currentWord]. Bentuk kunci dan aturannya: lihat [accountMatches].
     * "autgoogle" -> semua akun google; "autgooglea" -> akun google yang emailnya diawali a.
     * Pintasan dihitung ulang dari isi entri, jadi kolom pintasan yang tersimpan tidak dipakai untuk mencocokkan.
     * Urutan: paling sering dipakai, lalu yang paling baru diubah.
     */
    fun findA2fEntries(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<PersonalDictionaryEntry> {
        val matches = accountMatches(
            currentWord.trim().lowercase(Locale.ROOT),
            SettingsRepository.FOLDER_A2F,
            personalEntries
        ) { entry -> entry.secretCipher.isNotBlank() }
        return rankByUsage(matches, personality, nowMillis)
    }

    /**
     * Akun di [folder] (aut atau kred) yang cocok dengan [key] yang sudah huruf kecil. Kode folder = awalan pintasan.
     * - Awalan saja ("aut") tidak cocok dengan apa pun.
     * - Awalan + label domain ("autgoogle") cocok dengan semua akun domain itu.
     * - Awalan + label domain + satu huruf ("autgooglea") cocok dengan akun domain itu yang huruf pertama emailnya a.
     *   Ini hanya dipakai kalau tidak ada domain yang labelnya persis sama dengan sisa kunci.
     * Label domain dicocokkan utuh: "autgoogle" tidak cocok dengan domain googleplay. Akun tanpa website tidak pernah cocok.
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
        val byDomain = accounts.filter { it.domain == rest }
        if (byDomain.isNotEmpty()) return byDomain.map { it.entry }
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
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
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
        return rankByUsage(matches, personality, nowMillis)
            .map { FolderChoice(it.id, it.word.trim()) }
            .distinctBy { it.word }
    }

    /** Karakter yang dianggap bagian dari satu token situs. Titik, garis miring, ?, =, & dan : memisahkan token. */
    private fun isSiteTokenChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '_' || c == '-' || c == '\''

    /**
     * Entri folder `site` (mis. "v20.kuramanime.ing/quick/ongoing?order_by=updated") yang token-nya diawali [currentWord].
     * Token dipisah oleh karakter non-kata (titik, garis miring, ?, =, dst.). Hanya token setelah karakter pertama
     * yang dicek; kecocokan dari awal kata sudah dilayani saran kata biasa. Butuh minimal [SITE_TOKEN_MIN_LEN] karakter.
     * Label dan teks sisipan = seluruh entri. Tap menggantikan teks yang sudah diketik (lihat [typedSiteSpanLength]).
     */
    fun findSiteTokenChoices(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<FolderChoice> {
        val key = currentWord.trim().lowercase(Locale.ROOT)
        if (key.length < SITE_TOKEN_MIN_LEN || !key.all { isSiteTokenChar(it) }) return emptyList()
        val matches = ArrayList<PersonalDictionaryEntry>()
        for (entry in personalEntries) {
            if (entry.deleted || entry.word.isBlank()) continue
            if (SettingsRepository.normalizeFolderPath(entry.folder) != SettingsRepository.FOLDER_SITUS) continue
            val word = displayWord(entry)
            var prevIsTokenChar = false
            for (idx in word.indices) {
                val isTokenChar = isSiteTokenChar(word[idx])
                if (isTokenChar && !prevIsTokenChar && idx > 0 &&
                    word.regionMatches(idx, key, 0, key.length, ignoreCase = true)
                ) {
                    matches.add(entry)
                    break
                }
                prevIsTokenChar = isTokenChar
            }
        }
        return rankByUsage(matches, personality, nowMillis)
            .map { FolderChoice(it.id, displayWord(it), displayWord(it), siteEntry = true) }
            .distinctBy { it.insertText }
    }

    /**
     * Teks sebelum kursor yang berakhir dengan "X." (X minimal [SITE_TOKEN_MIN_LEN] karakter), mis. "dc.".
     * Menyarankan entri situs yang punya "X." di batas token, mis. "dc." -> "dc.console.alibabacloud.com".
     */
    fun findSiteDotChoices(
        textBeforeCursor: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<FolderChoice> {
        val text = textBeforeCursor.lowercase(Locale.ROOT)
        if (!text.endsWith(".")) return emptyList()
        val token = text.dropLast(1).takeLastWhile { isSiteTokenChar(it) }
        if (token.length < SITE_TOKEN_MIN_LEN) return emptyList()
        val key = "$token."
        val matches = ArrayList<PersonalDictionaryEntry>()
        for (entry in personalEntries) {
            if (entry.deleted || entry.word.isBlank()) continue
            if (SettingsRepository.normalizeFolderPath(entry.folder) != SettingsRepository.FOLDER_SITUS) continue
            val word = displayWord(entry)
            for (idx in word.indices) {
                if ((idx == 0 || !isSiteTokenChar(word[idx - 1])) &&
                    word.regionMatches(idx, key, 0, key.length, ignoreCase = true)
                ) {
                    matches.add(entry)
                    break
                }
            }
        }
        return rankByUsage(matches, personality, nowMillis)
            .map { FolderChoice(it.id, displayWord(it), displayWord(it), siteEntry = true) }
            .distinctBy { it.insertText }
    }

    /**
     * Panjang teks di akhir [before] yang sudah diketik dan merupakan bagian [entry] yang dimulai di batas token.
     * Contoh: "v20.kur" dengan "v20.kuramanime.ing/..." -> 7; "x.dc." dengan "dc.console..." -> 3; "abv20." -> 0.
     * Dipakai untuk mengganti seluruh teks yang sudah diketik dengan entri lengkap. Mengembalikan 0 jika tidak cocok.
     */
    fun typedSiteSpanLength(before: String, entry: String): Int {
        val text = before.lowercase(Locale.ROOT)
        val target = entry.lowercase(Locale.ROOT)
        for (len in minOf(text.length, target.length) downTo 1) {
            val start = text.length - len
            if (start > 0 && isSiteTokenChar(text[start - 1])) continue
            for (p in target.indices) {
                if (p + len > target.length) break
                if (p > 0 && isSiteTokenChar(target[p - 1])) continue
                if (target.regionMatches(p, text, start, len)) return len
            }
        }
        return 0
    }

    /**
     * Mengetik persis nama folder [SettingsRepository.FOLDER_NOMOR] ("num") menampilkan semua kata di folder itu.
     * Kosong untuk kata lain.
     */
    fun findFolderEntryWords(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<String> = findFolderEntryChoices(currentWord, personalEntries, personality, nowMillis).map { it.word }

    /** Pasangan (ID entri, kata) untuk pintasan pw/kred. */
    fun findPagedShortcutChoices(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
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
        // Frasa: pintasan frasa + huruf pertama kata pertama (mis. frasaa). Tampil sebagai kata pertama, sisipan seluruh frasa.
        if (key.startsWith(SettingsRepository.FOLDER_FRASA) && key.length > SettingsRepository.FOLDER_FRASA.length) {
            return frasaChoices(key, personalEntries, personality, nowMillis)
        }
        // Kredensial: "kred" menampilkan semua; "kred" + domain (+ huruf email) menyaring. Lihat accountMatches.
        if (key.startsWith(KRED_TRIGGER)) {
            val matches = if (key == KRED_TRIGGER) {
                personalEntries.filter { entry ->
                    !entry.deleted && SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_KREDENSIAL
                }
            } else {
                accountMatches(key, SettingsRepository.FOLDER_KREDENSIAL, personalEntries)
            }
            // Tampilan disensor; sisipan tetap kata sandi utuh.
            return rankByUsage(matches, personality, nowMillis)
                .map { FolderChoice(it.id, maskedKredWord(displayWord(it)), displayWord(it)) }
                .filter { it.insertText.isNotEmpty() }
        }
        if (!(key.startsWith(SettingsRepository.FOLDER_KATA_SANDI) && key.length > 2)) return emptyList()
        val matches = personalEntries.filter { entry ->
            !entry.deleted && SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_KATA_SANDI &&
                (SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KATA_SANDI, entry.word) == key ||
                    entry.shortcut.trim().equals(key, ignoreCase = true))
        }
        return rankByUsage(matches, personality, nowMillis)
            .map { FolderChoice(it.id, displayWord(it)) }
            .filter { it.word.isNotEmpty() }
    }

    /** Frasa BIP39 yang pintasannya cocok. Frasa yang tidak bisa dibuka dilewati. */
    private fun frasaChoices(
        key: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat>,
        nowMillis: Long
    ): List<FolderChoice> {
        val matches = personalEntries.filter { entry ->
            !entry.deleted && SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_FRASA &&
                (SettingsRepository.autoShortcut(SettingsRepository.FOLDER_FRASA, entry.word) == key ||
                    entry.shortcut.trim().equals(key, ignoreCase = true))
        }
        return rankByUsage(matches, personality, nowMillis).mapNotNull { entry ->
            val phrase = SettingsRepository.frasaPhraseOf(entry) ?: return@mapNotNull null
            FolderChoice(entry.id, displayWord(entry), phrase)
        }.filter { it.word.isNotEmpty() }
    }

    /**
     * Saran email untuk teks yang sudah diketik sepanjang [MIN_PREFIX_SUGGEST_LEN] karakter atau lebih,
     * mis. "joh" -> johnny@mail.com dari aut atau kred. Dipakai bilah saran sebelum saran situs.
     */
    fun findEmailPrefixChoices(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>
    ): List<FolderChoice> {
        val key = currentWord.trim().lowercase(Locale.ROOT)
        if (key.length < MIN_PREFIX_SUGGEST_LEN || key.any { it.isWhitespace() }) return emptyList()
        return emailChoices(personalEntries, key)
    }

    /** Kata sandi kredensial untuk tampilan saran: [KRED_VISIBLE_CHARS] karakter awal lalu "…". */
    internal fun maskedKredWord(password: String): String =
        password.take(KRED_VISIBLE_CHARS) + "…"

    /** Email dari folder aut dan kred, unik (tanpa huruf besar/kecil), diurutkan abjad. */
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
                    (norm == SettingsRepository.FOLDER_A2F || norm == SettingsRepository.FOLDER_KREDENSIAL)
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

    /** Hasil lengkap untuk pintasan pw/kred, terpisah dari tiga saran kata biasa. */
    fun findPagedShortcutWords(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<String> = findPagedShortcutChoices(currentWord, personalEntries, personality, nowMillis).map { it.word }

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

        for (entry in active) {
            val trimmedWord = displayWord(entry)
            if (trimmedWord.isBlank()) continue
            val lowerWord = trimmedWord.lowercase(Locale.ROOT)
            val shortcutOnly = isShortcutOnlyFolder(entry.folder)
            // Frasa tidak pernah masuk peta pintasan biasa; hanya lewat findPagedShortcutChoices.
            val isFrasa = SettingsRepository.normalizeFolderPath(entry.folder) == SettingsRepository.FOLDER_FRASA

            if (entry.shortcut.isNotBlank() && !isFrasa) {
                if (!shortcutOnly) {
                    shortcutOwnedLowerWords.add(lowerWord)
                }
                val key = entry.shortcut.trim().lowercase(Locale.ROOT)
                val seenForKey = shortcutWordsSeen.getOrPut(key) { HashSet(4) }
                if (seenForKey.add(lowerWord)) {
                    shortcutMap.getOrPut(key) { ArrayList(2) }.add(entry.copy(word = trimmedWord))
                }
            }

            // Sensitive folders (pw & kred) must NEVER leak into idle, exact, or prefix suggestions.
            if (shortcutOnly) continue

            if (seenLowerWords.add(lowerWord)) {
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
            wordLowerSet = seenLowerWords,
            shortcutOwnedLowerWords = shortcutOwnedLowerWords
        )
        cachedIndex = built
        return built
    }

    fun personalityScore(
        word: String,
        personality: Map<String, WordPersonalityStat>,
        nowMillis: Long = System.currentTimeMillis()
    ): Double = personalityScoreForKey(word.trim().lowercase(Locale.ROOT), personality, nowMillis)

    /** Sama seperti [personalityScore], tapi kunci sudah di-trim dan lowercase (tanpa alokasi ulang per kandidat). */
    private fun personalityScoreForKey(
        key: String,
        personality: Map<String, WordPersonalityStat>,
        nowMillis: Long
    ): Double {
        if (personality.isEmpty()) return 0.0
        val stat = personality[key] ?: return 0.0
        if (stat.usageCount <= 0) return 0.0
        val ageDays = ((nowMillis - stat.lastUsedMillis).coerceAtLeast(0L)) / 86_400_000.0
        val recencyBonus = 50.0 / (1.0 + ageDays)
        return stat.usageCount.toDouble() * 100.0 + recencyBonus
    }

    fun findShortcutMatches(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<String> {
        if (currentWord.isEmpty() || personalEntries.isEmpty()) return emptyList()
        if (currentWord.trim().lowercase(Locale.ROOT) == KRED_TRIGGER) {
            return findPagedShortcutWords(currentWord, personalEntries).distinct()
        }
        val index = getOrBuildIndex(personalEntries)
        val rawMatches = index.shortcutMap[currentWord.trim().lowercase(Locale.ROOT)] ?: return emptyList()
        if (rawMatches.size <= 1) return rawMatches.map { it.word }
        return rawMatches
            .sortedWith(
                compareByDescending<PersonalDictionaryEntry> {
                    personalityScore(it.word, personality, nowMillis)
                }.thenByDescending { it.updatedAtMillis }
            )
            .map { it.word }
    }

    fun findShortcutMatch(
        currentWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): String? {
        val matches = findShortcutMatches(currentWord, personalEntries, personality, nowMillis)
        return if (matches.size == 1) matches.first() else null
    }

    fun getSuggestions(
        currentWord: String,
        previousWord: String,
        personalEntries: List<PersonalDictionaryEntry>,
        personality: Map<String, WordPersonalityStat> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): SuggestionResult {
        val index = getOrBuildIndex(personalEntries)
        val boundedWord = if (currentWord.length > 30) currentWord.takeLast(30) else currentWord
        // Tidak sedang mengetik (kosong, atau baru selesai spasi): bilah saran dikosongkan.
        if (boundedWord.isEmpty() || boundedWord.isBlank()) {
            return SuggestionResult(primaryAutoCorrect = null, suggestions = emptyList())
        }

        val lowerWord = boundedWord.lowercase(Locale.ROOT)
        val shortcutMatches = findShortcutMatches(boundedWord, personalEntries, personality, nowMillis)
        val primaryShortcut = if (shortcutMatches.size == 1) shortcutMatches.first() else null
        // Kamus pribadi baru menyarankan kata setelah MIN_PREFIX_SUGGEST_LEN karakter (pintasan tetap berlaku dari huruf pertama).
        val prefixSuggestAllowed = boundedWord.length >= MIN_PREFIX_SUGGEST_LEN
        val exactPersonalExists = prefixSuggestAllowed && index.wordLowerSet.contains(lowerWord)

        val preserveCaps = boundedWord[0].isUpperCase()
        fun applyCase(w: String): String =
            if (preserveCaps && w.isNotEmpty()) w.replaceFirstChar { it.uppercaseChar() } else w

        val candidates = ArrayList<String>(3)
        val seenLowerCandidates = HashSet<String>(6)

        fun addCandidate(raw: String): Boolean {
            if (candidates.size >= 3) return false
            val lower = raw.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty() || !seenLowerCandidates.add(lower)) return false
            candidates.add(raw)
            return true
        }

        // Priority 1: Personal dictionary shortcut matches (including pw & kred).
        for (match in shortcutMatches) {
            if (!addCandidate(match)) break
        }
        if (candidates.size >= 3) {
            return SuggestionResult(
                primaryAutoCorrect = primaryShortcut,
                suggestions = candidates.take(3)
            )
        }

        val lookupPrefix = if (lowerWord.length > MAX_INDEX_PREFIX_LEN) {
            lowerWord.substring(0, MAX_INDEX_PREFIX_LEN)
        } else {
            lowerWord
        }

        // Gather non-sensitive matches strictly from Kamus Pribadi
        val rankedPool = ArrayList<Pair<String, Double>>(16)
        val seenPoolLower = HashSet<String>(16)

        if (exactPersonalExists) {
            seenPoolLower.add(lowerWord)
            val baseScore = personalityScoreForKey(lowerWord, personality, nowMillis)
            val shortcutBonus = if (index.shortcutOwnedLowerWords.contains(lowerWord)) {
                SHORTCUT_PERSONALIZATION_BONUS
            } else {
                0.0
            }
            rankedPool.add(boundedWord to (baseScore + shortcutBonus + 5.0))
        }

        val personalBucket = if (prefixSuggestAllowed) index.wordsByPrefix[lookupPrefix] else null
        if (personalBucket != null) {
            for ((lowerDict, rawDict) in personalBucket) {
                if (lowerDict != lowerWord && lowerDict.startsWith(lowerWord) && seenPoolLower.add(lowerDict)) {
                    val styled = applyCase(rawDict)
                    val score = personalityScoreForKey(lowerDict, personality, nowMillis)
                    val shortcutBonus = if (index.shortcutOwnedLowerWords.contains(lowerDict)) {
                        SHORTCUT_PERSONALIZATION_BONUS
                    } else {
                        0.0
                    }
                    // Kata yang panjangnya paling dekat dengan ketikan lebih dulu (mis. "ter" -> "terima" sebelum "terima kasih").
                    val closeness = 3.0 / (1.0 + (lowerDict.length - lowerWord.length).coerceAtLeast(0))
                    rankedPool.add(styled to (score + shortcutBonus + 2.0 + closeness))
                }
            }
        }

        rankedPool.sortByDescending { it.second }
        for ((word, _) in rankedPool) {
            if (!addCandidate(word)) break
        }

        return SuggestionResult(
            primaryAutoCorrect = primaryShortcut,
            suggestions = candidates.take(3)
        )
    }
}
