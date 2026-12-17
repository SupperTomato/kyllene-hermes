package dev.hermeskotlin.core.models

import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.param
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Local and custom endpoints stay pickable; `explicit_only` marks the providers you set up. */
class ModelPickerLocalTest {

    private fun parse(json: String) = ModelCatalog.parse(Json.parseToJsonElement(json) as JsonObject)

    @Test
    fun aLocalOrCustomProviderWithModelsAndNoPriceStaysSelectable() {
        val catalog = parse(
            """{"providers":[
              {"slug":"llamacpp","name":"Local","models":["qwen"],"authenticated":false,"auth_type":"local"},
              {"slug":"ollama","name":"Ollama","models":["llama3"],"authenticated":false},
              {"slug":"lmstudio","name":"LM Studio","models":["qwen-local"],"authenticated":false,"auth_type":"api_key","key_env":"LM_API_KEY"},
              {"slug":"custom:box","name":"My GPU","models":["box-model"],"authenticated":false,"is_user_defined":true},
              {"slug":"my-gpu","name":"Bench","models":["bench"],"authenticated":false,"is_user_defined":true},
              {"slug":"runtime","name":"Local","models":["gguf"],"authenticated":true},
              {"slug":"anthropic","name":"Anthropic","models":["claude"],"authenticated":false},
              {"slug":"ollama-cloud","name":"Ollama Cloud","models":["cloud"],"authenticated":false,"auth_type":"api_key","key_env":"OLLAMA_API_KEY"},
              {"slug":"proxy","name":"Proxy","models":["paid"],"authenticated":false,"auth_type":"api_key","key_env":"PROXY_KEY","is_user_defined":true},
              {"slug":"empty-local","name":"Local","models":[],"authenticated":false,"auth_type":"local"}
            ]}""",
        ).withChosen(emptySet())
        val usable = catalog.usable()
        assertEquals(listOf("llamacpp", "ollama", "lmstudio", "custom:box", "my-gpu", "runtime"), usable.providers.map { it.slug })
        assertTrue(usable.providers.all { it.chosen && it.keyless && it.models.single().price == null })
        val sections = usable.pickerSections("", PickerScope.All)
        // Every keyless provider shares the one Local section, each row tagged with its provider.
        assertEquals(listOf(LOCAL_SECTION), sections.map { it.title })
        assertEquals(listOf("qwen", "llama3", "qwen-local", "box-model", "bench", "gguf"), sections.single().models.map { it.variants.single().id })
        assertEquals(listOf("llamacpp", "ollama", "lmstudio", "custom:box", "my-gpu", "runtime"), sections.single().models.map { it.provider })
        // A search inside the Local scope stays among the local models.
        assertEquals(listOf("qwen", "qwen-local"), usable.pickerSections("qwen", PickerScope.Local).single().models.map { it.variants.single().id })
        assertNull(catalog.find("anthropic", "claude"))
        assertNull(catalog.find("ollama-cloud", "cloud"))
        assertNull(catalog.find("proxy", "paid"))
    }

    @Test
    fun aLanCustomEndpointIsKeptAndChosenEvenOutsideExplicitOnly() {
        val catalog = parse(
            """{"providers":[
              {"slug":"custom:lan","name":"LAN gateway","models":["model-a","model-b"],"authenticated":false,"is_user_defined":true,"auth_type":"api_key","key_env":""},
              {"slug":"openrouter","name":"OpenRouter","models":["x/paid","x/free:free"],"pricing":{"x/paid":{"input":"$1","output":"$2"}}}
            ]}""",
        ).withChosen(setOf("openrouter"))
        val usable = catalog.usable()
        val lan = usable.providers.first { it.slug == "custom:lan" }
        assertTrue(lan.keyless && lan.chosen)
        assertEquals(listOf("model-a", "model-b"), lan.models.map { it.id })
        assertEquals(listOf("OpenRouter", LOCAL_SECTION, FREE_SECTION), usable.pickerSections("", PickerScope.All).map { it.title })
    }

    private val mixed = ModelCatalog(
        providers = listOf(
            ModelProvider("openai-codex", "OpenAI Codex", listOf(ModelOption("gpt-6-sol", "openai-codex"), ModelOption("gpt-6-mini", "openai-codex"))),
            ModelProvider("alibaba", "Qwen Cloud", listOf(ModelOption("qwen3.6-plus", "alibaba"), ModelOption("qwen3-coder-free", "alibaba", price = "Free"))),
            // Found by the gateway, not set up: only its free models are offered.
            ModelProvider(
                "openrouter", "OpenRouter",
                listOf(ModelOption("z-ai/glm-5.2", "openrouter", price = "$1 / $2"), ModelOption("deepseek/deepseek-v4:free", "openrouter")),
                chosen = false,
            ),
            ModelProvider("nous", "Nous Portal", listOf(ModelOption("anthropic/claude-opus-5.5", "nous")), chosen = false),
        ),
    ).usable()

