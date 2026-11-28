package com.sleepanalysis.domain.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Garmin window edges ([ReportAssembler.garminTailMs] / [ReportAssembler.garminHeadMs] — the
 * same clamp-at-0 anchors as [ReportAssembler.garminOverlapMs]) and the spectral
 * gate-rejection share ([ReportAssembler.gateRejectionPercent]).
 */
class GarminTailHeadGateTest {

    private val t0 = 1_730_000_000_000L

    // ---- Garmin tail: sleep continues past capture end ----

    @Test
    fun `tail is zero when the capture ends last or exactly together`() {
        assertEquals(
            0L,
            ReportAssembler.garminTailMs(captureEndMs = t0 + 8 * 3_600_000, sleepEndMs = t0 + 8 * 3_600_000),
        )
        assertEquals(
            0L,
            ReportAssembler.garminTailMs(captureEndMs = t0 + 8 * 3_600_000, sleepEndMs = t0 + 6 * 3_600_000),
        )
    }

    @Test
    fun `tail is positive when the watch's sleep continues past capture end`() {
        assertEquals(
            3_600_000L,
            ReportAssembler.garminTailMs(captureEndMs = t0 + 8 * 3_600_000, sleepEndMs = t0 + 9 * 3_600_000),
        )
    }

    // ---- Garmin head: sleep began before capture started ----

    @Test
    fun `head is zero when capture starts first or exactly together`() {
        assertEquals(0L, ReportAssembler.garminHeadMs(captureStartMs = t0, sleepStartMs = t0))
        assertEquals(0L, ReportAssembler.garminHeadMs(captureStartMs = t0, sleepStartMs = t0 + 3_600_000))
    }

    @Test
    fun `head is positive when sleep began before capture (start delay case)`() {
        assertEquals(
            2 * 3_600_000L,
            ReportAssembler.garminHeadMs(captureStartMs = t0 + 2 * 3_600_000, sleepStartMs = t0),
        )
    }

    @Test
    fun `a capture window strictly inside the sleep window has both a head and a tail`() {
        val tail = ReportAssembler.garminTailMs(captureEndMs = t0 + 7 * 3_600_000, sleepEndMs = t0 + 9 * 3_600_000)
        val head = ReportAssembler.garminHeadMs(captureStartMs = t0 + 1 * 3_600_000, sleepStartMs = t0)
        assertEquals(2 * 3_600_000L, tail)
        assertEquals(1 * 3_600_000L, head)
    }

    @Test
    fun `the TLDR tail threshold is 15 minutes`() {
        assertEquals(15 * 60_000L, ReportAssembler.GARMIN_TAIL_TLDR_THRESHOLD_MS)
    }

    // ---- spectral gate-rejection share ----

    private fun capture(processed: Long?, spectral: Long?, gate: Int?) = CaptureStats(
        schemaVersion = 6, windowsProcessed = processed, windowsSkipped = 0,
        ambientDbfsMedian = -50.0, ambientDbfsP95 = -40.0,
        clipCount = 0, thermalThrottleEvents = 0,
        levelGateSkipped = gate, spectralSkipped = spectral,
    )

    @Test
    fun `gate rejection mirrors the desktop formula on session-34-shaped counters`() {
        // windows_processed=43066, spectral_skipped=32925, level_gate_skipped=467
        // → 32925 / (43066 + 467) ≈ 75.63%.
        val percent = ReportAssembler.gateRejectionPercent(capture(43_066, 32_925, 467))!!
        assertEquals(32_925 * 100.0 / (43_066 + 467), percent, 1e-9)
        assertEquals(75.63, percent, 0.01)
    }

    @Test
    fun `a zero denominator yields null — never a fabricated 0 percent`() {
        assertNull(ReportAssembler.gateRejectionPercent(capture(processed = 0, spectral = 0, gate = 0)))
        // No counters at all (pre-v4 stats) — same omission.
        assertNull(ReportAssembler.gateRejectionPercent(capture(processed = null, spectral = null, gate = null)))
        // Even spectral rejections with a zero denominator are omitted with it.
        assertNull(ReportAssembler.gateRejectionPercent(capture(processed = 0, spectral = 12_000, gate = 0)))
    }

    @Test
    fun `zero spectral rejections with a real denominator render a truthful 0 percent`() {
        assertEquals(
            0.0,
            ReportAssembler.gateRejectionPercent(capture(processed = 43_066, spectral = 0, gate = 467))!!,
            1e-9,
        )
        // Missing spectral counter (pre-v4 writer) behaves as 0, not null — the denominator exists.
        assertEquals(
            0.0,
            ReportAssembler.gateRejectionPercent(capture(processed = 43_066, spectral = null, gate = 0))!!,
            1e-9,
        )
    }

    @Test
    fun `gate-only windows count toward the denominator`() {
        // 0 analyzed + 5_000 gate-rejected windows, 2_000 of which would have been skipped
        // spectrally → 2_000 / 5_000 = 40%.
        assertEquals(
            40.0,
            ReportAssembler.gateRejectionPercent(capture(processed = 0, spectral = 2_000, gate = 5_000))!!,
            1e-9,
        )
    }
}
