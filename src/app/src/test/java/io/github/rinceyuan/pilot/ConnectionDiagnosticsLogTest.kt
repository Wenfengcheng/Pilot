package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.ConnectionDiagnosticsLog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class ConnectionDiagnosticsLogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun redactSensitive_stripsAllTokenPatterns() {
        val raw = "auth=Bearer eyJhbGciOiJIUzI1NiJ9.abc " +
            "gh=gho_1234567890abcdef pat=github_pat_abcdef123456 " +
            "sealed=copilot-sealed.v1.key1.ABCDEF12345 " +
            "url=wss://host?access_token=secret123&reconnectionToken=rec456"
        val redacted = ConnectionDiagnosticsLog.redactSensitive(raw)

        assertFalse(redacted.contains("eyJhbGci"))
        assertFalse(redacted.contains("gho_1234"))
        assertFalse(redacted.contains("github_pat_"))
        assertFalse(redacted.contains("ABCDEF12345"))
        assertFalse(redacted.contains("secret123"))
        assertFalse(redacted.contains("rec456"))
        assertTrue(redacted.contains("[REDACTED_TOKEN]"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
        assertTrue(redacted.contains("copilot-sealed.v1.[REDACTED]"))
        assertTrue(redacted.contains("access_token=[REDACTED]"))
        assertTrue(redacted.contains("reconnectionToken=[REDACTED]"))
    }

    @Test
    fun recordRotateExportAndClear_enforcesBoundedSizeAndPreservesOrder() {
        val dir = tempFolder.newFolder("diag")
        var step = 0L
        val log = ConnectionDiagnosticsLog(
            logDir = dir,
            maxFileBytes = 200L,
            clock = { Instant.ofEpochSecond(1_700_000_000L + step++) }
        )

        repeat(15) { i ->
            log.record("PilotConn", "event-$i detail=Unable to resolve host api.github.com token=gho_secret1234567890")
        }

        val totalSize = dir.listFiles().orEmpty().sumOf { it.length() }
        assertTrue("Expected bounded rolling log <= 512 bytes, got $totalSize", totalSize <= 512L)

        val exported = log.exportText(versionName = "1.0.1", sdkInt = 35, deviceModel = "TestDevice")
        assertTrue(exported.contains("app_version: 1.0.1"))
        assertTrue(exported.contains("event-14"))
        assertFalse(exported.contains("gho_secret"))

        log.clear()
        val afterClear = log.exportText(versionName = "1.0.1", sdkInt = 35, deviceModel = "TestDevice")
        assertTrue(afterClear.contains("no diagnostic events recorded yet"))
    }
}
