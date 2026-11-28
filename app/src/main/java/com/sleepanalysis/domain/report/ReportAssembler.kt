package com.sleepanalysis.domain.report

import com.sleepanalysis.data.db.entity.AcousticEventEntity
import com.sleepanalysis.data.db.entity.AudioClipEntity
import com.sleepanalysis.data.db.entity.EventType
import com.sleepanalysis.data.db.entity.SessionStatus
import com.sleepanalysis.data.db.entity.SleepSessionEntity
import com.sleepanalysis.domain.scoring.SnoreScore

data class HourlyBucket(
    /**
     * Epoch ms of the bucket's WALL-CLOCK local-hour start in the session's timezone — buckets
     * are keyed by local hour ("02:00"), never by offset from session start (an offset grid
     * drifts with a start delay and reads as a shifted night).
     */
    val hourStartMs: Long,
    val snoreSeconds: Long,
    val maxTier: String?,
    /** Captured minutes in this bucket: the hour's intersection with the capture window. */
    val capturedMinutes: Long,
    /** True when the hour is only partly inside the capture window (first/last bucket). */
    val partial: Boolean,
)

/**
 * First-vs-second-half snoring shape of the capture window (display-only): the label-aware
 * UNION snoring seconds and snore-burst count per half — split at the capture window's
 * midpoint — with each half's per-hour rate (snoring minutes per captured hour) so the halves
 * stay comparable. An event straddling the midpoint is counted in BOTH halves, once clipped
 * per half. Null without capture evidence: no capture stats, a stats payload without
 * `windows_processed` (heartbeat-only recovered finalize), or zero processed windows —
 * nothing was measured.
 */
data class NightShapeSummary(
    val captureStartMs: Long,
    val captureEndMs: Long,
    /** The split point — the capture window's midpoint. */
    val midpointMs: Long,
    val firstHalfSnoreSeconds: Long,
    val firstHalfEventCount: Int,
    /** Snoring minutes per captured hour in the first half. */
    val firstHalfRatePerHour: Double,
    val secondHalfSnoreSeconds: Long,
    val secondHalfEventCount: Int,
    /** Snoring minutes per captured hour in the second half. */
    val secondHalfRatePerHour: Double,
)

data class ClipRef(
    val eventId: Long,
    val filePath: String,
    /** Offset from session start — with the session start, the clip's absolute timestamp. */
    val offsetMs: Long,
    val durationMs: Long,
    val intensityTier: String,
    val eventType: String,
    /** The clipped event's analysis-path peak — ranking + summary display (night-report). */
    val peakDbfs: Double,
)

data class GarminMetric(
    val measurementType: String,
    val value: Double,
    val unit: String,
    val timestampMs: Long,
)

/**
 * Garmin's own view of this night, parsed report-time from the verbatim dailySleep raw payload
 * (docs/NIGHT_REPORT.md §Garmin). The window overlap makes the vendor/acoustic join honest:
 * the two devices may have measured substantially different windows, and the report must say
 * so instead of silently aligning them.
 */
data class GarminSleepSummary(
    /** ISO yyyy-MM-dd Garmin day (the wake date) the summary was read from. */
    val date: String,
    val sleepStartMs: Long,
    val sleepEndMs: Long,
    /** Garmin headline sleep score (0–100), null when the payload predates the parser fix. */
    val sleepScore: Double?,
    /** Overlap between the Garmin sleep window and the session's capture window. */
    val overlapWithCaptureMs: Long,
    val captureWindowStartMs: Long,
    val captureWindowEndMs: Long,
    /**
     * Garmin's sleep continues past capture end by this much (ms; 0 when the watch ends first)
     * — the "watch shows sleep until …" tail, display-only.
     */
    val tailMs: Long = 0,
    /** Sleep began this much before audio capture started (ms; 0 when capture starts first). */
    val headMs: Long = 0,
)

/** How completely this night is linked to Garmin data (drives a non-blocking banner). */
enum class GarminLinkStatus {
    /** Raw payload present — the Garmin card shows the sleep window + overlap. */
    LINKED,

    /** Day-window metrics imported, but the raw payload (and thus the window) is unavailable. */
    METRICS_ONLY,

    /** No Garmin data at all for this night. */
    MISSING,
}

/** Pure pick of the previous comparable night (COMPLETED/RECOVERED, strictly earlier). */
object PreviousNight {
    /**
     * What makes a session a full night for comparison purposes: a stray short evening test
     * session (e.g. a 1 h recording stopped at bedtime) must not become the anchor of the
     * TL;DR "vs previous night" line when a real 7 h night exists just before it.
     */
    const val NIGHT_LIKE_MIN_IN_BED_MS: Long =
        com.sleepanalysis.domain.policy.MissedNightPolicy.NIGHT_LIKE_MIN_IN_BED_MS

    fun isEligible(session: SleepSessionEntity): Boolean =
        session.endedAt != null && (session.status == SessionStatus.COMPLETED ||
            session.status == SessionStatus.RECOVERED)

    /**
     * The latest eligible session strictly before [current]'s start, preferring NIGHT-LIKE
     * ones ([NIGHT_LIKE_MIN_IN_BED_MS] in bed) — the comparison anchors on a full night when
     * one exists and falls back to the latest eligible session otherwise, so a history of
     * only short sessions still gets a comparison. The id tie-break keeps the pick
     * deterministic when two sessions share a start timestamp.
     */
    fun pick(sessions: List<SleepSessionEntity>, current: SleepSessionEntity): SleepSessionEntity? {
        val candidates = sessions.asSequence()
            .filter { it.id != current.id && it.startedAt < current.startedAt }
            .filter(::isEligible)
            .sortedWith(compareByDescending<SleepSessionEntity> { it.startedAt }.thenByDescending { it.id })
        val nightLike = candidates.firstOrNull {
            it.endedAt!! - it.startedAt >= NIGHT_LIKE_MIN_IN_BED_MS
        }
        return nightLike ?: candidates.firstOrNull()
    }
}