    @Test
    fun onlyTheFreeModelsOfProvidersYouDidntSetUpAreOffered() {
        assertEquals(listOf("openai-codex", "alibaba", "openrouter"), mixed.providers.map { it.slug })
        assertEquals(listOf("deepseek/deepseek-v4:free"), mixed.providers.last().models.map { it.id })
    }

    @Test
    fun allListsEachProviderYouSetUpThenTheFreeOnes() {
        val sections = mixed.pickerSections("", PickerScope.All)
        assertEquals(listOf("alibaba", null), sections.drop(1).map { it.provider })
        assertEquals("openai-codex", sections[0].provider)
        assertEquals(FREE_SECTION, sections.last().title)
        assertEquals(listOf("qwen3.6-plus"), sections[1].models.flatMap { r -> r.variants.map { it.id } })
        assertEquals(listOf("qwen3-coder-free", "deepseek/deepseek-v4:free"), sections[2].models.flatMap { r -> r.variants.map { it.id } })
        assertEquals(sections[2].models, mixed.pickerSections("", PickerScope.Free).single().models)
        assertTrue(mixed.pickerSections("glm", PickerScope.All).isEmpty())
    }

    @Test
    fun aCatalogThatTellsNothingApartStaysOneList() {
        val plain = ModelCatalog(
            listOf(
                ModelProvider("a", "A", listOf(ModelOption("m1", "a"))),
                ModelProvider("b", "B", listOf(ModelOption("m2", "b"))),
            ),
        ).usable()
        assertEquals(listOf<String?>(null), plain.pickerSections("", PickerScope.All).map { it.title })
    }

    private val withLocal = ModelCatalog(
        providers = listOf(
            ModelProvider("nous", "Nous Portal", listOf(ModelOption("anthropic/claude-opus-5.5", "nous"))),
            ModelProvider("ollama", "Ollama", listOf(ModelOption("llama3", "ollama")), keyless = true),
            ModelProvider("custom", "Custom", listOf(ModelOption("qwen-local", "custom", price = "Free")), keyless = true),
        ),
    ).usable()

    @Test
    fun aFreePricedLocalModelStaysLocal() {
        val sections = withLocal.pickerSections("", PickerScope.All)
        assertEquals(listOf("Nous Portal", LOCAL_SECTION), sections.map { it.title })
        assertEquals(listOf("ollama", "custom"), sections[1].models.map { it.provider })
        assertTrue(withLocal.pickerSections("", PickerScope.Free).isEmpty())
        assertEquals(listOf("Llama3"), withLocal.pickerSections("llama", PickerScope.All).single().models.map { it.name })
    }

    @Test
    fun keylessDetection() {
        assertTrue(isKeylessProvider("custom:lan", "LAN", "api_key", null, userDefined = true))
        assertTrue(isKeylessProvider("x", "y", "local", null, userDefined = false))
        assertTrue(isKeylessProvider("box", "Box", null, null, userDefined = true))
        assertFalse(isKeylessProvider("proxy", "Proxy", "api_key", "PROXY_KEY", userDefined = true))
        assertFalse(isKeylessProvider("ollama-cloud", "Ollama Cloud", "api_key", "OLLAMA_API_KEY", userDefined = false))
    }

    @Test
    fun theProvidersYouSetUpAreMarkedChosen() = runTest {
        val gateway = FakeGateway(backgroundScope)
        val all = """{"providers":[{"slug":"openai-codex","name":"OpenAI Codex","models":["gpt-6"]},
            {"slug":"openrouter","name":"OpenRouter","models":["a/m1"]}]}"""
        gateway.answer = { call ->
            if (call.param("explicit_only") == "true") """{"providers":[{"slug":"openai-codex","models":["gpt-6"]}]}""" else all
        }
        val catalog = ModelsApi(gateway.start()).options(profile = "work")
        assertEquals(listOf(true, false), catalog.providers.map { it.chosen })
        assertEquals(listOf("work", "work"), gateway.sent("model.options").map { it.param("profile") })
    }

    @Test
    fun aGatewayWithoutExplicitOnlyMarksEveryProviderChosen() = runTest {
        val gateway = FakeGateway(backgroundScope)
        val bare = """{"providers":[{"slug":"openrouter","name":"OpenRouter","models":["a/m1"]}]}"""
        gateway.answer = { call -> if (call.param("explicit_only") == "true") "error:4002" else bare }
        val catalog = ModelsApi(gateway.start()).options()
        assertEquals(listOf(true), catalog.providers.map { it.chosen })
    }
}
