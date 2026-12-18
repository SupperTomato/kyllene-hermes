package dev.hermeskotlin.core.update

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/** Luna's releases name their files `luna-…`; releases from before Luna (UpdateCheckerTest) still parse. */
class LunaReleaseNamesTest {
    private fun release(vararg names: String) = HermesJson.parseToJsonElement(
        """{"tag_name":"v1.3.0","html_url":"https://github.com/o/r/releases/tag/v1.3.0","assets":[""" +
            names.joinToString(",") { """{"name":"$it","browser_download_url":"https://x/$it"}""" } + "]}",
    ) as JsonObject

    @Test
    fun aDesktopFindsLunasInstaller() {
        val r = release("luna-1.3.0.apk", "luna-desktop-1.3.0.msi", "luna-desktop-1.3.0_amd64.deb", "luna-desktop-1.3.0.dmg")
        assertEquals("https://x/luna-desktop-1.3.0.msi", parseRelease(r, emptyList(), installer = ".msi")?.downloadUrl)
        assertEquals("https://x/luna-desktop-1.3.0_amd64.deb", parseRelease(r, emptyList(), installer = ".deb")?.downloadUrl)
    }

    @Test
    fun aPhoneTakesLunasApkAndNeverTheWatchOne() {
        val r = release("luna-wear-1.3.0.apk", "luna-1.3.0.apk", "luna-1.3.0_arm64-v8a.apk")
        assertEquals("https://x/luna-1.3.0_arm64-v8a.apk", parseRelease(r, listOf("arm64-v8a"))?.downloadUrl)
        assertEquals(null, parseRelease(release("luna-wear-1.3.0.apk"), listOf("arm64-v8a"))?.downloadUrl)
    }
}