/** The previous completed night, as its stored measurements recorded it — comparison input. */
data class PreviousNightSummary(
    val sessionId: Long,
    val startedAt: Long,
    val snoreSeconds: Long?,
    val sharePercent: Double?,
    val snoreScore: Int?,
    /** Score-formula version of the previous night's stored SNORE_SCORE row (see SnoreScore). */
    val scoreFormulaVersion: String?,
    /** Detector version of the previous night's snore events. */
    val detectorVersion: String?,
    /** True when BOTH nights' detector versions are known and equal — gate for time comparisons. */
    val sameDetectorVersion: Boolean,
    /** True when the previous score row used the current formula — gate for score comparison. */
    val sameScoreFormula: Boolean,
)

/** The night's longest single snore event (the "worst continuous spell" headline number). */
data class LongSnoreEvent(
    val startMs: Long,
    val durationMs: Long,
    val peakDbfs: Double,
)

/** How much of the night's snoring has retained audio (drives a non-blocking banner). */
data class ClipCoverage(
    /** Snoring spells (events) with a clip. */
    val snoreEventsWithClip: Int,
    val snoreEventCount: Int,
    /** Union snoring seconds with a clip / in total — overlap-aware (SnoreMath). */
    val coveredSeconds: Long,
    val totalSeconds: Long,
)

/**
 * One vendor stage span (epoch ms) — the sleepLevels timeline of a linked session. [source]
 * is the writing importer's row source ("WEARABLE" = Health Connect import, "GARMIN" =
 * Garmin import; null for rows written before the source column existed) — the report's
 * stage section is labeled with it.
 */
data class StageSpan(
    val startMs: Long,
    val endMs: Long,
    val stage: String,
    val source: String? = null,
)

/** Which vendor stage a bout fell in, and how much of it that stage covered. */
data class BoutStage(val stage: String, val coveredFraction: Double)

/** Snoring time (union) that fell inside one vendor stage span. */
data class StageSnoreMinutes(val stage: String, val snoreMinutes: Long, val stageMinutes: Long)

/** Self-logged daily factor (user-entered context — never a measurement, no tier). */
data class FactorEntry(
    val factorKey: String,
    val valueNum: Double?,
    val valueText: String?,
)

/**
 * The morning report — the central UX (docs/PRODUCT_VISION.md §5). Pure domain: assembled only
 * from Established-tier phone measurements, device-reported Garmin metrics (labeled "Garmin
 * estimate" in the UI), and read-only clinical context — every number is provenance-traceable.
 * No breathing/stage/apnea values exist anywhere in this model by design
 * (docs/MEASUREMENT_RELIABILITY.md).
 */
data class MorningReport(
    val sessionId: Long,
    val startedAt: Long,
    val endedAt: Long,
    val timeZone: String,
    val timeInBedSeconds: Long,
    val snoreSeconds: Long,
    val snoreSharePercent: Double,
    val snoreEventCount: Int,
    val snoreScore: Int,
    /**
     * The score's explainable decomposition (share points + intensity points, formula
     * [SnoreScore.FORMULA_VERSION]) — recomputed identically to the finalize-time measurement,
     * so the report can show why the score is what it is. Zero breakdown for a silent night.
     */
    val scoreBreakdown: SnoreScore.Result = SnoreScore.Result(0, 0.0, 0.0, 0.0),
    val intensityBreakdown: Map<String, Int>,
    val eventCountsByType: Map<String, Int>,
    val hourly: List<HourlyBucket>,
    val peakDbfs: Double?,
    val meanSnoreDbfs: Double?,
    /** All events (bounded), oldest first — the timeline data source. */
    val events: List<AcousticEventEntity>,
    /** eventId → clip reference for playback. */
    val clips: Map<Long, ClipRef>,
    val integrityNotes: List<String>,
    val modelVersion: String?,
    /** Garmin device-reported metrics for the session's calendar day (may be empty). */
    val garmin: List<GarminMetric> = emptyList(),
    /** Self-logged lifestyle factors for the session's calendar day (may be empty). */
    val dailyFactors: List<FactorEntry> = emptyList(),
    /** Parsed capture statistics (null for sessions recorded before observability existed). */
    val capture: CaptureStats? = null,
    /** Derived from capture stats — why a night might look incomplete. */
    val healthWarnings: List<String> = emptyList(),
    /**
     * The night's validity grade as the finalize-time NIGHT_VALIDITY row recorded it
     * (domain/validity.NightValidity) — read back from the row's notes, never re-graded at
     * report time, so the badge and the trend show the same stored verdict. Null for nights
     * recorded before the row existed.
     */
    val validity: com.sleepanalysis.domain.validity.NightValidity.Result? = null,
    /** Short user note added after the night (user context, never a measurement). */
    val morningNotes: String? = null,
    /**
     * The night grouped into episodes, loudest peak first (see [Episodes]) — the review
     * surface for "what were the loudest noises?" without scrolling 1,000+ fragments.
     */
    val loudestEpisodes: List<EventEpisode> = emptyList(),
    /**
     * OTHER_NOISE events hidden from this report for low confidence (< the configured threshold).
     * They stay in the database (labeling dataset, exports) — only the display filters them.
     */
    val lowConfidenceNoiseExcluded: Int = 0,
    /** When mic-live capture began (after a start delay); null for pre-v8 sessions. */
    val captureWindowStartMs: Long? = null,
    /** True when the share denominator is captured analysis time (false = time-in-bed fallback). */
    val shareUsesCapturedTime: Boolean = false,
    /**
     * The night's snoring as bursts and bouts (see [groupBouts]) at the ≤10 s gap — the
     * headline "worst stretch" numbers. Null without snore events.
     */
    val boutStats: BoutStats? = null,
    /** The same aggregation at the tighter ≤5 s gap (short-recovery chains split out). */
    val boutStats5s: BoutStats? = null,
    /** Quiet stretches ≥ [QUIET_GAP_MIN_MS] inside the capture window, chronological. */
    val quietGaps: List<QuietGap> = emptyList(),
    /** Garmin's own sleep window for this night, when the raw payload is retained. */
    val garminSleep: GarminSleepSummary? = null,
    /** How completely the night is linked to Garmin data (banner input). */
    val garminStatus: GarminLinkStatus = GarminLinkStatus.MISSING,
    /** The night's longest single snore event (null without snore events). */
    val longestSnore: LongSnoreEvent? = null,
    /**
     * Top retained clips, highest peak first then longest — the "hear the worst moments"
     * entry points. Subset of [clips] (same ClipRef instances).
     */
    val topClips: List<ClipRef> = emptyList(),
    /** How much of the night's snoring has audio behind it (banner input). */
    val clipCoverage: ClipCoverage? = null,
    /** The previous completed night's stored numbers, for the TL;DR comparison (version-gated). */
    val previousNight: PreviousNightSummary? = null,
    /** Vendor stage the longest snore bout fell in (null without a stage timeline). */
    val longestBoutStage: BoutStage? = null,
    /**
     * Snoring minutes per vendor stage (timeline present only), loudest-volume stage first —
     * the stage-level view of the night that the stage totals alone cannot give.
     */
    val snoreMinutesByStage: List<StageSnoreMinutes> = emptyList(),
    /**
     * The clip to play for the night's worst bout: the highest-peak clip-backed burst inside
     * the longest ≤10 s bout. Null when the bout has no clip-backed bursts (or no bouts).
     */
    val worstBoutClip: ClipRef? = null,
    /** Garmin stage totals in minutes, stage → minutes (empty without vendor stage rows). */
    val garminStageMinutes: Map<String, Long> = emptyMap(),
    /** Garmin's own sleep score promoted from the vendor rows (null when not imported). */
    val garminSleepScore: Double? = null,
    /**
     * Which importer wrote the stage timeline rows ("WEARABLE" / "GARMIN", see
     * ReportAssembler.STAGE_SOURCE_*); null without any stage rows.
     */
    val stageSource: String? = null,
    /** The chosen single-source stage timeline, chronological — the stage strip's segments. */
    val stageSpans: List<StageSpan> = emptyList(),
    /** First-vs-second-half snoring shape (null without capture evidence). */
    val nightShape: NightShapeSummary? = null,
)

