package th.gigabeat.wpscloudbridge

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguageTest {
    @Test fun storedLanguageAndFallback() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.THAI, AppLanguage.fromTag("th"))
        listOf(null, "", "unknown").forEach { assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(it)) }
    }

    @Test fun languageResourcesHaveMatchingKeysAndArguments() {
        fun read(directory: String): Map<String, List<String>> {
            val file = File("src/main/res/$directory/strings.xml")
            val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val strings = xml.getElementsByTagName("string")
            val placeholder = Regex("""%[0-9]+[$][a-z]""")
            return (0 until strings.length).associate { i ->
                val string = strings.item(i)
                val key = string.attributes.getNamedItem("name").nodeValue
                assertTrue(key, string.textContent.isNotBlank())
                key to placeholder.findAll(string.textContent).map { it.value }.sorted().toList()
            }
        }
        assertEquals(read("values"), read("values-th"))
    }
}
