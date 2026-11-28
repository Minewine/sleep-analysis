package com.sleepanalysis.domain.report

import com.sleepanalysis.data.db.entity.AcousticEventEntity
import com.sleepanalysis.data.db.entity.EventType
import com.sleepanalysis.data.db.entity.SessionStatus
import com.sleepanalysis.data.db.entity.SleepSessionEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wall-clock hourly buckets ([ReportAssembler.hourlyBuckets]): keyed by the EVENT's local hour
 * in the session zone (never the offset-from-start grid — see the discriminator test), with
 * per-bucket captured-minutes coverage and the partial flag, and zoned hour stepping across DST.
 */
class HourlyBucketsWallClockTest {

    private val zone = ZoneId.of("Europe/Zurich")
    private val labelFormat = DateTimeFormatter.ofPattern("HH:mm")

    private fun session(startedAt: Long, endedAt: Long) = SleepSessionEntity(
        id = 1, startedAt = startedAt, endedAt = endedAt,
        status = SessionStatus.COMPLETED, timeZone = zone.id,
    )

    private fun snoreEvent(id: Long, startMs: Long, durationMs: Long, sessionStart: Long, tier: String = "LIGHT") =
        AcousticEventEntity(
            id = id, sessionId = 1, type = EventType.SNORE,
            startMs = startMs, endMs = startMs + durationMs,
            offsetMs = startMs - sessionStart, durationMs = durationMs,
            peakDbfs = -15.0, meanDbfs = -20.0, intensityTier = tier,
            confidence = 0.9, modelVersion = "energy-heuristic-v1-spectral",
        )

    private fun localMs(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun label(hourStartMs: Long): String =
        labelFormat.format(Instant.ofEpochMilli(hourStartMs).atZone(zone))

    // ---- wall-clock keying (the case that distinguishes it from the old offset grid) ----

    @Test
    fun `buckets key on the wall-clock local hour, not the offset-from-start grid`() {
        // Session starts 23:30 (mid-hour): on the old offset grid a burst 40 min in would land
        // in bucket 0 and one 2 h 40 min in, in bucket 2 — but their WALL-CLOCK hours are
        // 00:00 and 02:00. An hour-aligned session cannot tell the two grids apart; this can.
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 30)
        val end = localMs(LocalDate.of(2026, 11, 6), 7, 30)
        val e1 = snoreEvent(1, localMs(LocalDate.of(2026, 11, 6), 0, 10), 60_000, start)
        val e2 = snoreEvent(2, localMs(LocalDate.of(2026, 11, 6), 2, 10), 30_000, start)
        val buckets = ReportAssembler.hourlyBuckets(session(start, end), listOf(e1, e2), start, end)
        assertEquals(
            listOf("23:00", "00:00", "01:00", "02:00", "03:00", "04:00", "05:00", "06:00", "07:00"),
            buckets.map { label(it.hourStartMs) },
        )
        assertEquals(60L, buckets[1].snoreSeconds) // the 00:10 burst → the 00:00 hour
        assertEquals(30L, buckets[3].snoreSeconds) // the 02:10 burst → the 02:00 hour
        assertEquals(0L, buckets[0].snoreSeconds) // not the offset grid's bucket 0
        assertEquals(0L, buckets[2].snoreSeconds)
    }

    // ---- coverage minutes and the partial flag ----