object ReportAssembler {

    const val MAX_TIMELINE_EVENTS = 2_000

    /** How many clips the "hear the worst moments" section offers. */
    const val MAX_TOP_CLIPS = 8

    /** Garmin tail at/above which the TL;DR footnotes the uncaptured end of the night. */
    const val GARMIN_TAIL_TLDR_THRESHOLD_MS = 15 * 60_000L

    /**
     * OTHER_NOISE events below this confidence are display-filtered (report, counts, timeline,
     * episodes) — they sit at or under the ambient bed and are mostly mic-noise junk
     * (night Nov 5→6: 26 of 81 noise events). Kept in the DB for labeling/exports; SNORE
     * events are never filtered (score inputs must stay stable). The threshold is
     * user-configurable (UserPreferences.noiseDisplayMinConfidence — which reuses this
     * value as its default); 0 disables filtering.
     */
    const val DEFAULT_MIN_DISPLAYED_NOISE_CONFIDENCE = 0.5

    /**
     * Stage-row provenance values. "WEARABLE" must stay equal to
     * HealthConnectImportManager.STAGE_SOURCE (the Health Connect writer); "GARMIN" is the
     * Garmin import's value. Literals here keep the domain report decoupled from the manager
     * classes — the UI branches on [STAGE_SOURCE_WEARABLE] when labeling the stage section.
     */
    const val STAGE_SOURCE_WEARABLE = "WEARABLE"
    const val STAGE_SOURCE_GARMIN = "GARMIN"

