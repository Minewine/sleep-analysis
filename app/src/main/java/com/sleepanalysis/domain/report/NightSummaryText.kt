package com.sleepanalysis.domain.report

import com.sleepanalysis.domain.scoring.SnoreScore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * The shareable plain-text night summary (report screen share action). Pure and
 * timezone-explicit: times render in the SESSION's zone (not the device's), so a summary
 * shared from a trip still reads correctly. Deliberately conservative: comparisons appear
 * only when the version gates allow them (same detector for time/share, same score formula
 * for the score), mirroring the on-screen TL;DR.
 */
object NightSummaryText {

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

    /**
     * One derivation of the previous-night comparison (plan T4b): the version gates, the
     * signed delta and the score comparability — computed ONCE here and consumed by both
     * the share text ([build]) and the report screen's TL;DR card, which used to
     * re-implement the gating and diverge (defect D-22's root pattern).
     */
    fun previousNightComparison(report: MorningReport): PreviousNightComparison? =
        report.previousNight?.let { prev ->
            if (prev.sameDetectorVersion && prev.snoreSeconds != null) {
                PreviousNightComparison(
                    compared = true,
                    deltaSeconds = report.snoreSeconds - prev.snoreSeconds,
                    scoreComparable = prev.sameScoreFormula && prev.snoreScore != null,
                )
            } else {
                PreviousNightComparison(compared = false, deltaSeconds = 0, scoreComparable = false)
            }
        }

    /** The shared previous-night comparison state — see [previousNightComparison]. */
    data class PreviousNightComparison(
        val compared: Boolean,
        val deltaSeconds: Long,
        val scoreComparable: Boolean,
    )

    fun build(report: MorningReport): String {
        val zone = ZoneId.of(report.timeZone)
        fun time(ms: Long): String = TIME.format(Instant.ofEpochMilli(ms).atZone(zone))
        fun date(ms: Long): String = DATE.format(Instant.ofEpochMilli(ms).atZone(zone))
        fun hms(seconds: Long): String {
            val s = seconds.coerceAtLeast(0)
            val h = s / 3600
            val m = (s % 3600) / 60
            return if (h > 0) "${h}h ${m}m" else "${m}m"
        }
        fun oneDecimalMin(seconds: Long): String =
            String.format(java.util.Locale.US, "%.1f min", seconds / 60.0)

        val captureStart = report.captureWindowStartMs ?: report.startedAt
        val capturedSeconds = (report.endedAt - captureStart).coerceAtLeast(0) / 1000
        val lines = mutableListOf<String>()
        lines += "Night of ${date(report.startedAt)} (${report.timeZone.substringAfterLast('/')})"
        lines += "Snored ${hms(report.snoreSeconds)} — ${String.format(java.util.Locale.US, "%.0f", report.snoreSharePercent)}% " +
            "of the ${hms(capturedSeconds)} captured."

        report.boutStats?.let {
            lines += "Worst stretch: ${hms(it.longestBoutMs / 1000)} " +
                "(${time(it.longestBoutStartMs)}–${time(it.longestBoutEndMs)})."
        }
        report.longestSnore?.let {
            lines += "Longest burst: ${hms(it.durationMs / 1000)} from ${time(it.startMs)}."
        }
        // First-vs-second-half shape of the capture window (same numbers as the report screen's
        // line under the hourly bars — minutes per captured hour per half).
        report.nightShape?.let { shape ->
            lines += "First half ${oneDecimalMin(shape.firstHalfSnoreSeconds)} (rate " +
                "${String.format(java.util.Locale.US, "%.1f", shape.firstHalfRatePerHour)}/h) → " +
                "second half ${oneDecimalMin(shape.secondHalfSnoreSeconds)} (" +
                "${String.format(java.util.Locale.US, "%.1f", shape.secondHalfRatePerHour)}/h)."
        }
        if (report.snoreEventCount > 0) {
            lines += "Score ${report.snoreScore}/100 (share " +
                "${String.format(java.util.Locale.US, "%.0f", report.scoreBreakdown.sharePoints)} + intensity " +
                "${String.format(java.util.Locale.US, "%.0f", report.scoreBreakdown.intensityPoints)}; ${SnoreScore.FORMULA_VERSION})."
        }
        report.topClips.firstOrNull()?.let { clip ->
            val startMs = report.startedAt + clip.offsetMs
            lines += "Loudest clip: ${time(startMs)} at ${String.format(java.util.Locale.US, "%.1f", clip.peakDbfs)} dBFS."
        }
        // Only verifiable quiet counts as "quiet stretches" (P2-5); hours the mic never
        // heard get their own line — a shared summary must not claim measured quiet for
        // spans that were never captured.
        val gapTotals = QuietStretchTotals.of(report.quietGaps)
        if (gapTotals.quietCount > 0) {
            lines += "Quiet stretches ≥10 min: ${gapTotals.quietCount} (longest " +
                "${hms(gapTotals.quietLongestMs!! / 1000)})."
        }
        if (gapTotals.uncapturedCount > 0) {
            lines += "Not captured ≥10 min: ${gapTotals.uncapturedCount} (longest " +
                "${hms(gapTotals.uncapturedLongestMs!! / 1000)})."
        }

        // Garmin tail/head (display-only): the two devices measured different windows — say so
        // instead of letting the shared text imply the whole night was heard.
        report.garminSleep?.let { sleep ->
            if (sleep.tailMs > 0) {
                lines += "Watch shows sleep until ${time(sleep.sleepEndMs)} — " +
                    "last ${hms(sleep.tailMs / 1000)} has no audio."
            }
            if (sleep.headMs > 0) {
                lines += "Audio capture started ${hms(sleep.headMs / 1000)} after sleep onset."
            }
        }

        report.previousNight?.let { prev ->
            val comparison = previousNightComparison(report)!!
            if (comparison.compared) {
                val delta = comparison.deltaSeconds
                val sign = if (delta > 0) "+" else if (delta < 0) "−" else ""
                // Score comparison gated on the formula version: stored scores from a
                // different formula are not comparable (docs/NIGHT_REPORT.md §Score).
                val scorePart = if (comparison.scoreComparable) {
                    "score ${report.snoreScore} vs ${prev.snoreScore}"
                } else {
                    "score ${report.snoreScore}"
                }
                // compared=true implies prev.snoreSeconds != null (checked in the helper).
                lines += "vs previous night: ${hms(prev.snoreSeconds!!)} snoring " +
                    "($sign${hms(abs(delta))}), $scorePart."
            } else {
                lines += "Previous night not compared (different detector/score version)."
            }
        }
        return lines.joinToString("\n")
    }
}
