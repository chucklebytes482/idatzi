package runee.`fun`.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bahasa mengikuti perangkat: kode `id` memakai values-id, selain itu values (English).
 * Tes ini membaca XML langsung agar tidak bergantung pada qualifier Robolectric.
 *
 * Aturan:
 * - values-in ada dan identik dengan values-id. Perangkat Indonesia bisa melaporkan kode lama `in`.
 * - Setiap string translatable di values harus ada di values-id.
 * - Placeholder format (%s, %d, %1$s, dst.) di kedua bahasa harus sama.
 */
class LanguageResourceTest {

    private fun stringsOf(dir: String): Map<String, String> {
        val file = File("src/main/res/$dir/strings.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val result = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val translatable = node.attributes.getNamedItem("translatable")?.nodeValue != "false"
            if (translatable) {
                result[node.attributes.getNamedItem("name").nodeValue] = node.textContent
            }
        }
        return result
    }

    private fun placeholders(text: String): List<String> =
        Regex("%(\\d+\\$)?[sdfx]").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun legacyIndonesianFolderMatchesValuesId() {
        assertTrue("values-in belum ada", File("src/main/res/values-in/strings.xml").exists())
        assertEquals(stringsOf("values-id"), stringsOf("values-in"))
    }

    @Test
    fun everyEnglishStringHasIndonesianTranslation() {
        val en = stringsOf("values")
        val id = stringsOf("values-id")
        val missing = en.keys.filter { it !in id }
        assertTrue("Belum diterjemahkan ke values-id: $missing", missing.isEmpty())
    }

    @Test
    fun placeholdersMatchAcrossLanguages() {
        val en = stringsOf("values")
        val id = stringsOf("values-id")
        val mismatch = en.keys.filter { key ->
            id[key]?.let { placeholders(it) != placeholders(en.getValue(key)) } ?: false
        }
        assertEquals("Placeholder berbeda: $mismatch", emptyList<String>(), mismatch)
    }
}
