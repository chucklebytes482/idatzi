package runee.`fun`.keyboard

import runee.`fun`.keyboard.data.DictionaryEngine
import runee.`fun`.keyboard.data.SettingsRepository
import runee.`fun`.keyboard.model.PersonalDictionaryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoShortcutTest {
    private fun e(id: String, shortcut: String, folder: String, deleted: Boolean = false) =
        PersonalDictionaryEntry(id = id, word = id, shortcut = shortcut, folder = folder, deleted = deleted)

    @Test
    fun pwShortcutUsesFirstCharPlusPw() {
        assertEquals("pwdg", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KATA_SANDI, "Github"))
    }

    @Test
    fun numFolderHasNoAutoShortcut() {
        assertEquals("", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_NOMOR, "081234567890"))
        assertFalse(SettingsRepository.isShortcutLockedFolder(SettingsRepository.FOLDER_NOMOR))
    }

    @Test
    fun lockedFoldersArePwAutKred() {
        listOf(SettingsRepository.FOLDER_KATA_SANDI,
            SettingsRepository.FOLDER_A2F, SettingsRepository.FOLDER_KREDENSIAL).forEach {
            assertTrue(it, SettingsRepository.isShortcutLockedFolder(it))
        }
    }

    @Test
    fun kredShortcutUsesWebsiteMainDomain() {
        assertEquals(
            "envgithub",
            SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KREDENSIAL, "budi\ngithub.com")
        )
        assertEquals(
            "envgithub",
            SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KREDENSIAL, "budi\nhttps://www.github.com/login")
        )
    }

    @Test
    fun kredAndAutSharedMainDomainUsesSameShortcutPrefix() {
        assertEquals("envbca", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KREDENSIAL, "ani\nbca.co.id"))
        assertEquals("totpbbcx", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "x@y.com\nwww.bbc.co.uk"))
    }

    @Test
    fun kredWithoutWebsiteGetsNoShortcut() {
        assertEquals("", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KREDENSIAL, "BCA"))
    }

    @Test
    fun kredKeywordShowsActiveCredentialsOnly() {
        val kred1 = PersonalDictionaryEntry(id = "k1", word = "budi\ngithub.com", shortcut = "envgithub",
            folder = SettingsRepository.FOLDER_KREDENSIAL, updatedAtMillis = 1L)
        val kred2 = PersonalDictionaryEntry(id = "k2", word = "ani\nbca.co.id", shortcut = "envbca",
            folder = SettingsRepository.FOLDER_KREDENSIAL, updatedAtMillis = 2L)
        val trashedKred = PersonalDictionaryEntry(id = "k3", word = "old\nold.com", shortcut = "",
            folder = SettingsRepository.FOLDER_KREDENSIAL, deleted = true, updatedAtMillis = 3L)
        val result = DictionaryEngine.findShortcutMatches("env", listOf(kred1, kred2, trashedKred))
        // Tampilan env disensor: 5 karakter awal lalu "…".
        assertEquals(listOf("ani…", "budi…"), result)
    }

    @Test
    fun threeLettersOfPersonalWordDoNotShowKredential() {
        val pribadi = PersonalDictionaryEntry(id = "p1", word = "kredit", shortcut = "",
            folder = SettingsRepository.FOLDER_PRIBADI)
        assertEquals(emptyList<String>(), DictionaryEngine.findShortcutMatches("kre", listOf(pribadi)))
    }

    @Test
    fun suggestionsNeedThreeCharsBeforePrefixMatch() {
        val pribadi = PersonalDictionaryEntry(id = "w1", word = "selamat", shortcut = "",
            folder = SettingsRepository.FOLDER_PRIBADI)
        assertTrue(DictionaryEngine.getSuggestions("se", "", listOf(pribadi)).suggestions.isEmpty())
        assertTrue(DictionaryEngine.getSuggestions("sel", "", listOf(pribadi)).suggestions.contains("selamat"))
        assertTrue(DictionaryEngine.getSuggestions("sela", "", listOf(pribadi)).suggestions.contains("selamat"))
    }

    @Test
    fun autShortcutUsesWebsiteMainDomainAndEmailLetter() {
        assertEquals(
            "totpgoogleb",
            SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "budi@x.com\ngoogle.com")
        )
        assertEquals(
            "totpgoogleb",
            SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "budi@x.com\nhttps://myaccount.google.com/x")
        )
    }

    @Test
    fun autShortcutLetterIsLowercaseFirstLetterOrDigitOfEmail() {
        assertEquals("totpgoogleb", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "Budi@x.com\ngoogle.com"))
        assertEquals("totpgoogle7", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "7budi@x.com\ngoogle.com"))
    }

    @Test
    fun autAccountsWithSameDomainShareShortcut() {
        val first = SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "budi@x.com\ngoogle.com")
        val second = SettingsRepository.autoShortcut(
            SettingsRepository.FOLDER_A2F,
            "bani@y.com\naccounts.google.com"
        )
        assertEquals(first, second)
        assertEquals("totpgoogleb", second)
        assertNotEquals(first, SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "ani@y.com\ngoogle.com"))
    }

    @Test
    fun autWithoutWebsiteGetsNoShortcut() {
        assertEquals("", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_A2F, "budi@x.com\n"))
    }

    @Test
    fun shortA2fEmailTruncatesWithEllipsis() {
        assertEquals("budi@x.com", SettingsRepository.shortA2fEmail("budi@x.com"))
        val long = SettingsRepository.shortA2fEmail("penggunapanjang2026@gmail.com")
        assertEquals(16, long.length)
        assertTrue(long.endsWith("\u2026"))
    }

    private fun suggest(word: String, vararg entries: PersonalDictionaryEntry) =
        DictionaryEngine.getSuggestions(word, "", entries.toList()).suggestions

    @Test
    fun emailAndWebsiteFromAutAppearAsSuggestionsAfterThreeChars() {
        val totp = PersonalDictionaryEntry(id = "a1", word = "budi@gmail.com\ngoogle.com", shortcut = "totpgoogleb",
            folder = SettingsRepository.FOLDER_A2F, secretCipher = "x")
        assertTrue(suggest("googl", totp).contains("google.com"))
        assertTrue(suggest("budi@", totp).contains("budi@gmail.com"))
        assertTrue(suggest("go", totp).isEmpty())
        assertTrue(suggest("goo", totp).contains("google.com"))
    }

    @Test
    fun websiteFromKredAppearsButPasswordDoesNot() {
        val env = PersonalDictionaryEntry(id = "k1", word = "rahasia123\ngithub.com", shortcut = "envgithub",
            folder = SettingsRepository.FOLDER_KREDENSIAL)
        // Saran mulai dari MIN_PREFIX_SUGGEST_LEN (3) karakter.
        assertTrue(suggest("githu", env).contains("github.com"))
        assertTrue(suggest("rahas", env).isEmpty())
    }

    @Test
    fun pwAndTrashContactsNeverSuggested() {
        val pwd = PersonalDictionaryEntry(id = "p1", word = "Github", shortcut = "pwdg", folder = SettingsRepository.FOLDER_KATA_SANDI)
        val trashedAut = PersonalDictionaryEntry(id = "a2", word = "zed@x.com\nzedsite.com", shortcut = "",
            folder = SettingsRepository.FOLDER_SAMPAH, trashedFrom = SettingsRepository.FOLDER_A2F)
        assertTrue(suggest("git", pwd).isEmpty())
        assertTrue(suggest("zed", trashedAut).isEmpty())
    }

    @Test
    fun pwShortcutShowsAllMatchingInitialsIncludingLegacyNumberedEntries() {
        val entries = (1..7).map { index ->
            e("pwd$index", if (index == 1) "pwdg" else "pwdg$index", SettingsRepository.FOLDER_KATA_SANDI)
                .copy(word = "Gambar $index", updatedAtMillis = index.toLong())
        }
        val excluded = listOf(
            entries.first().copy(id = "deleted", word = "Gugur", deleted = true),
            entries.first().copy(id = "trash", word = "Gugur", folder = SettingsRepository.FOLDER_SAMPAH),
            entries.first().copy(id = "other", word = "Admin", shortcut = "pwda")
        )
        // Tampilan disensor 5 karakter awal lalu "…"; sisipan tetap kata utuh.
        assertEquals(List(7) { "Gamba…" }, DictionaryEngine.findPagedShortcutWords("PWDG", entries + excluded))
        assertEquals((7 downTo 1).map { "Gambar $it" },
            DictionaryEngine.findPagedShortcutChoices("PWDG", entries + excluded).map { it.insertText })
        assertEquals("pwdg", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KATA_SANDI, "Gambar 2"))
        assertTrue(DictionaryEngine.findPagedShortcutWords("pwd", entries).isEmpty())
    }

    @Test
    fun domainShortcutsReturnEveryMatchingKredAndA2fAccount() {
        val env = (1..7).map { index ->
            e("k$index", "envgithub$index", SettingsRepository.FOLDER_KREDENSIAL)
                .copy(word = "akun $index\nlogin.github.com", updatedAtMillis = index.toLong())
        }
        val a2f = (1..7).map { index ->
            e("a$index", "totpgithubu", SettingsRepository.FOLDER_A2F)
                .copy(word = "user$index@example.test\ngithub.com", secretCipher = "synthetic", updatedAtMillis = index.toLong())
        }
        // "akun 7" dst. disensor menjadi "akun …" (5 karakter awal + "…").
        val words = List(7) { "akun …" }
        assertEquals(words, DictionaryEngine.findPagedShortcutWords("envgithub", env + a2f))
        assertEquals(words, DictionaryEngine.findPagedShortcutWords("env", env + a2f))
        assertEquals((7 downTo 1).map { "a$it" }, DictionaryEngine.findA2fEntries("totpgithubu", env + a2f).map { it.id })
        // Totp tanpa huruf email tidak cocok: pintasan totp selalu domain + huruf email pertama.
        assertTrue(DictionaryEngine.findA2fEntries("totpgithub", env + a2f).isEmpty())
        assertTrue(DictionaryEngine.findPagedShortcutWords("envgit", env).isEmpty())
    }

    private fun a2fAccount(id: String, email: String, domain: String, secret: String = "synthetic", deleted: Boolean = false, updated: Long = 0L) =
        PersonalDictionaryEntry(id = id, word = "$email\n$domain", folder = SettingsRepository.FOLDER_A2F,
            secretCipher = secret, deleted = deleted, updatedAtMillis = updated)

    @Test
    fun autNeedsDomainAndEmailLetterAndIgnoresDomainOnly() {
        val a2f = listOf(
            a2fAccount("a1", "anisa@x.com", "github.com", updated = 1L),
            a2fAccount("a2", "budi@x.com", "github.com", updated = 2L),
            a2fAccount("a5", "andi@x.com", "github.com", secret = "", updated = 5L),
            a2fAccount("a6", "axel@x.com", "github.com", deleted = true, updated = 6L),
            a2fAccount("a3", "anto@x.com", "google.com", updated = 3L),
            a2fAccount("a4", "rani@x.com", "googleplay.com", updated = 4L)
        )
        // Domain saja tidak cocok untuk totp; harus ada huruf email pertama.
        assertTrue(DictionaryEngine.findA2fEntries("totpgithub", a2f).isEmpty())
        assertEquals(listOf("a1"), DictionaryEngine.findA2fEntries("totpgithuba", a2f).map { it.id })
        assertEquals(listOf("a2"), DictionaryEngine.findA2fEntries("totpgithubb", a2f).map { it.id })
        assertTrue(DictionaryEngine.findA2fEntries("totpgithubx", a2f).isEmpty())
        assertTrue(DictionaryEngine.findA2fEntries("totpgit", a2f).isEmpty())
        assertTrue(DictionaryEngine.findA2fEntries("totp", a2f).isEmpty())
        // Batas domain utuh: "totpgoogle" (tanpa huruf) tidak cocok; "totpgooglea" cocok google, bukan googleplay.
        assertTrue(DictionaryEngine.findA2fEntries("totpgoogle", a2f).isEmpty())
        assertEquals(listOf("a3"), DictionaryEngine.findA2fEntries("totpgooglea", a2f).map { it.id })
        assertTrue(DictionaryEngine.findA2fEntries("totpgoogleplay", a2f).isEmpty())
        assertEquals(listOf("a4"), DictionaryEngine.findA2fEntries("totpgoogleplayr", a2f).map { it.id })
    }

    @Test
    fun kredShortcutIncludesEmailLetterAndTiersFilter() {
        assertEquals(
            "envgithuba",
            SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KREDENSIAL, "rahasia\ngithub.com\nanisa@x.com")
        )
        assertEquals(
            "envgithub",
            SettingsRepository.autoShortcut(SettingsRepository.FOLDER_KREDENSIAL, "rahasia\ngithub.com")
        )
        val env = listOf(
            PersonalDictionaryEntry(id = "k1", word = "rahasia\ngithub.com\nanisa@x.com",
                folder = SettingsRepository.FOLDER_KREDENSIAL, updatedAtMillis = 1L),
            PersonalDictionaryEntry(id = "k2", word = "sandi\ngithub.com\nbudi@x.com",
                folder = SettingsRepository.FOLDER_KREDENSIAL, updatedAtMillis = 2L),
            PersonalDictionaryEntry(id = "k3", word = "kunci\ngoogle.com\nanto@x.com",
                folder = SettingsRepository.FOLDER_KREDENSIAL, updatedAtMillis = 3L),
            PersonalDictionaryEntry(id = "k4", word = "lama\ngithub.com",
                folder = SettingsRepository.FOLDER_KREDENSIAL, updatedAtMillis = 0L)
        )
        // Kata sandi disensor: 5 karakter awal lalu "…" (sisipan tetap utuh, lihat findPagedShortcutChoices).
        assertEquals(listOf("sandi…", "rahas…", "lama…"), DictionaryEngine.findPagedShortcutWords("envgithub", env))
        assertEquals(listOf("rahas…"), DictionaryEngine.findPagedShortcutWords("envgithuba", env))
        assertEquals(listOf("sandi…"), DictionaryEngine.findPagedShortcutWords("envgithubb", env))
        assertTrue(DictionaryEngine.findPagedShortcutWords("envgithubz", env).isEmpty())
        assertEquals(listOf("kunci…"), DictionaryEngine.findPagedShortcutWords("envgoogle", env))
        assertEquals(listOf("kunci…"), DictionaryEngine.findPagedShortcutWords("envgooglea", env))
        assertTrue(DictionaryEngine.findPagedShortcutWords("envgoogleb", env).isEmpty())
        assertEquals(listOf("kunci…", "sandi…", "rahas…", "lama…"), DictionaryEngine.findPagedShortcutWords("env", env))
        assertEquals(listOf("rahasia"), DictionaryEngine.findPagedShortcutChoices("envgithuba", env).map { it.insertText })
    }

    @Test
    fun foldersWithoutAutoRuleGetNoShortcut() {
        assertEquals("", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_PRIBADI, "Halo"))
        assertEquals("", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_BALASAN_CEPAT, "Halo"))
        assertEquals("", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_SAMPAH, "Halo"))
    }

    private fun site(folder: String, website: String) =
        PersonalDictionaryEntry(id = website, word = "kata\n$website", folder = folder)

    @Test
    fun mainDomainSortKeyUsesLabelWithoutTld() {
        assertEquals("google", SettingsRepository.mainDomainSortKey(site(SettingsRepository.FOLDER_KREDENSIAL, "google.com")))
        assertEquals("google", SettingsRepository.mainDomainSortKey(site(SettingsRepository.FOLDER_A2F, "https://myaccount.google.com/")))
        assertEquals("bbc", SettingsRepository.mainDomainSortKey(site(SettingsRepository.FOLDER_KREDENSIAL, "www.bbc.co.uk/news")))
        assertEquals("", SettingsRepository.mainDomainSortKey(site(SettingsRepository.FOLDER_PRIBADI, "google.com")))
        assertEquals("", SettingsRepository.mainDomainSortKey(site(SettingsRepository.FOLDER_KREDENSIAL, "")))
    }

    @Test
    fun frasaShortcutUsesFirstLetterOfFirstWordAndIgnoresLabel() {
        assertEquals("phrsa", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_FRASA, "abandon"))
        assertEquals("phrsa", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_FRASA, "abandon\ndompet utama"))
        assertEquals("phrsz", SettingsRepository.autoShortcut(SettingsRepository.FOLDER_FRASA, "zoo\nlabel"))
    }

    @Test
    fun frasaIsLockedFolder() {
        assertTrue(SettingsRepository.isShortcutLockedFolder(SettingsRepository.FOLDER_FRASA))
    }
}