    @Test
    fun `partial first and last buckets carry clipped coverage minutes`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 30)
        val end = localMs(LocalDate.of(2026, 11, 6), 7, 30)
        val buckets = ReportAssembler.hourlyBuckets(session(start, end), emptyList(), start, end)
        assertEquals(9, buckets.size)
        assertEquals(30L, buckets.first().capturedMinutes)
        assertTrue(buckets.first().partial)
        buckets.subList(1, buckets.size - 1).forEach { bucket ->
            assertEquals(60L, bucket.capturedMinutes)
            assertFalse(bucket.partial)
        }
        assertEquals(30L, buckets.last().capturedMinutes)
        assertTrue(buckets.last().partial)
        // Coverage sums to the real capture window, never to the full grid (8 × 60).
        assertEquals(480L, buckets.sumOf { it.capturedMinutes })
    }

    @Test
    fun `an hour-aligned capture window has no partial bucket`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 0)
        val end = localMs(LocalDate.of(2026, 11, 6), 6, 0)
        val buckets = ReportAssembler.hourlyBuckets(session(start, end), emptyList(), start, end)
        assertEquals(7, buckets.size)
        assertTrue(buckets.none { it.partial })
        assertTrue(buckets.all { it.capturedMinutes == 60L })
    }

    @Test
    fun `a sub-hour capture window is a single partial bucket`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 10)
        val end = localMs(LocalDate.of(2026, 11, 5), 23, 50)
        val buckets = ReportAssembler.hourlyBuckets(session(start, end), emptyList(), start, end)
        assertEquals(1, buckets.size)
        assertEquals(40L, buckets.single().capturedMinutes)
        assertTrue(buckets.single().partial)
        assertEquals("23:00", label(buckets.single().hourStartMs))
    }

    @Test
    fun `degenerate capture windows yield no buckets`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 0)
        assertTrue(ReportAssembler.hourlyBuckets(session(start, start), emptyList(), start, start).isEmpty())
        assertTrue(ReportAssembler.hourlyBuckets(session(start, start - 1), emptyList(), start, start - 1).isEmpty())
    }

    // ---- event placement edges ----

    @Test
    fun `an event starting exactly on an hour boundary lands in that hour's bucket`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 0)
        val end = localMs(LocalDate.of(2026, 11, 6), 6, 0)
        val onBoundary = snoreEvent(3, localMs(LocalDate.of(2026, 11, 6), 2, 0), 60_000, start)
        val atCaptureEnd = snoreEvent(4, end, 60_000, start) // starts AT the window end
        val beforeWindow = snoreEvent(5, start - 1_800_000, 1_800_000, start) // ends AT the window start
        val buckets = ReportAssembler.hourlyBuckets(
            session(start, end), listOf(onBoundary, atCaptureEnd, beforeWindow), start, end,
        )
        // Only the 02:00 hour counts; the boundary-touching events outside the window's hour
        // grid contribute nothing (floor-hour keys outside the grid are skipped).
        assertEquals(60L, buckets[3].snoreSeconds)
        assertTrue(buckets.withIndex().none { (i, b) -> i != 3 && b.snoreSeconds > 0 })
    }

    @Test
    fun `a burst straddling an hour boundary lands in its start hour only and overlaps sum`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 0)
        val end = localMs(LocalDate.of(2026, 11, 6), 6, 0)
        val straddler = snoreEvent(6, localMs(LocalDate.of(2026, 11, 6), 1, 50), 20 * 60_000, start) // 01:50–02:10
        val first = snoreEvent(7, localMs(LocalDate.of(2026, 11, 6), 3, 0), 60_000, start)
        val second = snoreEvent(8, localMs(LocalDate.of(2026, 11, 6), 3, 30), 60_000, start)
        val buckets = ReportAssembler.hourlyBuckets(
            session(start, end), listOf(straddler, first, second), start, end,
        )
        // Union-unaware ON PURPOSE: the full 20 min goes to the 01:00 bucket, none to 02:00…
        assertEquals(1_200L, buckets[2].snoreSeconds)
        assertEquals(0L, buckets[3].snoreSeconds)
        // …and two overlapping 1 min bursts in the 03:00 bucket sum to 2 min, not 1.
        assertEquals(120L, buckets[4].snoreSeconds)
    }

    @Test
    fun `a bucket's max tier is the highest-ranked event in that hour`() {
        val start = localMs(LocalDate.of(2026, 11, 5), 23, 0)
        val end = localMs(LocalDate.of(2026, 11, 6), 3, 0)
        val hour1 = localMs(LocalDate.of(2026, 11, 6), 1, 0)
        val events = listOf(
            snoreEvent(9, hour1, 60_000, start, tier = "LIGHT"),
            snoreEvent(10, hour1 + 1_000, 60_000, start, tier = "LOUD"),
            snoreEvent(11, hour1 + 2_000, 60_000, start, tier = "QUIET"), // must not lower it
        )
        val buckets = ReportAssembler.hourlyBuckets(session(start, end), events, start, end)
        assertEquals("LOUD", buckets[2].maxTier)
        assertNull(buckets[0].maxTier) // a silent hour has no tier
        assertNull(buckets[1].maxTier)
    }

    // ---- DST: Europe/Zurich 2026-10-25, clocks fall back 03:00 CEST → 02:00 CET ----

    @Test
    fun `a session crossing the fall-back boundary neither loops nor skips an hour`() {
        // The local day is 25 h: a 00:30–06:30 local window spans 7 REAL hours across 8
        // local-hour buckets, two of which are both labeled "02:00" (the repeated hour).
        val date = LocalDate.of(2026, 10, 25)
        val start = localMs(date, 0, 30) // 00:30 CEST
        val end = localMs(date, 6, 30) // 06:30 CET
        assertEquals(7 * 3_600_000L, end - start) // the fold makes 6 local hours 7 real hours
        val buckets = ReportAssembler.hourlyBuckets(session(start, end), emptyList(), start, end)
        assertEquals(8, buckets.size)
        // Strictly increasing epochs: no loop, no skip.
        assertTrue(buckets.zipWithNext().all { (a, b) -> b.hourStartMs > a.hourStartMs })
        // Exactly two buckets carry the repeated "02:00" label, 1 real hour apart.
        val twoOclocks = buckets.filter { label(it.hourStartMs) == "02:00" }
        assertEquals(2, twoOclocks.size)
        assertEquals(3_600_000L, twoOclocks[1].hourStartMs - twoOclocks[0].hourStartMs)
        // Coverage: 30-min clipped ends, six full hours, summing to the honest 7 real hours.
        assertTrue(buckets.first().partial)
        assertTrue(buckets.last().partial)
        assertEquals(30L, buckets.first().capturedMinutes)
        assertEquals(30L, buckets.last().capturedMinutes)
        assertTrue(buckets.subList(1, buckets.size - 1).all { it.capturedMinutes == 60L && !it.partial })
        assertEquals(420L, buckets.sumOf { it.capturedMinutes })
    }

    @Test
    fun `events around the DST fold land in the bucket of their actual local hour`() {
        val date = LocalDate.of(2026, 10, 25)
        val start = localMs(date, 0, 0) // 00:00 CEST
        val end = localMs(date, 6, 0) // 06:00 CET
        // Unambiguous hours on either side of the fold: 01:10 CEST and 04:10 CET.
        val beforeFold = snoreEvent(20, start + 70 * 60_000, 60_000, start)
        val afterFold = snoreEvent(21, end - 110 * 60_000, 60_000, start)
        val buckets = ReportAssembler.hourlyBuckets(
            session(start, end), listOf(beforeFold, afterFold), start, end,
        )
        assertEquals(7, buckets.size)
        assertEquals(60L, buckets[1].snoreSeconds) // the 01:00 CEST bucket
        assertEquals(60L, buckets[5].snoreSeconds) // the 04:00 CET bucket
        // Whatever the hour, the buckets conserve the events' full durations.
        assertEquals(120L, buckets.sumOf { it.snoreSeconds })
    }
}
