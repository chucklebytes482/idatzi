package runee.`fun`.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regresi: teks Indonesia harus ada di values-id. Dibaca langsung dari file XML
 * karena Robolectric tidak memilih folder values-in (kode bahasa lama untuk id) di setup ini.
 */
class IndonesianResourceTest {
    @Test
    fun indonesianSyncNeverStringIsTranslated() {
        val file = File("src/main/res/values-id/strings.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        var value: String? = null
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node.attributes.getNamedItem("name").nodeValue == "sync_never") {
                value = node.textContent
            }
        }
        assertEquals("Belum pernah disinkronkan", value)
    }
}
