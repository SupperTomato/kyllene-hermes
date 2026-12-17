package dev.hermeskotlin.wearlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpokenLanguagesTest {
    @Test
    fun scriptsSettleTheirLanguage() {
        assertEquals("zh", SpokenLanguageGuess.guess("今天天气很好，我们去公园吧。"))
        assertEquals("ja", SpokenLanguageGuess.guess("今日はいい天気ですね。"))
        assertEquals("ko", SpokenLanguageGuess.guess("오늘 날씨가 좋네요."))
        assertEquals("ru", SpokenLanguageGuess.guess("Привет, как дела?"))
        assertEquals("uk", SpokenLanguageGuess.guess("Привіт, як справи? Це її книга."))
        assertEquals("bn", SpokenLanguageGuess.guess("আমি ভালো আছি"))
        assertEquals("el", SpokenLanguageGuess.guess("Καλημέρα σας"))
    }

    @Test
    fun chineseWithAnEnglishTermStaysChinese() {
        assertEquals("zh", SpokenLanguageGuess.guess("我喜欢用 Kotlin 写程序"))
    }

    @Test
    fun englishWithAChineseWordStaysEnglish() {
        assertEquals("en", SpokenLanguageGuess.guess("The word for thanks is 谢谢, and you say it often.", listOf("zh")))
    }

    @Test
    fun latinTextUnderAChinesePreferenceIsEnglish() {
        // The phone is set to Chinese; an English reply must go to an English voice, not the Chinese one.
        assertEquals("en", SpokenLanguageGuess.guess("Sure, the build finished and the tests are green.", listOf("zh", "en")))
        // Even a reply with none of the listed words.
        assertEquals("en", SpokenLanguageGuess.guess("Kubernetes deployment rollout complete", listOf("zh")))
    }

    @Test
    fun latinLanguagesAreToldApart() {
        assertEquals("de", SpokenLanguageGuess.guess("Ich habe das heute nicht gemacht, aber morgen ist es fertig."))
        assertEquals("fr", SpokenLanguageGuess.guess("Je ne sais pas, mais c’est très bien pour nous."))
        assertEquals("es", SpokenLanguageGuess.guess("Hola, ¿cómo estás? Hoy hace muy buen tiempo."))
        assertEquals("hu", SpokenLanguageGuess.guess("Köszönöm, ma nagyon jó volt, holnap is jövök."))
    }

    @Test
    fun aTieGoesToThePreferredLanguage() {
        // "de" is a word in Dutch, French and Spanish alike.
        assertEquals("es", SpokenLanguageGuess.guess("de", listOf("es-ES")))
        assertEquals("fr", SpokenLanguageGuess.guess("de", listOf("fr")))
    }

    @Test
    fun nothingToGoOnIsNoGuess() {
        assertNull(SpokenLanguageGuess.guess("42"))
        assertNull(SpokenLanguageGuess.guess("…!"))
    }

    @Test
    fun languageCodesComeFromTags() {
        assertEquals("zh", spokenLanguageCode("zh-Hans-CN"))
        assertEquals("en", spokenLanguageCode("en_US"))
        assertEquals("id", spokenLanguageCode("in-ID"))
        assertEquals("he", spokenLanguageCode("iw"))
    }

    @Test
    fun sentencesAreCutAtStopsNotInsideNumbers() {
        assertEquals(listOf("Version 2.0.1 is out.", "It took 4.6 seconds!", "Done"), spokenSentences("Version 2.0.1 is out. It took 4.6 seconds! Done"))
        assertEquals(listOf("你好。", "今天好吗？", "OK"), spokenSentences("你好。今天好吗？OK"))
        assertEquals(listOf("One", "Two."), spokenSentences("One\nTwo."))
    }

    @Test
    fun aMixedReplyIsReadSentenceBySentenceInEachLanguage() {
        val phrases = planSpokenPhrases("这是结果。The build passed. Tests are green. 还有问题吗？", listOf("zh"), SpokenLanguageMode.Sentence)
        assertEquals(
            listOf(
                SpokenPhrase("这是结果。", "zh"),
                SpokenPhrase("The build passed. Tests are green.", "en"),
                SpokenPhrase("还有问题吗？", "zh"),
            ),
            phrases,
        )
    }

    @Test
    fun aSentenceWithNothingToGoOnFollowsTheOneBefore() {
        val phrases = planSpokenPhrases("Das ist erledigt. 42. Danke!", listOf("en"), SpokenLanguageMode.Sentence)
        assertEquals(listOf(SpokenPhrase("Das ist erledigt. 42. Danke!", "de")), phrases)
    }

    @Test
    fun perReplyIsOnePhraseAndOffKeepsTheVoicesOwnLanguage() {
        val mostlyChinese = "这是今天的结果，一切都很好。The build passed."
        assertEquals(listOf(SpokenPhrase(mostlyChinese, "zh")), planSpokenPhrases(mostlyChinese, listOf("zh"), SpokenLanguageMode.Reply))
        assertEquals(listOf(SpokenPhrase("Hello there.", null)), planSpokenPhrases("Hello there.", listOf("zh"), SpokenLanguageMode.Off))
        assertEquals(emptyList(), planSpokenPhrases("   ", listOf("zh"), SpokenLanguageMode.Sentence))
    }

    @Test
    fun theDevicesDetectorDecidesLatinTextButNotScripts() {
        val detector: (String) -> String? = { if (it.startsWith("Het")) "nl-NL" else "fr" }
        val phrases = planSpokenPhrases("Het is klaar. 你好。", listOf("en"), SpokenLanguageMode.Sentence, detector)
        assertEquals(listOf(SpokenPhrase("Het is klaar.", "nl"), SpokenPhrase("你好。", "zh")), phrases)
    }
}
