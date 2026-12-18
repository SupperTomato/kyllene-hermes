package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.CatalogueExtraReply
import dev.hermeskotlin.core.magpie.CatalogueKindId
import dev.hermeskotlin.core.magpie.CatalogueMetaReply
import dev.hermeskotlin.core.magpie.CatalogueReply
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.decodeMagpie
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Catalogue drawn from synthetic replies, phone light and dark, a desktop window and the list layout. */
class MagpieCatalogueSnapshotTest {

    private val data = MagpieApi.parseReply(
        """
        {"total":8,"hermes_model":"acme/model-b",
         "cols":["id","name","owner","ctx","out","in","reasoning","levels","tools","voice","price"],
         "lists":[["text","image"],["low","medium","high","max"],["text"],[],["text","image","pdf","audio"],["text","image","video"]],
         "rows":[
           ["acme/model-b","Model B Large",null,200000,64000,0,1,1,1,null,[3.0,15.0,0.3,3.75]],
           ["acme/model-a","Model A",null,128000,16000,2,0,3,1,null,[0.15,0.6,0.075,null]],
           ["beta/model-c",null,"Beta Labs",1048576,65536,4,1,3,1,null,[0,0,0,0]],
           ["gamma/model-d","Model D Mini",null,32000,4096,2,0,3,0,null,null],
           ["gamma/model-e","Model E Vision",null,256000,32000,5,1,1,1,null,[1.25,10.0,0.125,null]],
           ["delta/model-f","Model F",null,64000,8192,2,0,3,1,null,[0.05,0.2,null,null]],
           ["delta/model-g","Model G Reasoner",null,128000,32000,0,1,1,1,null,[15.0,60.0,1.5,null]],
           ["acme-tts/voice-h","Voice H",null,null,null,2,0,3,0,"speech",[1.0,0,null,null]]]}
        """.trimIndent(),
    ).decodeMagpie<CatalogueReply>().let { MagpieCatalogueData(it.hermesModel, it.models()) }

    private val meta = MagpieApi.parseReply(
        """
        {"models":{"acme/model-a":{"calls":19400,"across":true,"hermes":87,"tps":81.2,"ttft_ms":420,"n":300},
                   "acme/model-b":{"calls":18300,"across":true,"hermes":274,"tps":42.0,"ttft_ms":1300,"n":120},
                   "beta/model-c":{"calls":1200,"tps":120.5,"ttft_ms":380,"n":40},
                   "delta/model-g":{"calls":40}}}
        """.trimIndent(),
    ).decodeMagpie<CatalogueMetaReply>()

    private val extra = MagpieLoad(
        MagpieApi.parseReply(
            """
            {"kinds":{"image":{"models":[{"id":"acme/draw-1","name":"Draw 1","provider_name":"Acme"},{"id":"beta/draw-1","name":"Draw 1","provider_name":"Beta","off":true},
                                          {"id":"gamma/paint-xl","name":"Paint XL","provider_name":"Gamma"}],"providers":3,"count":3,"distinct":2},
                      "video":{"models":[],"providers":0,"count":0,"distinct":0},
                      "embedding":{"models":[{"id":"acme/embed-3","name":"Embed 3","provider_name":"Acme"}],"providers":1,"count":1,"distinct":1},
                      "speech":{"models":[{"id":"acme-tts/voice-h","name":"Voice H","provider_name":"Acme TTS"}],"providers":1,"count":1,"distinct":1},
                      "transcription":{"models":[{"id":"echo-stt/listen-1","name":"Listen 1","provider_name":"Echo"}],"providers":1,"count":1,"distinct":1}}}
            """.trimIndent(),
        ).decodeMagpie<CatalogueExtraReply>(),
    )

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("catalogue-phone-light", heightDp = 3400, page = MagpieTab.Catalogue) {
            MagpieCatalogueView(data, meta, extra, initialCompare = listOf("acme/model-a", "beta/model-c"), initialKind = CatalogueKindId.Image)
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("catalogue-phone-dark", heightDp = 2400, dark = true, page = MagpieTab.Catalogue) { MagpieCatalogueView(data, meta, extra) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("catalogue-desktop", widthDp = 1100, heightDp = 2000) {
            MagpieCatalogueView(data, meta, extra, initialCompare = listOf("acme/model-a", "acme/model-b", "beta/model-c"))
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun listLayoutWhileExtrasLoad() {
        val file = magpieLunaSnapshot("catalogue-list", heightDp = 1800) {
            MagpieCatalogueView(data, meta, MagpieLoad(loading = true), initialLayout = MagpieCatalogueLayout.List)
        }
        assertTrue(file.length() > 1000)
    }
}
