package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun normalizeStripsLeadingVAndWhitespace() {
        assertEquals("1.2.0", UpdateChecker.normalize(" v1.2.0 "))
        assertEquals("2.0.1", UpdateChecker.normalize("V2.0.1"))
        assertEquals("1.1.0", UpdateChecker.normalize("1.1.0"))
        assertEquals("", UpdateChecker.normalize(null))
    }

    @Test
    fun isNewerComparesSemanticVersions() {
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.1.0"))
        assertTrue(UpdateChecker.isNewer("v1.1.1", "1.1.0"))
        assertTrue(UpdateChecker.isNewer("2.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("1.1.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("1.0.9", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("v1.1.0-rc1", "1.1.0"))
    }

    @Test
    fun parseReleaseAcceptsAllowedGithubApkAndRejectsExternalUrls() {
        val validJson = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/gigabeat89/wps-cloud-bridge/releases/tag/v1.2.0",
              "body": "Release notes here",
              "assets": [
                {
                  "name": "wps-cloud-bridge-v1.2.0.apk",
                  "browser_download_url": "https://github.com/gigabeat89/wps-cloud-bridge/releases/download/v1.2.0/wps-cloud-bridge-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()
        val release = UpdateChecker.parseRelease(validJson)
        assertEquals("1.2.0", release.version)
        assertEquals("https://github.com/gigabeat89/wps-cloud-bridge/releases/tag/v1.2.0", release.pageUrl)
        assertEquals(
            "https://github.com/gigabeat89/wps-cloud-bridge/releases/download/v1.2.0/wps-cloud-bridge-v1.2.0.apk",
            release.apkUrl
        )
        assertEquals("Release notes here", release.notes)

        val untrustedJson = """
            {
              "tag_name": "v1.2.1",
              "html_url": "https://evil.example.com/release",
              "body": "",
              "assets": [
                {
                  "name": "bad.apk",
                  "browser_download_url": "https://evil.example.com/bad.apk"
                }
              ]
            }
        """.trimIndent()
        val untrusted = UpdateChecker.parseRelease(untrustedJson)
        assertEquals(UpdateChecker.RELEASES_URL, untrusted.pageUrl)
        assertNull(untrusted.apkUrl)
    }
}
