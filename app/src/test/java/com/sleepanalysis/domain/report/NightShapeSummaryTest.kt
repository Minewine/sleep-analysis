package com.sleepanalysis.domain.report

import com.sleepanalysis.data.db.entity.AcousticEventEntity
import com.sleepanalysis.data.db.entity.EventType
import com.sleepanalysis.data.db.entity.SessionStatus
import com.sleepanalysis.data.db.entity.SleepSessionEntity
import com.sleepanalysis.data.db.entity.UserLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * First-vs-second-half snoring shape of the capture window ([NightShapeSummary]): the
 * midpoint split, the clip-per-half union semantics (a straddling burst counts in BOTH
 * halves, once each), per-hour rates, and the null-without-capture-evidence contract.
 */
class NightShapeSummaryTest {

    private val t0 = 1_730_000_000_000L
    private val captureStart = t0
    private val captureEnd = t0 + 8 * 3_600_000L
    private val midpoint = t0 + 4 * 3_600_000L

    private fun snoreEvent(id: Long, startMs: Long, durationMs: Long, userLabel: String? = null) =
        AcousticEventEntity(
            id = id, sessionId = 1, type = EventType.SNORE,
            startMs = startMs, endMs = startMs + durationMs,
            offsetMs = startMs - t0, durationMs = durationMs,
            peakDbfs = -15.0, meanDbfs = -20.0, intensityTier = "LIGHT",
            confidence = 0.9, modelVersion = "energy-heuristic-v1-spectral",
            userLabel = userLabel,
        )

    private fun shape(events: List<AcousticEventEntity>, hasEvidence: Boolean = true) =
        ReportAssembler.nightShapeSummary(events, captureStart, captureEnd, hasEvidence)!!

    private fun evidenceStats(processed: Long = 57_000) = CaptureStats(
        schemaVersion = 2, windowsProcessed = processed, windowsSkipped = 0,
        ambientDbfsMedian = -50.0, ambientDbfsP95 = -40.0,
        clipCount = 10, thermalThrottleEvents = 0,
    )

    private fun session() = SleepSessionEntity(
        id = 1, startedAt = t0, endedAt = captureEnd,
        status = SessionStatus.COMPLETED, timeZone = "Europe/Zurich",
    )

    // ---- pure helper: split, straddle semantics, rates ----

    @Test
    fun `midpoint split assigns known seconds to each half`() {
        val first = snoreEvent(1, t0 + 3_600_000, 30 * 60_000) // 01:00–01:30, first half
        val second = snoreEvent(2, t0 + 5 * 3_600_000, 30 * 60_000) // 05:00–05:30, second half
        val s = shape(listOf(first, second))
        assertEquals(captureStart, s.captureStartMs)
        assertEquals(captureEnd, s.captureEndMs)
        assertEquals(midpoint, s.midpointMs)
        assertEquals(1_800L, s.firstHalfSnoreSeconds)
        assertEquals(1, s.firstHalfEventCount)
        assertEquals(1_800L, s.secondHalfSnoreSeconds)
        assertEquals(1, s.secondHalfEventCount)
        // 30 snoring minutes over a 4 h half.
        assertEquals(7.5, s.firstHalfRatePerHour, 0.0001)
        assertEquals(7.5, s.secondHalfRatePerHour, 0.0001)
    }

    @Test
    fun `a burst straddling the midpoint counts in BOTH halves, once clipped per half`() {
        // 03:00–05:00 burst: 1 h clipped into the first half, 1 h into the second — the halves
        // never double-count the same wall-clock time.
        val straddler = snoreEvent(3, t0 + 3 * 3_600_000, 2 * 3_600_000)
        val s = shape(listOf(straddler))
        assertEquals(3_600L, s.firstHalfSnoreSeconds)
        assertEquals(1, s.firstHalfEventCount)
        assertEquals(3_600L, s.secondHalfSnoreSeconds)
        assertEquals(1, s.secondHalfEventCount)
        assertEquals(7_200L, s.firstHalfSnoreSeconds + s.secondHalfSnoreSeconds)
    }

