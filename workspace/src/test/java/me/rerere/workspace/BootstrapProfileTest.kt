package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BootstrapProfileTest {
    @Test
    fun scriptBatchesAptAndEmitsSteps() {
        val s = BootstrapProfile.script(BootstrapProfile.entries)
        assertTrue(s.startsWith("#!/bin/sh"))
        // one batched install plus a per-package fallback, not dozens of separate calls
        assertTrue(s.contains("install --no-install-recommends \$TODO"))
        assertTrue(s.contains("## STEP \$1/\$N"))
        assertTrue(s.contains(BootstrapProfile.DONE_MARKER))
        assertTrue(s.contains("tee -a"))
    }

    @Test
    fun parseStepReadsLastMarker() {
        val out = "x\n## STEP 1/4 Updating\nfoo\n## STEP 3/4 Installing Python packages: eyecite\nbar"
        assertEquals(Triple(3, 4, "Installing Python packages: eyecite"), BootstrapProfile.parseStep(out))
        assertNull(BootstrapProfile.parseStep("no markers"))
    }

    @Test
    fun citationToolkitInstallsAndChecksImportsInVenv() {
        val s = BootstrapProfile.script(listOf(BootstrapProfile.CITATIONS))
        assertTrue(s.contains("VENV=/root/.rikkalaw/venv"))
        assertTrue(s.contains("/usr/bin/python3 -I -m venv \"\$VENV\""))
        assertTrue(s.contains("py3-virtualenv"))
        assertTrue(s.contains("/usr/bin/python3 -I -m virtualenv --no-download \"\$VENV\""))
        assertTrue(s.contains("""run "${'$'}PY" -I -m pip --isolated install --no-cache-dir ${'$'}PIPS"""))
        assertTrue(s.contains("""run "${'$'}PY" -I -m pip --isolated install --no-cache-dir "${'$'}p""""))
        assertTrue(s.contains("""IMPORTS="eyecite reporters_db courts_db""""))
        assertTrue(s.contains("sys.exit(int(failed))"))
        assertFalse(s.contains("--break-system-packages"))
        assertFalse(s.contains("--system-site-packages"))
        assertFalse(s.contains("python3 -m pip install"))
    }

    @Test
    fun aptUsesDistroOcrWhileAlpineInstallsOcrInVenv() {
        val s = BootstrapProfile.script(listOf(BootstrapProfile.OCR))
        assertTrue(s.contains("PIPS=\"\""))
        assertTrue(s.contains("PIPS=\"ocrmypdf\""))
        assertTrue(s.contains("IMPORTS=\"ocrmypdf\""))
        assertTrue(s.contains("command -v ocrmypdf"))
        assertFalse(BootstrapProfile.script(emptyList()).contains("py3-virtualenv"))
    }
}