    fun assemble(
        session: SleepSessionEntity,
        events: List<AcousticEventEntity>,
        clips: List<AudioClipEntity>,
        garmin: List<GarminMetric> = emptyList(),
        factors: List<FactorEntry> = emptyList(),
        capture: CaptureStats? = null,
        garminSleep: GarminSleepSummary? = null,
        previousNight: PreviousNightSummary? = null,
        garminStages: List<StageSpan> = emptyList(),
        noiseMinConfidence: Double = DEFAULT_MIN_DISPLAYED_NOISE_CONFIDENCE,
        /** Stored quiet gaps (schema v10) — replaces the report-time computation when present. */
        quietGapsOverride: List<QuietGap>? = null,
        /** The stored NIGHT_VALIDITY grade (parsed notes) — passed through verbatim. */
        validity: com.sleepanalysis.domain.validity.NightValidity.Result? = null,
    ): MorningReport? {
        val endedAt = session.endedAt ?: return null
        val timeInBedSeconds = ((endedAt - session.startedAt).coerceAtLeast(0)) / 1000

        // Display filter first: everything downstream (counts, share, hourly, episodes,
        // timeline) sees the same event set, so the report stays internally consistent.
        // A threshold of 0 disables the filter.
        val visibleEvents = if (noiseMinConfidence > 0.0) {
            events.filterNot {
                it.type == EventType.OTHER_NOISE && it.confidence < noiseMinConfidence
            }
        } else {
            events
        }
        val excludedNoise = events.size - visibleEvents.size

        // Label-aware snore set (SnoreMath) — computed from ALL events, exactly like the
        // finalize writer and the label-corrected rewrite (the low-confidence display filter
        // above is presentation-only: a SNORE-labeled event must count toward the aggregates
        // whether or not the display filter would hide its row, or the live recompute would
        // contradict the stored rows the trend reads — docs/NIGHT_REPORT.md §Score). A user
        // label re-weighs aggregates only: display (timeline, episodes, counts) still shows
        // every visible event with its detector type.
        // ONE shared math builder (plan T4a) — identical to finalize's measurement math, so
        // the report's live recompute always reproduces the stored rows (docs/NIGHT_REPORT.md
        // §Score). Input is ALL events: the low-confidence display filter above is
        // presentation-only.
        val math = snoreNightMath(session.startedAt, endedAt, session.status, capture, events)
        val snoreEvents = math.snoreEvents
        val snoreSeconds = math.snoreSeconds
        val capturedSeconds = math.capturedSeconds
        val sharePercent = math.sharePercent

        val tierCounts = snoreEvents.groupingBy { it.intensityTier }.eachCount()
        val tierSeconds = math.tierSeconds
        val score = math.score

        val integrityNotes = buildList {
            // First note: a resumed night was not continuously captured — the headline numbers
            // (time in bed, hourly buckets) span a night with a dead gap in the middle.
            if (session.resumedAfterInterruption) {
                add("Resumed after an interruption — overnight capture was not continuous.")
            }
            if (session.status != SessionStatus.COMPLETED) {
                add("Session status: ${session.status.lowercase()} — report covers only what was recorded.")
            }
            if (excludedNoise > 0) {
                // Domain-built note (integrityNotes are code strings, not resources) — pluralized.
                val noiseNoun = if (excludedNoise == 1) "event" else "events"
                add(
                    "$excludedNoise low-confidence noise $noiseNoun hidden (confidence < " +
                        "$noiseMinConfidence) — kept in the database for labeling and exports.",
                )
            }
            if (visibleEvents.size >= MAX_TIMELINE_EVENTS) {
                add("Timeline truncated to the first $MAX_TIMELINE_EVENTS events.")
            }
        }

        val healthWarnings = capture.healthWarnings(endedAt, timeInBedSeconds)
        val capturedSecondsAvailable = capture?.capturedAnalysisMs()?.takeIf { it > 0 } != null
        val captureWindowStartMs = capture?.captureStartMs

        // Join clips to events via event.clipId — the authoritative link written at capture time
        // (audio_clip.eventId is back-filled, but old rows may predate that). Built from the
        // VISIBLE events so every display surface (episodes, top clips, playback map) sees the
        // same filtered set the integrity note promises (quiet gaps intentionally do not).
        val clipById = clips.associateBy { it.id }
        val clipRefsById: Map<Long, ClipRef> = visibleEvents.mapNotNull { event ->
            val clip = event.clipId?.let { clipById[it] } ?: return@mapNotNull null
            event.id to ClipRef(
                eventId = event.id,
                filePath = clip.filePath,
                offsetMs = event.offsetMs,
                durationMs = clip.durationMs,
                intensityTier = event.intensityTier,
                eventType = event.type,
                peakDbfs = event.peakDbfs,
            )
        }.toMap()
        // Episode grouping uses the FULL visible event list (not the truncated timeline) so the
        // loudest-first section never hides an episode behind MAX_TIMELINE_EVENTS.
        val episodes = loudestEpisodes(groupEpisodes(visibleEvents, clipRefsById))
        val bouts = groupBouts(snoreEvents)
        val bouts5s = groupBouts(snoreEvents, gapMs = 5_000L)
        // Quiet gaps mean "nothing was DETECTED" — computed on the unfiltered event list so a
        // span containing detected (display-hidden) low-confidence noise is never presented as
        // silence. Measured inside the CAPTURE window — never tap-to-stop, or a start delay
        // would present itself as one giant quiet gap (docs/NIGHT_REPORT.md). The anchor
        // mirrors garminOverlapMs: the persisted capture start when present, session start
        // otherwise; the end is tap-to-stop.
        val captureStart = captureWindowStartMs ?: session.startedAt
        val gaps = quietGapsOverride ?: classifyQuietGaps(
            quietGaps(
                events,
                windowStartMs = captureStart,
                windowEndMs = endedAt,
            ),
            capture?.ambientBuckets.orEmpty(),
            clientSilencedSpans = capture?.clientSilencedSpans.orEmpty(),
        )

        // "Hear the worst moments": the longest single spell and the top retained clips
        // (highest peak first, then longest — the loudness reserve makes the loudest events
        // the most likely to carry audio).
        val longestSnore = snoreEvents.maxByOrNull { it.durationMs }?.let {
            LongSnoreEvent(it.startMs, it.durationMs, it.peakDbfs)
        }
        val topClips = clipRefsById.values
            .sortedWith(
                compareByDescending<ClipRef> { it.peakDbfs }
                    .thenByDescending { it.durationMs }
                    .thenBy { it.eventId },
            )
            .take(MAX_TOP_CLIPS)
        val clipBacked = snoreEvents.filter { it.clipId != null }
        val clipCoverage = if (snoreEvents.isEmpty()) null else ClipCoverage(
            snoreEventsWithClip = clipBacked.size,
            snoreEventCount = snoreEvents.size,
            coveredSeconds = com.sleepanalysis.domain.scoring.SnoreMath
                .unionDurationMs(clipBacked.map { it.startMs to it.endMs }) / 1000,
            totalSeconds = snoreSeconds,
        )
        val garminStatus = when {
            garminSleep != null -> GarminLinkStatus.LINKED
            garmin.isNotEmpty() -> GarminLinkStatus.METRICS_ONLY
            else -> GarminLinkStatus.MISSING
        }

        // One source per report (see singleSourceStages) — the timeline, the bout attribution
        // and the provenance label all describe the same chosen set.
        val stageTimeline = singleSourceStages(garminStages)
        val nightShape = nightShapeSummary(
            snoreEvents,
            captureStartMs = captureStart,
            captureEndMs = endedAt,
            hasCaptureEvidence = capture?.anyProcessedWindows() == true,
        )

        return MorningReport(
            sessionId = session.id,
            startedAt = session.startedAt,
            endedAt = endedAt,
            timeZone = session.timeZone,
            timeInBedSeconds = timeInBedSeconds,
            snoreSeconds = snoreSeconds,
            snoreSharePercent = sharePercent,
            snoreEventCount = snoreEvents.size,
            snoreScore = score.score,
            scoreBreakdown = score,
            intensityBreakdown = tierCounts,
            eventCountsByType = visibleEvents.groupingBy { it.type }.eachCount(),
            hourly = hourlyBuckets(session, snoreEvents, captureStart, endedAt),
            peakDbfs = snoreEvents.maxOfOrNull { it.peakDbfs },
            meanSnoreDbfs = snoreEvents.map { it.meanDbfs }.takeIf { it.isNotEmpty() }?.average(),
            events = visibleEvents.take(MAX_TIMELINE_EVENTS),
            clips = visibleEvents.take(MAX_TIMELINE_EVENTS)
                .mapNotNull { event -> clipRefsById[event.id]?.let { event.id to it } }
                .toMap(),
            integrityNotes = integrityNotes,
            modelVersion = snoreEvents.firstOrNull()?.modelVersion,
            garmin = garmin,
            dailyFactors = factors,
            capture = capture,
            healthWarnings = healthWarnings,
            validity = validity,
            morningNotes = session.morningNotes,
            loudestEpisodes = episodes,
            lowConfidenceNoiseExcluded = excludedNoise,
            captureWindowStartMs = captureWindowStartMs,
            shareUsesCapturedTime = capturedSecondsAvailable,
            boutStats = boutStats(bouts),
            boutStats5s = boutStats(bouts5s),
            quietGaps = gaps,
            garminSleep = garminSleep,
            garminStatus = garminStatus,
            longestSnore = longestSnore,
            topClips = topClips,
            clipCoverage = clipCoverage,
            previousNight = previousNight,
            longestBoutStage = bouts.maxByOrNull { it.endMs - it.startMs }
                ?.let { longest -> stageForSpan(longest.startMs, longest.endMs, stageTimeline) },
            snoreMinutesByStage = snoreMinutesPerStage(snoreEvents, stageTimeline),
            worstBoutClip = worstBoutClip(bouts, clipRefsById),
            garminStageMinutes = garminStageMinutes(garmin),
            garminSleepScore = garminSleepScore(garmin),
            stageSource = stageSource(stageTimeline),
            stageSpans = stageTimeline,
            nightShape = nightShape,
        )
    }

