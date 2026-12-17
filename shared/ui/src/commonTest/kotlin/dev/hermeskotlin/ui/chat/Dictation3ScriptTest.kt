package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.voice.ChineseScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class Dictation3ScriptTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val chat = Dictation3TestChat(dispatcher)
    private val first = ChatTarget(chat.gateway, "s1", "First")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() {
        chat.close()
        Dispatchers.resetMain()
    }

    @Test
    fun thePhonesRecognizerIsAskedForTheScriptWanted() = runTest(dispatcher) {
        val vm = chat.viewModel { it.copy(dictationLanguage = "zh-CN", dictation3 = it.dictation3.copy(chineseScript = ChineseScript.Traditional)) }
        vm.open(first)
        runCurrent()
        vm.toggleDictation()
        runCurrent()
        assertEquals("zh-TW", chat.recognizer.language)
        chat.recognizer.done("")
    }

    @Test
    fun asSpokenTheLanguagePickedIsKept() = runTest(dispatcher) {
        val vm = chat.viewModel { it.copy(dictationLanguage = "zh-CN") }
        vm.open(first)
        runCurrent()
        vm.toggleDictation()
        runCurrent()
        assertEquals("zh-CN", chat.recognizer.language)
        chat.recognizer.done("")
    }
}
