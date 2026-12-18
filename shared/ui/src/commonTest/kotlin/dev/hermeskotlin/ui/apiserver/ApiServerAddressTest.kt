package dev.hermeskotlin.ui.apiserver

import kotlin.test.Test
import kotlin.test.assertEquals

class ApiServerAddressTest {

    @Test
    fun aBareAddressGetsTheApiServersOwnPort() {
        assertEquals("http://100.64.0.1:8642", apiServerAddress("100.64.0.1"))
        assertEquals("http://api.fixture.example:8642", apiServerAddress("api.fixture.example/"))
        assertEquals("http://api.fixture.example:8642/p/work", apiServerAddress("api.fixture.example/p/work"))
        assertEquals("http://[fd00::1]:8642", apiServerAddress("[fd00::1]"))
    }

    @Test
    fun aPortOrHttpsIsKeptAsTyped() {
        assertEquals("http://100.64.0.1:9000", apiServerAddress("100.64.0.1:9000"))
        assertEquals("https://api.fixture.example", apiServerAddress("https://api.fixture.example"))
        assertEquals("http://[fd00::1]:9000", apiServerAddress("[fd00::1]:9000"))
        assertEquals("", apiServerAddress("  "))
    }

    @Test
    fun jobTimesAreShortened() {
        assertEquals("2026-12-19 08:00", apiServerTime("2026-12-19T08:00:00+00:00"))
        assertEquals("soon", apiServerTime("soon"))
    }
}