    /**
     * The vendor stage covering the largest fraction of [spanStartMs, spanEndMs] — the
     * "which stage did the worst stretch fall in" answer. Overlap-aware across stage
     * boundaries (a bout straddling REM→LIGHT reports the majority stage); no timeline or
     * no overlap → null, never a guess.
     */
    fun stageForSpan(
        spanStartMs: Long,
        spanEndMs: Long,
        stages: List<StageSpan>,
    ): BoutStage? {
        if (spanEndMs <= spanStartMs || stages.isEmpty()) return null
        val spanMs = (spanEndMs - spanStartMs).coerceAtLeast(1)
        val overlaps = stages.groupingBy { it.stage }
            .fold(0L) { acc, span ->
                acc + (minOf(spanEndMs, span.endMs) - maxOf(spanStartMs, span.startMs)).coerceAtLeast(0)
            }
        val best = overlaps.maxByOrNull { it.value } ?: return null
        if (best.value <= 0) return null
        return BoutStage(best.key, best.value.toDouble() / spanMs)
    }

    /**
     * One stage source per report: the per-source replaces ([STAGE_SOURCE_WEARABLE] via the
     * Health Connect import, [STAGE_SOURCE_GARMIN] via the Garmin import) can leave BOTH
     * timelines coexisting for one session, and summing overlaps across both double-counts
     * every stage minute and mislabels provenance. WEARABLE wins when present — the fresher,
     * span-labeled import — else the whole (Garmin or legacy null-source) set passes through.
     */
    internal fun singleSourceStages(stages: List<StageSpan>): List<StageSpan> =
        if (stages.any { it.source == STAGE_SOURCE_WEARABLE }) {
            stages.filter { it.source == STAGE_SOURCE_WEARABLE }
        } else {
            stages
        }

    /**
     * Provenance of the stage timeline rows: "WEARABLE" when any row came from the Health
     * Connect import, "GARMIN" when only Garmin-written rows exist (legacy rows predate the
     * source column — they were all Garmin's), null without any stage rows. The report's
     * stage section is labeled with this instead of assuming Garmin.
     */
    fun stageSource(stages: List<StageSpan>): String? = when {
        stages.any { it.source == STAGE_SOURCE_WEARABLE } -> STAGE_SOURCE_WEARABLE
        stages.isNotEmpty() -> STAGE_SOURCE_GARMIN
        else -> null
    }