    @Test
    fun `a burst ending exactly at the midpoint belongs to the first half only`() {
        // Zero-length clip in the second half (e == s) must not count there.
        val endsAtMidpoint = snoreEvent(4, t0 + 3 * 3_600_000, 3_600_000) // 03:00–04:00
        val s = shape(listOf(endsAtMidpoint))
        assertEquals(1, s.firstHalfEventCount)
        assertEquals(0, s.secondHalfEventCount)
        assertEquals(3_600L, s.firstHalfSnoreSeconds)
        assertEquals(0L, s.secondHalfSnoreSeconds)
    }

    @Test
    fun `overlapping bursts inside one half union instead of summing`() {
        // 01:00–01:30 and 01:15–01:45 → union 45 min, but two counted bursts.
        val a = snoreEvent(5, t0 + 3_600_000, 30 * 60_000)
        val b = snoreEvent(6, t0 + 3_600_000 + 15 * 60_000, 30 * 60_000)
        val s = shape(listOf(a, b))
        assertEquals(2_700L, s.firstHalfSnoreSeconds)
        assertEquals(2, s.firstHalfEventCount)
        assertEquals(0L, s.secondHalfSnoreSeconds)
    }

    @Test
    fun `rate math uses each half's actual captured hours`() {
        // 1 h window → two 30 min halves: 60 s of snoring in the first half = 2 min per hour.
        val s = ReportAssembler.nightShapeSummary(
            listOf(snoreEvent(7, t0, 60_000)), t0, t0 + 3_600_000, hasCaptureEvidence = true,
        )!!
        assertEquals(t0 + 1_800_000, s.midpointMs)
        assertEquals(60L, s.firstHalfSnoreSeconds)
        assertEquals(2.0, s.firstHalfRatePerHour, 0.0001)
        assertEquals(0.0, s.secondHalfRatePerHour, 0.0001)
    }

    @Test
    fun `null without capture evidence or with a degenerate window`() {
        val events = listOf(snoreEvent(8, t0 + 3_600_000, 60_000))
        assertNull(
            ReportAssembler.nightShapeSummary(events, captureStart, captureEnd, hasCaptureEvidence = false),
        )
        // Degenerate/empty windows: nothing to split.
        assertNull(ReportAssembler.nightShapeSummary(events, captureStart, captureStart, hasCaptureEvidence = true))
        assertNull(ReportAssembler.nightShapeSummary(events, captureEnd, captureStart, hasCaptureEvidence = true))
    }

    @Test
    fun `a single event covering the whole window splits at the midpoint`() {
        val whole = snoreEvent(9, t0, 8 * 3_600_000)
        val s = shape(listOf(whole))
        assertEquals(4 * 3_600L, s.firstHalfSnoreSeconds)
        assertEquals(4 * 3_600L, s.secondHalfSnoreSeconds)
        assertEquals(1, s.firstHalfEventCount)
        assertEquals(1, s.secondHalfEventCount)
        // 240 snoring minutes over each 4 h half.
        assertEquals(60.0, s.firstHalfRatePerHour, 0.0001)
        assertEquals(60.0, s.secondHalfRatePerHour, 0.0001)
    }

    @Test
    fun `an empty event set yields zero seconds, zero counts, zero rates`() {
        val s = shape(emptyList())
        assertEquals(0L, s.firstHalfSnoreSeconds)
        assertEquals(0, s.firstHalfEventCount)
        assertEquals(0.0, s.firstHalfRatePerHour, 0.0001)
        assertEquals(0L, s.secondHalfSnoreSeconds)
        assertEquals(0, s.secondHalfEventCount)
        assertEquals(0.0, s.secondHalfRatePerHour, 0.0001)
    }

