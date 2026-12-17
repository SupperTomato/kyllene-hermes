package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NoticePrivacyTest {
    @Test
    fun codesAndSignInsArePrivate() {
        assertTrue(NoticePrivacy.isPrivate("com.example.sms", "Messages", "Your verification code is 482913"))
        assertTrue(NoticePrivacy.isPrivate("com.example.sms", "Shop", "482913 is your code. Don't share it."))
        assertTrue(NoticePrivacy.isPrivate("com.example.sms", "Login", "Use OTP 1234 to sign in"))
        assertTrue(NoticePrivacy.isPrivate("com.example.sms", "", "【某银行】验证码 556677，5分钟内有效"))
        assertTrue(NoticePrivacy.isPrivate("com.example.mail", "Bestätigungscode", "Ihr Code lautet 123-456"))
    }

    @Test
    fun bankingIsPrivate() {
        assertTrue(NoticePrivacy.isPrivate("com.example.bank", "Card ending 4321", "A payment was made"))
        assertTrue(NoticePrivacy.isPrivate("com.example.pay", "", "Your account balance is low"))
        assertTrue(NoticePrivacy.isPrivate("com.example.pay", "转账提醒", "您收到一笔转账"))
    }

    @Test
    fun authenticatorAppsArePrivateWhateverTheySay() {
        assertTrue(NoticePrivacy.isPrivate("com.google.android.apps.authenticator2", "Hello", "Nothing here"))
    }

    @Test
    fun theUsersOwnAppsAndWordsCount() {
        assertTrue(NoticePrivacy.isPrivate("com.example.chat", "Jane", "Hi", extraApps = listOf("com.example.chat")))
        assertTrue(NoticePrivacy.isPrivate("com.example.chat", "Jane", "Your Salary slip", extraWords = listOf(" salary ")))
        assertFalse(NoticePrivacy.isPrivate("com.example.chat", "Jane", "Hi", extraWords = listOf("  ")))
    }

    @Test
    fun ordinaryMessagesAreRead() {
        assertFalse(NoticePrivacy.isPrivate("com.example.chat", "Jane", "See you at 7:30 tomorrow"))
        assertFalse(NoticePrivacy.isPrivate("com.example.chat", "Build", "Build 2024 finished in 35 s"))
        assertFalse(NoticePrivacy.isPrivate("com.example.chat", "Jane", "The code review is done"))
    }

    @Test
    fun senderOnlySaysWhoItsFrom() {
        assertEquals("Chat. Jane", NoticePrivacy.senderOnly("Chat", "Jane"))
        assertEquals("Chat", NoticePrivacy.senderOnly("Chat", "chat"))
        assertEquals("Jane", NoticePrivacy.senderOnly(" ", "Jane"))
    }
}