    /**
     * Derives human-readable health warnings from capture statistics. Never mentions clinical
     * concepts. The gap check compares processed windows against the CAPTURE window —
     * capture_started_at when persisted (delay-aware), tap-to-stop time in bed otherwise.
     */
    private fun CaptureStats?.healthWarnings(endedAtMs: Long, timeInBedSeconds: Long): List<String> {
        val self = this ?: return listOf("Capture statistics unavailable for this session (recorded before health tracking or stats write failed).")
        return buildList {
            val processed = self.windowsProcessed
            val skipped = self.windowsSkipped ?: 0L
            // Accounted = processed + skipped: each captured hop increments exactly one
            // counter (capture_stats schema v5), so thermal throttling reduces analysis
            // coverage — reported separately below — without reading as a capture gap.
            val accounted = processed?.plus(skipped)
            val windowSeconds = self.captureStartMs
                ?.takeIf { endedAtMs > it }
                ?.let { (endedAtMs - it) / 1000 }
                ?: timeInBedSeconds
            when {
                // Recovered/interrupted sessions finalize without engine stats: unknown ≠ failed.
                processed == null -> { /* stats unknown — no capture-quality warnings */ }
                processed == 0L && skipped == 0L && windowSeconds > 30 -> {
                    add("No analysis windows were processed — capture likely failed for most of the session.")
                }
                else -> {
                    val expected = windowSeconds * 2 // 0.5 s hop
                    if (expected > 0 && accounted != null && accounted < expected * 0.9) {
                        add("Capture gaps suspected: $accounted of ~$expected expected capture windows accounted for.")
                    }
                }
            }
            (self.thermalThrottleEvents ?: 0).takeIf { it > 0 }?.let {
                val skippedHops = self.skippedHopSpans.sumOf { span -> span.hops }
                // Domain-built warning (health warnings are code strings, not resources) — pluralized.
                val times = if (it == 1) "time" else "times"
                if (skippedHops > 0) {
                    add(
                        "Thermal throttling engaged $it $times — $skippedHops analysis hops " +
                            "skipped; per-hour detection coverage was reduced."
                    )
                } else {
                    add("Thermal throttling engaged $it $times — recording continued with slower analysis.")
                }
            }
        }
    }

    /**
     * Hourly snoring buckets over the CAPTURE window, keyed by WALL-CLOCK local hour in the
     * session's timezone — bucket by event startMs local hour, labeled "02:00" in the UI.
     * (Previously offset-from-session-start hours, which drift with a start delay and read as
     * a shifted night.) Each bucket carries its captured-minutes coverage — the hour's
     * intersection with the capture window — and a [HourlyBucket.partial] flag: the first/last
     * hour is usually clipped by the window. Still union-unaware ON PURPOSE (reading: raw
     * per-hour volume): each event's FULL duration adds to the bucket of its start hour, so a
     * straddling burst lands in one bucket only, and overlapping events sum instead of merging
     * (see SnoreMath.unionDurationMs for the union math used everywhere else).
     */
    internal fun hourlyBuckets(
        session: SleepSessionEntity,
        snoreEvents: List<AcousticEventEntity>,
        captureStartMs: Long,
        captureEndMs: Long,
    ): List<HourlyBucket> {
        if (captureEndMs <= captureStartMs) return emptyList()
        val zone = runCatching { java.time.ZoneId.of(session.timeZone) }
            .getOrDefault(java.time.ZoneId.systemDefault())

        // Epoch ms of the wall-clock hour containing [ms], in the session's zone. The
        // resolution runs on the EPOCH timeline: in a DST fall-back the local hour repeats
        // (Zurich 2026-10-25: 02:00 CEST, then 02:00 CET), and a plain
        // atZone→truncate→atZone round-trip snaps the second occurrence to the first — one
        // epoch hour before the hour actually containing [ms]. [ZoneRules.getValidOffsets]
        // yields every resolution of the local hour; the correct boundary is the latest one
        // still ≤ [ms] (the instant's own offset always qualifies — the fallback is
        // unreachable for real instants).
        fun floorHour(ms: Long): Long {
            val localHour = java.time.Instant.ofEpochMilli(ms).atZone(zone)
                .toLocalDateTime().truncatedTo(java.time.temporal.ChronoUnit.HOURS)
            return zone.rules.getValidOffsets(localHour)
                .map { localHour.toInstant(it).toEpochMilli() }
                .filter { it <= ms }
                .maxOrNull()
                ?: localHour.atZone(zone).toInstant().toEpochMilli()
        }

        data class Acc(var seconds: Long = 0, var maxTier: String? = null)

        // One bucket per local hour the capture window covers. The hour step stays on the
        // instant timeline: for HOURS, ZonedDateTime.plusHours is a fixed 3 600 000 ms instant
        // addition with offset re-resolution — which is exactly what makes a DST fall-back's
        // repeated local hour appear as two consecutive epoch buckets (both labeled "02:00"
        // in the UI), and keeps a spring-forward gap-hour from inventing an hour of wall time.
        val hourStarts = buildList {
            var cursor = floorHour(captureStartMs)
            while (cursor < captureEndMs) {
                add(cursor)
                cursor = java.time.Instant.ofEpochMilli(cursor).atZone(zone)
                    .plusHours(1).toInstant().toEpochMilli()
            }
        }
        if (hourStarts.isEmpty()) return emptyList()
        val accs = hourStarts.associateWith { Acc() }
        for (event in snoreEvents) {
            val acc = accs[floorHour(event.startMs)] ?: continue // event outside the window's hours
            acc.seconds += event.durationMs / 1000
            val current = acc.maxTier
            if (current == null || tierRank(event.intensityTier) > tierRank(current)) {
                acc.maxTier = event.intensityTier
            }
        }
        return hourStarts.mapIndexed { i, hourStart ->
            val hourEndMs = hourStarts.getOrNull(i + 1)
                ?: java.time.Instant.ofEpochMilli(hourStart).atZone(zone)
                    .plusHours(1).toInstant().toEpochMilli()
            val capturedMs = (minOf(hourEndMs, captureEndMs) - maxOf(hourStart, captureStartMs))
                .coerceAtLeast(0)
            HourlyBucket(
                hourStartMs = hourStart,
                snoreSeconds = accs.getValue(hourStart).seconds,
                maxTier = accs.getValue(hourStart).maxTier,
                capturedMinutes = capturedMs / 60_000,
                partial = capturedMs < hourEndMs - hourStart,
            )
        }
    }

