package com.bellatrixos.linux

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConfigMigrationTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun oldPathKeepsWorkingAfterTheMove() {
        val home = tmp.root
        File(home, ".config/bellatrix").mkdirs()
        File(home, ".config/bellatrix/agent").writeText("claude")

        migrateLauncherConfig(home)
        migrateLauncherConfig(home)

        assertEquals("claude", File(home, ".config/runaforma/agent").readText())
        assertEquals("claude", File(home, ".config/bellatrix/agent").readText())
    }
}
