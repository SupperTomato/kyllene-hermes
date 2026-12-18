package dev.hermeskotlin.ui.transport

import kotlin.test.Test
import kotlin.test.assertEquals

/** Fingerprints are shown in groups of four so they're compared by eye, and the last check reads them right. */
class Transports4FingerprintTest {

    @Test
    fun groupsOpenSshFingerprints() {
        assertEquals("SHA256:\nq5b0 Hc7Y v3tJ x8m2\nkZ", t4GroupFingerprint("SHA256:q5b0Hc7Yv3tJx8m2kZ"))
        // Already grouped (the relay's hex) stays as it is.
        assertEquals("1a2b 3c4d 5e6f 7a8b", t4GroupFingerprint("1a2b 3c4d 5e6f 7a8b"))
        // A real one (43 characters): three short rows of whole groups, so nothing wraps or splits.
        val rows = t4GroupFingerprint("SHA256:" + "A".repeat(43)).split('\n')
        assertEquals("SHA256:", rows.first())
        assertEquals(listOf(19, 19, 13), rows.drop(1).map { it.length })
    }

    @Test
    fun theLastCheckSaysWhatTheHostShowed() {
        val trusted = "ssh-ed25519 AAAA1 old"
        assertEquals(T4HostOutcome.Trusted, t4HostOutcome(trusted, "ssh-ed25519 AAAA1"))
        assertEquals(T4HostOutcome.Changed, t4HostOutcome(trusted, "ssh-ed25519 AAAA2"))
        assertEquals(T4HostOutcome.NotTrusted, t4HostOutcome(null, "ssh-ed25519 AAAA2"))
        assertEquals(T4HostOutcome.Unreachable, t4HostOutcome(trusted, null))
    }
}