    /**
     * The capture window's first-vs-second-half snoring shape (see [NightShapeSummary]): the
     * label-aware snore spans are clipped to each half and unioned (SnoreMath), the event count
     * is the number with a positive clipped overlap in that half, and the rate is snoring
     * minutes per captured hour. Null without capture evidence.
     */
    internal fun nightShapeSummary(
        snoreEvents: List<AcousticEventEntity>,
        captureStartMs: Long,
        captureEndMs: Long,
        hasCaptureEvidence: Boolean,
    ): NightShapeSummary? {
        if (!hasCaptureEvidence || captureEndMs <= captureStartMs) return null
        val midpointMs = captureStartMs + (captureEndMs - captureStartMs) / 2

        fun half(startMs: Long, endMs: Long): Triple<Long, Int, Double> {
            val clipped = snoreEvents.mapNotNull { event ->
                val s = maxOf(event.startMs, startMs)
                val e = minOf(event.endMs, endMs)
                if (e > s) s to e else null
            }
            val seconds = com.sleepanalysis.domain.scoring.SnoreMath.unionDurationMs(clipped) / 1000
            val hours = (endMs - startMs) / 3_600_000.0
            return Triple(seconds, clipped.size, if (hours > 0) (seconds / 60.0) / hours else 0.0)
        }

        val (firstSeconds, firstCount, firstRate) = half(captureStartMs, midpointMs)
        val (secondSeconds, secondCount, secondRate) = half(midpointMs, captureEndMs)
        return NightShapeSummary(
            captureStartMs = captureStartMs,
            captureEndMs = captureEndMs,
            midpointMs = midpointMs,
            firstHalfSnoreSeconds = firstSeconds,
            firstHalfEventCount = firstCount,
            firstHalfRatePerHour = firstRate,
            secondHalfSnoreSeconds = secondSeconds,
            secondHalfEventCount = secondCount,
            secondHalfRatePerHour = secondRate,
        )
    }

    /**
     * Union snoring minutes inside each stage span of [stages] (bursts overlap-counted once
     * via SnoreMath; a burst straddling two stages contributes to both proportionally to its
     * overlap, so the per-stage sums can slightly exceed the night's union when timelines
     * switch mid-burst). Minutes are floored to whole minutes; stages below one full minute of
 * snoring are dropped after rounding. Sorted by minutes, loudest first.
     * [StageSnoreMinutes.stageMinutes] carries each stage's total span length for context.
     */
    fun snoreMinutesPerStage(
        snoreEvents: List<AcousticEventEntity>,
        stages: List<StageSpan>,
    ): List<StageSnoreMinutes> {
        if (stages.isEmpty() || snoreEvents.isEmpty()) return emptyList()
        val perStage = stages.groupBy { it.stage }.map { (stage, spans) ->
            val clipped = buildList {
                for (span in spans) {
                    for (e in snoreEvents) {
                        val s = maxOf(e.startMs, span.startMs)
                        val e2 = minOf(e.endMs, span.endMs)
                        if (e2 > s) add(s to e2)
                    }
                }
            }
            val stageMs = spans.sumOf { (it.endMs - it.startMs).coerceAtLeast(0) }
            Triple(stage, com.sleepanalysis.domain.scoring.SnoreMath.unionDurationMs(clipped), stageMs)
        }
        return perStage
            .map { StageSnoreMinutes(it.first, it.second / 60_000, it.third / 60_000) }
            .filter { it.snoreMinutes > 0 } // sub-minute stages dropped after rounding
            .sortedByDescending { it.snoreMinutes }
    }

    /**
     * Garmin stage totals (minutes) from the device-reported vendor rows — the compact
     * "Deep 97m · REM 64m · …" line next to the snoring minutes. Pure; unknown stage keys
     * are ignored.
     */
    fun garminStageMinutes(garmin: List<GarminMetric>): Map<String, Long> {
        val stageKeys = mapOf(
            "VENDOR_DEEP_SLEEP" to "Deep",
            "VENDOR_LIGHT_SLEEP" to "Light",
            "VENDOR_REM_SLEEP" to "REM",
            "VENDOR_AWAKE_SLEEP" to "Awake",
        )
        return garmin
            .filter { stageKeys.containsKey(it.measurementType) }
            .associate { stageKeys.getValue(it.measurementType) to (it.value / 60).toLong() }
    }

    /** The vendor headline sleep score from the metric rows; null when not imported. */
    fun garminSleepScore(garmin: List<GarminMetric>): Double? =
        garmin.firstOrNull { it.measurementType == "VENDOR_SLEEP_SCORE" }?.value

    /**
     * The clip to play for the night's worst (longest ≤10 s) bout: the highest-peak
     * clip-backed burst inside its span — "hear the worst bout" in one tap. Null when the
     * bout has no clip-backed bursts.
     */
    fun worstBoutClip(
        bouts: List<SnoreBout>,
        clipsById: Map<Long, ClipRef>,
    ): ClipRef? {
        val longest = bouts.maxByOrNull { it.endMs - it.startMs } ?: return null
        return longest.bursts
            .sortedByDescending { it.peakDbfs }
            .firstNotNullOfOrNull { clipsById[it.id] }
    }

    /**
     * Overlap between the Garmin sleep window and the session's capture window, clamped at 0
     * (a disjoint window — the "wrong night's data" signal — overlaps by exactly 0).
     */
    fun garminOverlapMs(
        captureStartMs: Long,
        captureEndMs: Long,
        sleepStartMs: Long,
        sleepEndMs: Long,
    ): Long =
        (minOf(captureEndMs, sleepEndMs) - maxOf(captureStartMs, sleepStartMs)).coerceAtLeast(0)

    /**
     * Garmin's sleep continues past the capture window's end by this much — the "watch shows
     * sleep until …" tail. Clamped at 0 like [garminOverlapMs]; 0 = capture ends last.
     */
    fun garminTailMs(captureEndMs: Long, sleepEndMs: Long): Long =
        (sleepEndMs - captureEndMs).coerceAtLeast(0)

    /** Audio capture started this much after Garmin's sleep onset — the pre-capture head. */
    fun garminHeadMs(captureStartMs: Long, sleepStartMs: Long): Long =
        (captureStartMs - sleepStartMs).coerceAtLeast(0)