    @Test
    fun `events outside the capture window contribute nothing`() {
        val before = snoreEvent(14, t0 - 3_600_000, 3_600_000) // ends exactly at capture start
        val after = snoreEvent(15, captureEnd, 3_600_000) // starts exactly at capture end
        val s = shape(listOf(before, after))
        assertEquals(0L, s.firstHalfSnoreSeconds)
        assertEquals(0L, s.secondHalfSnoreSeconds)
        assertEquals(0, s.firstHalfEventCount)
        assertEquals(0, s.secondHalfEventCount)
    }

    // ---- assemble-level flow: evidence gate, delayed capture anchor, label-awareness ----

    @Test
    fun `assemble exposes the shape only with capture evidence`() {
        val events = listOf(snoreEvent(10, t0 + 3_600_000, 60_000))

        val withStats = ReportAssembler.assemble(session(), events, emptyList(), emptyList(), capture = evidenceStats())!!
        assertNotNull(withStats.nightShape)
        assertEquals(captureStart, withStats.nightShape!!.captureStartMs)
        assertEquals(captureEnd, withStats.nightShape!!.captureEndMs)

        // No stats (legacy night) — nothing was measured.
        assertNull(ReportAssembler.assemble(session(), events, emptyList(), emptyList())!!.nightShape)
        // Zero processed windows measured nothing (P2-7).
        assertNull(
            ReportAssembler.assemble(session(), events, emptyList(), emptyList(), capture = evidenceStats(processed = 0))!!
                .nightShape,
        )
        // Unknown stats (recovered finalize) — no evidence either.
        assertNull(
            ReportAssembler.assemble(
                session(), events, emptyList(), emptyList(),
                capture = evidenceStats(processed = 0).copy(windowsProcessed = null),
            )!!.nightShape,
        )
    }

    @Test
    fun `the shape anchors on the capture window when a start delay exists`() {
        // Capture starts 2 h after the tap: window 02:00–08:00, midpoint 05:00 — bursts at
        // 03:00 and 06:00 land on either side of the SHIFTED midpoint, not the tap midpoint.
        val delayed = evidenceStats(processed = 50_000).copy(captureStartMs = t0 + 2 * 3_600_000)
        val events = listOf(
            snoreEvent(11, t0 + 3 * 3_600_000, 60_000),
            snoreEvent(12, t0 + 6 * 3_600_000, 60_000),
        )
        val shape = ReportAssembler.assemble(session(), events, emptyList(), emptyList(), capture = delayed)!!
            .nightShape!!
        assertEquals(t0 + 2 * 3_600_000, shape.captureStartMs)
        assertEquals(t0 + 5 * 3_600_000, shape.midpointMs)
        assertEquals(1, shape.firstHalfEventCount)
        assertEquals(1, shape.secondHalfEventCount)
    }

    @Test
    fun `the shape is label-aware — a relabeled cough never counts as snoring`() {
        val cough = snoreEvent(13, t0 + 3_600_000, 10 * 60_000, userLabel = UserLabel.COUGH)
        val shape = ReportAssembler.assemble(session(), listOf(cough), emptyList(), emptyList(), capture = evidenceStats())!!
            .nightShape!!
        assertEquals(0L, shape.firstHalfSnoreSeconds)
        assertEquals(0, shape.firstHalfEventCount)
        assertEquals(0L, shape.secondHalfSnoreSeconds)
        assertEquals(0, shape.secondHalfEventCount)
    }

    @Test
    fun `assemble reports the stage spans it chose alongside the shape`() {
        val stages = listOf(
            StageSpan(t0 + 3_600_000, t0 + 3_900_000, "REM", ReportAssembler.STAGE_SOURCE_GARMIN),
            StageSpan(t0 + 3_900_000, t0 + 4_200_000, "LIGHT", ReportAssembler.STAGE_SOURCE_GARMIN),
        )
        val report = ReportAssembler.assemble(session(), emptyList(), emptyList(), emptyList(), garminStages = stages)!!
        assertEquals(stages, report.stageSpans)
        assertEquals(ReportAssembler.STAGE_SOURCE_GARMIN, report.stageSource)
    }
}
