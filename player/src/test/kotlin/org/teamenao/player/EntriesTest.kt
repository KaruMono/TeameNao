package org.teamenao.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EntriesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun entries(expected: String, vararg paths: String): List<Entry> {
        for (name in paths) {
            val file = File(folder.root, name)
            file.parentFile.mkdirs()
            if (!file.exists()) file.writeText("example")
        }
        val result = scan(folder.root, expected, "startup.tjs")
        val after = folder.root.walkTopDown().filter { it.isFile }.map {
            it.relativeTo(folder.root).invariantSeparatorsPath
        }.toSet()
        assertEquals(paths.toSet(), after)
        return result
    }

    @Test fun nestedKirikiriGameWithTyrLabel() {
        val found = entries("TYR", "game/data.xp3", "game/点我.xp3", "game/sound.xp3")
        assertEquals(listOf("game/点我.xp3", "game/data.xp3", "game/sound.xp3"), found.map { it.path })
        assertEquals(setOf("KRKR2"), found.map { it.kind }.toSet())
    }

    @Test fun tyrArchiveTakesPrecedenceOverKirikiriFallback() {
        val found = entries("TYR", "root.pfs", "data.xp3")
        assertEquals(listOf("root.pfs"), found.map { it.path })
    }

    @Test fun onsPrefersCompiledScriptAndIgnoresOtherEngines() {
        val found = entries("ONS", "0.txt", "NSCRIPT.DAT", "root.pfs", "data.xp3")
        assertEquals(listOf("NSCRIPT.DAT", "0.txt"), found.map { it.path })
    }

    @Test fun emptyArchiveAndUnrelatedExecutableAreIgnored() {
        folder.newFile("data.xp3")
        val found = entries("KRKR2", "setup.exe", "startup.tjs", "data.xp3")
        assertEquals(listOf("startup.tjs"), found.map { it.path })
    }
}
