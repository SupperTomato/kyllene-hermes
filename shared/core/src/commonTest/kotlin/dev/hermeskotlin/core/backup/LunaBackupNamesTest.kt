package dev.hermeskotlin.core.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Luna saves backups as `luna-backup-…` and still restores the ones made before it, under the old app name. */
class LunaBackupNamesTest {
    private val old = "kyllene"

    @Test
    fun newBackupsAreLunas() {
        assertEquals("luna-backup-pixel-8-2026-12-04-1015.json", backupFileName("pixel-8", "2026-12-04-1015"))
    }

    @Test
    fun backupsFromBeforeLunaStillCount() {
        val name = "$old-backup-pixel-8-2026-12-04-1015.json"
        assertTrue(isBackupFileName(name))
        assertEquals("pixel-8", backupFileDevice(name))
        assertTrue(isBackupFileName("$old-backup-pixel-8-2026-12-04-1015-2.json"))
        assertFalse(isBackupFileName("other-backup-pixel-8-2026-12-04-1015.json"))
    }
}