    /**
     * Spectral gate-rejection share — the desktop analysis formula mirrored exactly:
     * `spectral_skipped / (windows_processed + level_gate_skipped)`, i.e. of every window the
     * engine considered (analyzed ones plus those the cheaper relative-level gate rejected
     * before any spectral compute), the share that never reached the spectral features.
     * Null when the denominator is 0 — omitted, never a fabricated 0%.
     */
    fun gateRejectionPercent(capture: CaptureStats): Double? {
        val denominator = (capture.windowsProcessed ?: 0L) + (capture.levelGateSkipped ?: 0)
        if (denominator <= 0L) return null
        return (capture.spectralSkipped ?: 0L) * 100.0 / denominator
    }

    /**
     * Coverage-normalized snore share for the TL;DR (docs/NIGHT_REPORT.md §Garmin): snoring
     * time over the part of Garmin's sleep window the capture actually covers — the honest
     * ratio when capture started late (dogfood 2026-11-18→19: capture from 01:02, Garmin's
     * sleep from 22:14). Display-only: the stored snoreSharePercent keeps its finalize-time
     * denominator, so this is never stored or compared. Null when there is no meaningful
     * ratio: no overlap at all, or a ratio above 100% (Garmin's overlap is smaller than the
     * snoring's own span) — omitted rather than clamped to a fabricated 100%.
     */
    fun garminNormalizedSharePercent(snoreSeconds: Long, overlapWithCaptureMs: Long): Double? {
        if (overlapWithCaptureMs <= 0) return null
        val share = snoreSeconds * 100.0 / (overlapWithCaptureMs / 1000.0)
        return share.takeIf { it <= 100.0 }
    }

    private fun tierRank(tier: String): Int = when (tier) {
        SnoreScore.IntensityTiers.EPIC -> 4
        SnoreScore.IntensityTiers.LOUD -> 3
        SnoreScore.IntensityTiers.LIGHT -> 2
        else -> 1
    }
}


/**
 * ONE copy of the night's snore aggregates (plan T4a): the label-aware event set
 * ([com.sleepanalysis.domain.scoring.SnoreMath.eventsCountingAsSnore]), the union snore
 * seconds, the captured-analysis denominator (fallback: time in bed), the share percent,
 * the per-tier unions and the score — shared verbatim by finalizeSession,
 * reportSnapshotHeadline, labelCorrectedSnoreEstimates and [ReportAssembler.assemble].
 * Denominators are pinned by ReportSnapshotRefreshTest / ReportAssemblerTest; do not tune
 * them here.
 *
 * [capturedAnalysisSecondsOverride] lets a caller holding live engine stats (finalize,
 * mid-session) supply the fresher denominator — else it is derived from [capture].
 * [hasCaptureEvidenceOverride] likewise (finalize reads the engine's windowsProcessed
 * before the stats are stored).
 */
internal data class SnoreNightMath(
    val snoreEvents: List<com.sleepanalysis.data.db.entity.AcousticEventEntity>,
    val snoreSeconds: Long,
    val capturedSeconds: Long,
    val sharePercent: Double,
    val tierSeconds: Map<String, Long>,
    val score: com.sleepanalysis.domain.scoring.SnoreScore.Result,
    val hasCaptureEvidence: Boolean,
    val recoveredWithNoEvents: Boolean,
)

internal fun snoreNightMath(
    startedAt: Long,
    endedAt: Long?,
    status: String,
    capture: com.sleepanalysis.domain.report.CaptureStats?,
    events: List<com.sleepanalysis.data.db.entity.AcousticEventEntity>,
    capturedAnalysisSecondsOverride: Long? = null,
    hasCaptureEvidenceOverride: Boolean? = null,
): SnoreNightMath {
    val snoreEvents = com.sleepanalysis.domain.scoring.SnoreMath.eventsCountingAsSnore(events)
    val timeInBedSeconds = if (endedAt == null) 0 else ((endedAt - startedAt).coerceAtLeast(0)) / 1000
    val capturedSeconds = (
        capturedAnalysisSecondsOverride ?: capture?.capturedAnalysisMs()?.div(1000)
        )?.takeIf { it > 0 } ?: timeInBedSeconds
    // Union, not sum — overlapping merged-window events must count their audio once
    // (docs/DATA_MODEL.md §5.1; com.sleepanalysis.domain.scoring.SnoreMath).
    val snoreSeconds = com.sleepanalysis.domain.scoring.SnoreMath
        .unionDurationMs(snoreEvents.map { it.startMs to it.endMs }) / 1000
    val sharePercent = if (capturedSeconds > 0) snoreSeconds * 100.0 / capturedSeconds else 0.0
    // Score weights intensity by per-tier snoring TIME (the per-tier unions partition
    // snoreSeconds) — docs/NIGHT_REPORT.md §Score.
    val tierSeconds: Map<String, Long> = snoreEvents.groupBy { it.intensityTier }
        .mapValues { (_, tierEvents) ->
            com.sleepanalysis.domain.scoring.SnoreMath
                .unionDurationMs(tierEvents.map { it.startMs to it.endMs })
        }
    val score = SnoreScore.compute(snoreSeconds, capturedSeconds, tierSeconds)
    // P2-7: a night with no processed windows measured nothing — no share/score anywhere.
    return SnoreNightMath(
        snoreEvents = snoreEvents,
        snoreSeconds = snoreSeconds,
        capturedSeconds = capturedSeconds,
        sharePercent = sharePercent,
        tierSeconds = tierSeconds,
        score = score,
        hasCaptureEvidence = hasCaptureEvidenceOverride ?: (capture?.anyProcessedWindows() == true),
        recoveredWithNoEvents = status == SessionStatus.RECOVERED && events.isEmpty(),
    )
}
