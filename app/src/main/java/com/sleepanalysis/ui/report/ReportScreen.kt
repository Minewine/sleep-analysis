package com.sleepanalysis.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sleepanalysis.R
import com.sleepanalysis.data.db.entity.EventType
import com.sleepanalysis.ui.components.Formatting
import com.sleepanalysis.ui.components.LabelValueRow
import com.sleepanalysis.ui.components.formatDateTime
import com.sleepanalysis.ui.components.formatDuration

/**
 * Morning report (docs/MVP_SCOPE.md F6): the central UX. Every value shown is an
 * algorithmic estimate with provenance in the database; the disclaimer card is mandatory
 * (docs/PRIVACY_AND_REGULATORY.md §5.2).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(
    onBack: () -> Unit,
    onOpenSessionLog: () -> Unit = {},
    onLabelClips: () -> Unit = {},
    viewModel: ReportViewModel = hiltViewModel(),
) {
    val report by viewModel.report.collectAsStateWithLifecycle()
    val playingEventId by viewModel.playingEventId.collectAsStateWithLifecycle()
    val garminImportState by viewModel.garminImportState.collectAsStateWithLifecycle()
    val refreshState by viewModel.refreshState.collectAsStateWithLifecycle()
    val clipQuality by viewModel.clipQuality.collectAsStateWithLifecycle()
    var selectedEventId by remember { mutableStateOf<Long?>(null) }
    // The long event list (last 200) stays collapsed by default — rememberSaveable keeps it
    // open across process death and navigation.
    var showAllEvents by rememberSaveable { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.report_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = {
                // Bulk labeling for the night's clips (docs/EVAL_RUNBOOK.md step 1).
                TextButton(onClick = onLabelClips) {
                    Text(stringResource(R.string.labeling_open))
                }
                report?.let { r ->
                    IconButton(onClick = {
                        viewModel.buildShareText()?.let { text ->
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(android.content.Intent.createChooser(send, null))
                        }
                    }) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = stringResource(R.string.action_share),
                        )
                    }
                }
            },
        )
    }) { padding ->
        val r = report
        if (r == null) {
            Column(Modifier.padding(padding).padding(24.dp)) {
                Text(stringResource(R.string.home_no_sessions))
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text(formatDateTime(r.startedAt), style = MaterialTheme.typography.titleMedium)
                    Text(
                        formatDuration(r.timeInBedSeconds * 1000) + " · " +
                            r.timeZone.substringAfterLast('/'),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { TldrCard(report = r) }
            item {
                RefreshReportCard(
                    refresh = refreshState,
                    garminStatus = r.garminStatus,
                    hasStageTimeline = r.stageSource != null,
                    garminStageMinutes = r.garminStageMinutes,
                    importRunning = garminImportState
                        is com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.Importing,
                    onRefresh = viewModel::refreshMorningReport,
                )
            }
            item { QualityBannersCard(report = r, clipQuality = clipQuality) }
            item { DisclaimerCard() }
            item {
                val gapTotals = com.sleepanalysis.domain.report.QuietStretchTotals.of(r.quietGaps)
                SessionHealthCard(
                    timeInBedSeconds = r.timeInBedSeconds,
                    capture = r.capture,
                    warnings = r.healthWarnings,
                    detectorVersion = r.modelVersion,
                    shareUsesCapturedTime = r.shareUsesCapturedTime,
                    captureWindowStartMs = r.captureWindowStartMs,
                    captureWindowEndMs = r.endedAt,
                    startedAt = r.startedAt,
                    timeZone = r.timeZone,
                    quietLongestMs = gapTotals.quietLongestMs,
                    quietLongestStartMs = gapTotals.quietLongestStartMs,
                    onViewLog = onOpenSessionLog,
                )
            }
            item { HeadlineGrid(r = r) }
            if (r.topClips.isNotEmpty()) {
                item {
                    TopClipsCard(
                        clips = r.topClips,
                        startedAt = r.startedAt,
                        worstBoutClip = r.worstBoutClip,
                        playingEventId = playingEventId,
                        onPlay = viewModel::playClip,
                        onStop = viewModel::stopPlayback,
                        onSelect = { selectedEventId = it },
                        labelFor = { id -> r.events.firstOrNull { it.id == id }?.userLabel },
                        onLabel = { id, label ->
                            val current = r.events.firstOrNull { it.id == id }?.userLabel
                            viewModel.labelEvent(id, if (current == label.name) null else label)
                        },
                    )
                }
            }
            item {
                MorningNotesCard(
                    saved = r.morningNotes,
                    factors = morningFactorsUiState(r.dailyFactors),
                    onSaveFactors = viewModel::saveMorningFactors,
                    onSave = viewModel::saveMorningNotes,
                )
            }

            item {
                Text(stringResource(R.string.report_intensity_breakdown), style = MaterialTheme.typography.titleSmall)
                // FlowRow: a plain Row pushed "LOUD: 0" off the right edge as one-letter-per-line
                // columns (2026-11-28 device review).
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        "QUIET", "LIGHT", "LOUD", "EPIC",
                    ).forEach { tier ->
                        AssistChip(
                            onClick = {},
                            label = { Text("$tier: ${r.intensityBreakdown[tier] ?: 0}") },
                        )
                    }
                }
            }

            item { NightStructureCard(report = r) }

            item {
                Column {
                    Text(stringResource(R.string.report_loudest_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.report_loudest_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (r.loudestEpisodes.isEmpty()) {
                        Text(
                            stringResource(R.string.report_no_events),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        r.loudestEpisodes.forEach { ep ->
                            val head = ep.events.first()
                            LoudEpisodeRow(
                                episode = ep,
                                playing = ep.clip?.eventId != null && ep.clip.eventId == playingEventId,
                                onPlay = { ep.clip?.let(viewModel::playClip) },
                                onStop = viewModel::stopPlayback,
                                onSelect = {
                                    // Expand in place; tapping the open episode collapses it.
                                    selectedEventId = if (selectedEventId == head.id) null else head.id
                                },
                            )
                            if (selectedEventId == head.id) {
                                // The row's own detail/labeling card — directly beneath the row
                                // so it is never rendered off-screen.
                                val selected = r.events.firstOrNull { it.id == head.id } ?: head
                                SelectedEventCard(
                                    selected = selected,
                                    playing = selected.id == playingEventId,
                                    hasClip = r.clips.containsKey(selected.id),
                                    onPlay = { sel -> r.clips[sel.id]?.let(viewModel::playClip) },
                                    onStop = viewModel::stopPlayback,
                                    onLabel = { label ->
                                        viewModel.labelEvent(
                                            selected.id,
                                            if (selected.userLabel == label.name) null else label,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(stringResource(R.string.report_timeline), style = MaterialTheme.typography.titleSmall)
                NightTimeline(
                    events = r.events,
                    durationMs = r.endedAt - r.startedAt,
                    selectedEventId = selectedEventId,
                    onSelect = { selectedEventId = it.id },
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.report_hourly), style = MaterialTheme.typography.titleSmall)
                HourlyBars(hourly = r.hourly, timeZone = r.timeZone)
                // First-vs-second-half trend (capture-window halves at the midpoint): how the
                // night's snoring built up. Omitted without capture evidence.
                r.nightShape?.let { shape ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.report_shape_halves,
                            String.format(java.util.Locale.US, "%.1f min", shape.firstHalfSnoreSeconds / 60.0),
                            String.format(java.util.Locale.US, "%.1f", shape.firstHalfRatePerHour),
                            String.format(java.util.Locale.US, "%.1f min", shape.secondHalfSnoreSeconds / 60.0),
                            String.format(java.util.Locale.US, "%.1f", shape.secondHalfRatePerHour),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            r.integrityNotes.forEach { note ->
                item {
                    Text(
                        note,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            item {
                val selected = r.events.firstOrNull { it.id == selectedEventId }
                // Episode selections expand inline under their row; this card is the detail
                // surface for TIMELINE selections only — never both at once.
                val shownInEpisode = selected != null &&
                    r.loudestEpisodes.any { it.events.first().id == selected.id }
                if (selected != null && !shownInEpisode) SelectedEventCard(
                    selected = selected,
                    playing = selected != null && selected.id == playingEventId,
                    hasClip = selected != null && r.clips.containsKey(selected.id),
                    onPlay = { sel ->
                        r.clips[sel.id]?.let { viewModel.playClip(it) }
                    },
                    onStop = viewModel::stopPlayback,
                    onLabel = { label ->
                        selected?.let { sel ->
                            viewModel.labelEvent(sel.id, if (sel.userLabel == label.name) null else label)
                        }
                    },
                )
            }

            item {
                Text(stringResource(R.string.report_events_title), style = MaterialTheme.typography.titleSmall)
                if (r.events.isEmpty()) {
                    Text(stringResource(R.string.report_no_events), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        stringResource(R.string.report_tap_event),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // The full list (last 200, newest first) sits behind an expander so the
                    // card order stays scannable — collapsed by default.
                    TextButton(
                        onClick = { showAllEvents = !showAllEvents },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        Text(
                            stringResource(
                                if (showAllEvents) R.string.report_show_less
                                else R.string.report_events_show_all,
                                r.events.takeLast(200).size,
                            ),
                        )
                    }
                }
            }
            if (showAllEvents) {
                val events = r.events.takeLast(200).reversed()
                items(events.size) { index ->
                    val event = events[index]
                    EventRow(
                        event = event,
                        selected = event.id == selectedEventId,
                        onClick = { selectedEventId = event.id },
                    )
                }
            }

            item {
                GarminCard(
                    metrics = r.garmin,
                    snoreSeconds = r.snoreSeconds,
                    sleep = r.garminSleep,
                    garminStageMinutes = r.garminStageMinutes,
                    hasStageTimeline = r.longestBoutStage != null || r.snoreMinutesByStage.isNotEmpty(),
                    garminSleepScore = r.garminSleepScore,
                    captureWindowStartMs = r.captureWindowStartMs ?: r.startedAt,
                    captureWindowEndMs = r.endedAt,
                    timeZone = r.timeZone,
                    importState = garminImportState,
                    onImport = viewModel::importGarminForThisNight,
                )
            }

            // The stage timeline section, provenance-labeled (Health Connect or Garmin) —
            // independent of the Garmin card's link status (renders empty when no timeline).
            item {
                StageTimelineCard(
                    longestBoutStage = r.longestBoutStage,
                    snoreMinutesByStage = r.snoreMinutesByStage,
                    stageSource = r.stageSource,
                    stageSpans = r.stageSpans,
                )
            }

            if (r.dailyFactors.isNotEmpty()) {
                item { DailyFactorsCard(factors = r.dailyFactors) }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

/**
 * The 10-second night: how much snoring, how bad at its worst, and how it compares to the
 * previous night. The comparison is version-gated — a detector change hides the time delta,
 * a score-formula change hides the score delta (docs/NIGHT_REPORT.md §TLDR).
 */
@Composable
private fun TldrCard(report: com.sleepanalysis.domain.report.MorningReport) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.report_tldr_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            ValidityBadge(validity = report.validity)
            val captureStart = report.captureWindowStartMs ?: report.startedAt
            val captured = (report.endedAt - captureStart).coerceAtLeast(0)
            val shareText = String.format(java.util.Locale.US, "%.0f%%", report.snoreSharePercent)
            Text(
                stringResource(
                    R.string.report_tldr_snored,
                    formatDuration(report.snoreSeconds * 1000),
                    shareText,
                    formatDuration(captured),
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            // Coverage-normalized Garmin share (LINKED nights with a real overlap only — no
            // fake 100% when the windows don't overlap): snoring as a share of the part of
            // Garmin's sleep window the capture actually covers, honest when capture started
            // late. The stored share above must keep its finalize-time denominator.
            if (report.garminStatus == com.sleepanalysis.domain.report.GarminLinkStatus.LINKED) {
                report.garminSleep?.let { sleep ->
                    com.sleepanalysis.domain.report.ReportAssembler
                        .garminNormalizedSharePercent(report.snoreSeconds, sleep.overlapWithCaptureMs)
                        ?.let { normalized ->
                            Text(
                                stringResource(
                                    R.string.report_tldr_garmin_normalized,
                                    String.format(java.util.Locale.US, "%.1f", normalized),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                }
            }
            report.boutStats?.let {
                Text(
                    stringResource(
                        R.string.report_tldr_worst,
                        formatDuration(it.longestBoutMs),
                        Formatting.time(it.longestBoutStartMs),
                        Formatting.time(it.longestBoutEndMs),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            // Garmin tail footnote: when the watch shows sleep continuing past capture end (at
            // least 15 min), say so — that stretch of the night has no audio behind it.
            val garminTailMs = report.garminSleep?.tailMs ?: 0
            if (garminTailMs >= com.sleepanalysis.domain.report.ReportAssembler.GARMIN_TAIL_TLDR_THRESHOLD_MS) {
                Text(
                    stringResource(
                        R.string.report_garmin_tail,
                        // Session zone: the hourly bars above are session-zone too — one
                        // screen, one clock.
                        Formatting.time(report.garminSleep!!.sleepEndMs, report.timeZone),
                        formatDuration(garminTailMs),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Only verifiable quiet counts as "quiet stretches" (P2-5); hours the mic never
            // heard get their own line, so an unheard night never reads as a quiet one.
            val gapTotals = com.sleepanalysis.domain.report.QuietStretchTotals.of(report.quietGaps)
            if (gapTotals.quietCount > 0) {
                Text(
                    stringResource(
                        R.string.report_tldr_quiet,
                        gapTotals.quietCount,
                        formatDuration(gapTotals.quietTotalMs),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (gapTotals.uncapturedCount > 0) {
                Text(
                    stringResource(
                        R.string.report_tldr_not_captured,
                        gapTotals.uncapturedCount,
                        formatDuration(gapTotals.uncapturedTotalMs),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            report.previousNight?.let { prev ->
                val comparison = com.sleepanalysis.domain.report.NightSummaryText
                    .previousNightComparison(report)!!
                if (comparison.compared) {
                    val delta = comparison.deltaSeconds
                    val sign = if (delta > 0) "+" else if (delta < 0) "−" else ""
                    val deltaText = sign + formatDuration(kotlin.math.abs(delta) * 1000)
                    val scoreLine = if (comparison.scoreComparable) {
                        "${report.snoreScore} vs ${prev.snoreScore}"
                    } else {
                        stringResource(R.string.report_tldr_prev_score_nc, "${report.snoreScore}")
                    }
                    Text(
                        stringResource(
                            R.string.report_tldr_prev,
                            formatDuration(prev.snoreSeconds!! * 1000), // non-null when compared
                            deltaText,
                            scoreLine,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        stringResource(R.string.report_tldr_prev_hidden),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * The night validity badge (docs/NIGHT_REPORT.md): the stored A–D grade over capture integrity
 * with the reasons expandable below it — the primary "can I trust this night?" surface. It
 * supersedes the capture-health warning role for the TL;DR; the quality banners below keep the
 * live clip scan and linkage evidence the finalize-time row cannot see. Suggestive tone only —
 * the grade says how well the night was captured, never anything clinical.
 */
@Composable
private fun ValidityBadge(validity: com.sleepanalysis.domain.validity.NightValidity.Result?) {
    if (validity == null) return
    var expanded by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable { expanded = !expanded },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                validity.grade,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (validity.grade == "D") {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            Column {
                Text(
                    stringResource(validitySummary(validity.grade)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.validity_expand_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (expanded) {
            validity.reasons.forEach { reason ->
                Column {
                    Text(
                        validityReasonText(reason.id) ?: reason.id,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        reason.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (validity.reasons.isEmpty()) {
                Text(
                    stringResource(R.string.validity_summary_a),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Grade → one-line summary (suggestive, never clinical). */
private fun validitySummary(grade: String): Int = when (grade) {
    "A" -> R.string.validity_summary_a
    "B" -> R.string.validity_summary_b
    "C" -> R.string.validity_summary_c
    else -> R.string.validity_summary_d
}

/** Reason id → localized text; null renders the raw id (future-proof against version drift). */
@Composable
private fun validityReasonText(id: String): String? = when (id) {
    "stats_missing" -> stringResource(R.string.validity_reason_stats_missing)
    "capture_failed" -> stringResource(R.string.validity_reason_capture_failed)
    "capture_gaps" -> stringResource(R.string.validity_reason_capture_gaps)
    "capture_gaps_severe" -> stringResource(R.string.validity_reason_capture_gaps_severe)
    "thermal_throttle" -> stringResource(R.string.validity_reason_thermal_throttle)
    "unexplained_gap" -> stringResource(R.string.validity_reason_unexplained_gap)
    "clipped_clips" -> stringResource(R.string.validity_reason_clipped_clips)
    "ambient_noise_high" -> stringResource(R.string.validity_reason_ambient_noise_high)
    "session_interrupted" -> stringResource(R.string.validity_reason_session_interrupted)
    "low_snore_signal" -> stringResource(R.string.validity_reason_low_snore_signal)
    "garmin_stale" -> stringResource(R.string.validity_reason_garmin_stale)
    "garmin_no_overlap" -> stringResource(R.string.report_garmin_no_overlap)
    "garmin_stage_mismatch" -> stringResource(R.string.validity_reason_garmin_stage_mismatch)
    "garmin_tst_mismatch" -> stringResource(R.string.validity_reason_garmin_tst_mismatch)
    "garmin_span_overlap" -> stringResource(R.string.validity_reason_garmin_span_overlap)
    "garmin_implausible" -> stringResource(R.string.validity_reason_garmin_implausible)
    "garmin_spo2_distrust" -> stringResource(R.string.validity_reason_garmin_spo2_distrust)
    else -> null
}

/**
 * Non-blocking data-quality banners (docs/NIGHT_REPORT.md): clipped/missing/unreadable clips,
 * audio coverage, Garmin linkage, and version changes vs the previous night. Everything here
 * is evidence about the recording — none of it gates or rewrites the numbers above.
 */
@Composable
private fun QualityBannersCard(
    report: com.sleepanalysis.domain.report.MorningReport,
    clipQuality: com.sleepanalysis.ui.report.ReportViewModel.ClipQualityReport?,
) {
    val warnings = buildList {
        clipQuality?.let { q ->
            if (q.clippedFilePaths.isNotEmpty()) {
                add(stringResource(R.string.report_quality_clipped, q.clippedFilePaths.size, q.checked))
            }
            if (q.missingFiles > 0) add(stringResource(R.string.report_quality_missing, q.missingFiles))
            if (q.unreadableFiles > 0) add(stringResource(R.string.report_quality_unreadable, q.unreadableFiles))
        }
        report.clipCoverage?.takeIf { it.snoreEventCount > 0 }?.let { c ->
            add(
                stringResource(
                    R.string.report_quality_coverage,
                    formatDuration(c.coveredSeconds * 1000),
                    formatDuration(c.totalSeconds * 1000),
                    c.snoreEventsWithClip,
                    c.snoreEventCount,
                ),
            )
        }
        when (report.garminStatus) {
            com.sleepanalysis.domain.report.GarminLinkStatus.MISSING ->
                add(stringResource(R.string.report_quality_garmin_missing))
            com.sleepanalysis.domain.report.GarminLinkStatus.METRICS_ONLY ->
                add(stringResource(R.string.report_quality_garmin_metrics_only))
            com.sleepanalysis.domain.report.GarminLinkStatus.LINKED -> {}
        }
        report.previousNight?.let { prev ->
            if (!prev.sameDetectorVersion) {
                add(stringResource(R.string.report_quality_version_detector))
            } else if (!prev.sameScoreFormula) {
                add(stringResource(R.string.report_quality_version_score))
            }
        }
    }
    if (warnings.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.report_quality_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            warnings.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The "hear the worst moments" section: top retained clips, highest peak first. */
@Composable
private fun TopClipsCard(
    clips: List<com.sleepanalysis.domain.report.ClipRef>,
    startedAt: Long,
    worstBoutClip: com.sleepanalysis.domain.report.ClipRef?,
    playingEventId: Long?,
    onPlay: (com.sleepanalysis.domain.report.ClipRef) -> Unit,
    onStop: () -> Unit,
    onSelect: (Long) -> Unit,
    labelFor: (Long) -> String?,
    onLabel: (Long, com.sleepanalysis.domain.labels.EventUserLabel) -> Unit,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.report_top_clips_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.report_top_clips_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.report_label_caption),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            worstBoutClip?.let { clip ->
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(clip.eventId) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.report_top_clips_worst_bout) + " · " +
                                Formatting.dbfs(clip.peakDbfs) + " · " + formatDuration(clip.durationMs),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            Formatting.time(startedAt + clip.offsetMs) + " · " + eventTypeLabel(clip.eventType),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    PlayStopButton(
                        playing = clip.eventId == playingEventId,
                        onPlay = { onPlay(clip) },
                        onStop = onStop,
                    )
                }
                ClipLabelChips(
                    eventId = clip.eventId,
                    current = labelFor(clip.eventId),
                    onLabel = onLabel,
                )
            }
            clips.filter { it.eventId != worstBoutClip?.eventId }.forEach { clip ->
                val playing = clip.eventId == playingEventId
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(clip.eventId) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            Formatting.time(startedAt + clip.offsetMs) + " · " +
                                Formatting.dbfs(clip.peakDbfs) + " · " + formatDuration(clip.durationMs),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            eventTypeLabel(clip.eventType) + " · " + clip.intensityTier,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    PlayStopButton(
                        playing = playing,
                        onPlay = { onPlay(clip) },
                        onStop = onStop,
                    )
                }
                ClipLabelChips(
                    eventId = clip.eventId,
                    current = labelFor(clip.eventId),
                    onLabel = onLabel,
                )
            }
        }
    }
}

/** Label chips under a clip row — same dataset contract as SelectedEventCard: user ground truth, never a score. Compact variant (smaller labels, tighter spacing) so the six chips don't stack four rows tall per clip. */
@Composable
private fun ClipLabelChips(
    eventId: Long,
    current: String?,
    onLabel: (Long, com.sleepanalysis.domain.labels.EventUserLabel) -> Unit,
) {
    com.sleepanalysis.ui.components.EventLabelChips(
        isSelected = { it.name == current },
        onLabel = { onLabel(eventId, it) },
        spacing = 4.dp,
        labelStyle = MaterialTheme.typography.labelSmall,
        chipHeight = 28.dp,
    )
}

@Composable
private fun DisclaimerCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Text(
            stringResource(R.string.report_disclaimer),
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Observability for the night (docs/NEXT_STEPS.md P0): why a night looks the way it does. */

/** Morning notes: short user context typed (or dictated via the keyboard) after the night, plus
 *  the night's 1–5 rating and quick tags — self-logged factors on the session's factor day. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MorningNotesCard(
    saved: String?,
    factors: MorningFactorsUiState,
    onSaveFactors: (Int?, Set<com.sleepanalysis.domain.factors.DailyFactor>) -> Unit,
    onSave: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(saved.isNullOrBlank()) }
    var draft by remember(saved) { mutableStateOf(saved.orEmpty()) }
    // Chip drafts re-seed whenever the saved factors change (Save → reload() re-derives the
    // state from the rows), so the chips always reflect what is stored; tapping the selected
    // chip clears it again.
    var ratingDraft by remember(factors) { mutableStateOf(factors.rating) }
    var tagsDraft by remember(factors) { mutableStateOf(factors.tags) }

    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.report_notes_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.report_morning_rating),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // FlowRow so all five chips + the "n / 5" readout render: a plain Row clipped the
            // last chip's label off the right edge (2026-11-28 device review).
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                (1..5).forEach { level ->
                    FilterChip(
                        selected = ratingDraft == level,
                        onClick = { ratingDraft = if (ratingDraft == level) null else level },
                        label = { Text("$level") },
                    )
                }
                Text(
                    ratingDraft?.let { "$it / 5" } ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.report_morning_tags),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MORNING_TAGS.forEach { tag ->
                    FilterChip(
                        selected = tag in tagsDraft,
                        onClick = {
                            tagsDraft = if (tag in tagsDraft) tagsDraft - tag else tagsDraft + tag
                        },
                        label = { Text(tag.label) },
                    )
                }
            }
            Button(onClick = { onSaveFactors(ratingDraft, tagsDraft) }) {
                Text(stringResource(R.string.report_morning_save))
            }
            if (editing) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(stringResource(R.string.report_notes_placeholder)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        onSave(draft)
                        editing = false
                    }) { Text(stringResource(R.string.report_notes_save)) }
                    OutlinedButton(onClick = {
                        // Cancel reverts to the saved note — with none saved there is
                        // nothing to revert to and the editor stays open (rendering a null
                        // saved note below was the morning crash of the 2026-11-23 report).
                        draft = saved.orEmpty()
                        editing = notesCancelReturnsToEdit(saved)
                    }) { Text(stringResource(R.string.report_notes_cancel)) }
                }
            } else {
                saved?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                TextButton(onClick = { editing = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(stringResource(R.string.report_notes_edit))
                }
            }
        }
    }
}

/**
 * Compact play/stop affordance for the clip rows: a filled tonal icon button instead of the
 * full-width "Play clip" pill (the icon keeps the default ≥48dp touch target). [playing]
 * swaps in the stop affordance; semantics/labels unchanged.
 */
@Composable
private fun PlayStopButton(playing: Boolean, onPlay: () -> Unit, onStop: () -> Unit) {
    if (playing) {
        FilledTonalIconButton(onClick = onStop) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.report_stop_playback))
        }
    } else {
        FilledTonalIconButton(onClick = onPlay) {
            Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.report_play))
        }
    }
}

@Composable
private fun SessionHealthCard(
    timeInBedSeconds: Long,
    capture: com.sleepanalysis.domain.report.CaptureStats?,
    warnings: List<String>,
    detectorVersion: String?,
    shareUsesCapturedTime: Boolean,
    captureWindowStartMs: Long?,
    captureWindowEndMs: Long,
    startedAt: Long,
    timeZone: String,
    quietLongestMs: Long?,
    quietLongestStartMs: Long?,
    onViewLog: () -> Unit,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.report_health_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            LabelValueRow(stringResource(R.string.report_health_recording), formatDuration(timeInBedSeconds * 1000))
            if (captureWindowStartMs != null && captureWindowEndMs > captureWindowStartMs) {
                LabelValueRow(
                    stringResource(R.string.report_health_capture_window),
                    Formatting.time(captureWindowStartMs) + " – " + Formatting.time(captureWindowEndMs) +
                        " (" + formatDuration(captureWindowEndMs - captureWindowStartMs) + ")",
                )
                val delayMinutes = (captureWindowStartMs - startedAt) / 60_000
                if (delayMinutes > 0) {
                    LabelValueRow(stringResource(R.string.report_health_start_delay), "$delayMinutes min")
                }
            }
            LabelValueRow(
                stringResource(R.string.report_health_share_denominator),
                stringResource(
                    if (shareUsesCapturedTime) R.string.report_health_share_captured
                    else R.string.report_health_share_inbed,
                ),
            )
            val ambientMedian = capture?.ambientDbfsMedian
            if (ambientMedian != null) {
                LabelValueRow(
                    stringResource(R.string.report_health_ambient),
                    String.format("%.1f / %.1f dBFS", ambientMedian, capture?.ambientDbfsP95 ?: ambientMedian),
                )
            }
            // Ultra-quiet room (DetectorConfig.QUIET_ROOM_*): inferred from the night's ambient
            // MEDIAN sitting at mic self-noise — the detector itself arms the absolute peak
            // floor per window on the rolling noise floor, this only says the room was that
            // quiet.
            if (ambientMedian != null &&
                ambientMedian <= com.sleepanalysis.monitoring.detection.DetectorConfig.QUIET_ROOM_FLOOR_DBFS
            ) {
                Text(
                    stringResource(
                        R.string.report_health_quiet_room,
                        kotlin.math.abs(com.sleepanalysis.monitoring.detection.DetectorConfig.QUIET_ROOM_PEAK_DBFS),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LabelValueRow(stringResource(R.string.report_health_detector), detectorVersion ?: "—")
            LabelValueRow(
                stringResource(R.string.report_health_windows),
                capture?.windowsProcessed?.let { p ->
                    val skipped = capture.windowsSkipped ?: 0
                    if (skipped > 0) "$p ($skipped skipped)" else "$p"
                } ?: "—",
            )
            // Gate rows (capture_stats v2/v4 counters, desktop formula for the rejection share):
            // each renders only when its counter exists — pre-v2 nights have neither.
            capture?.levelGateSkipped?.let { levelSkipped ->
                LabelValueRow(stringResource(R.string.report_health_level_gate), "$levelSkipped")
            }
            capture?.spectralSkipped?.let { spectralSkipped ->
                LabelValueRow(
                    stringResource(R.string.report_health_spectral_gate),
                    com.sleepanalysis.domain.report.ReportAssembler
                        .gateRejectionPercent(capture)
                        ?.let { rejection ->
                            stringResource(
                                R.string.report_health_gate_rejection,
                                spectralSkipped,
                                String.format(java.util.Locale.US, "%.0f", rejection),
                            )
                        }
                        ?: "$spectralSkipped",
                )
            }
            LabelValueRow(stringResource(R.string.report_health_clips), "${capture?.clipCount ?: 0}")
            // The night's longest verifiable quiet stretch (kind QUIET only — unverifiable
            // spans never present themselves as quiet), with its start for context (rendered
            // in the session zone; the start is always known when a stretch exists — the null
            // branch is defensive and renders the duration alone).
            quietLongestMs?.let { longest ->
                LabelValueRow(
                    stringResource(R.string.report_health_longest_quiet),
                    quietLongestStartMs?.let { start ->
                        stringResource(
                            R.string.report_health_longest_quiet_value,
                            formatDuration(longest),
                            Formatting.time(start, timeZone),
                        )
                    } ?: formatDuration(longest),
                )
            }
            warnings.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = onViewLog, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text(stringResource(R.string.report_health_view_log))
            }
        }
    }
}

/**
 * Burst-vs-bout view of the night plus its quiet stretches (docs/NIGHT_REPORT.md). Every
 * number traces back to stored events: a burst is one stored event (the detector already
 * guarantees no internal silence > 2 s inside an event), a bout chains bursts with gaps ≤ 10 s.
 */
@Composable
private fun NightStructureCard(report: com.sleepanalysis.domain.report.MorningReport) {
    val stats = report.boutStats
    val gaps = report.quietGaps
    if (stats == null && gaps.isEmpty()) return
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (stats != null) {
                Text(
                    stringResource(R.string.report_structure_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(
                        R.string.report_structure_bursts,
                        stats.burstCount,
                        formatDuration(stats.medianBurstMs),
                        formatDuration(stats.longestBurstMs),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(
                        R.string.report_structure_bouts,
                        stats.boutCount,
                        formatDuration(stats.longestBoutMs),
                        stats.longestBoutBursts,
                        Formatting.time(stats.longestBoutStartMs),
                        Formatting.time(stats.longestBoutEndMs),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                report.boutStats5s?.let { tight ->
                    Text(
                        stringResource(
                            R.string.report_structure_bouts_tight,
                            tight.boutCount,
                            formatDuration(tight.longestBoutMs),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (gaps.isNotEmpty()) {
                Text(
                    stringResource(R.string.report_gaps_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                // Collapsed by default to the first 8; the expander reveals the rest.
                var showAllGaps by rememberSaveable { mutableStateOf(false) }
                (if (showAllGaps) gaps else gaps.take(8)).forEach { gap ->
                    val classification = when (gap.kind) {
                        com.sleepanalysis.domain.report.QuietGapKind.QUIET ->
                            gap.meanDbfs?.let {
                                stringResource(R.string.report_gap_kind_quiet, Formatting.dbfs(it))
                            } ?: "" // stored QUIET rows always carry evidence; defensive
                        com.sleepanalysis.domain.report.QuietGapKind.UNCAPTURED ->
                            stringResource(R.string.report_gap_kind_uncaptured)
                        else -> ""
                    }
                    Text(
                        stringResource(
                            R.string.report_gap_row,
                            Formatting.time(gap.startMs),
                            Formatting.time(gap.endMs),
                            formatDuration(gap.durationMs),
                        ) + classification,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (gaps.size > 8) {
                    TextButton(
                        onClick = { showAllGaps = !showAllGaps },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        Text(
                            stringResource(
                                if (showAllGaps) R.string.report_show_less
                                else R.string.report_gaps_show_all,
                                gaps.size,
                            ),
                        )
                    }
                }
            } else {
                Text(
                    stringResource(R.string.report_gaps_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HeadlineGrid(r: com.sleepanalysis.domain.report.MorningReport) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeadlineCell(Modifier.weight(1f), stringResource(R.string.report_time_in_bed), formatDuration(r.timeInBedSeconds * 1000))
        HeadlineCell(
            Modifier.weight(1f),
            stringResource(R.string.report_snore_score),
            "${r.snoreScore}",
            subtitle = r.snoreEventCount.takeIf { it > 0 }?.let {
                stringResource(
                    R.string.report_score_breakdown,
                    String.format(java.util.Locale.US, "%.0f", r.scoreBreakdown.sharePoints),
                    String.format(java.util.Locale.US, "%.0f", r.scoreBreakdown.intensityPoints),
                )
            },
        )
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeadlineCell(Modifier.weight(1f), stringResource(R.string.report_snore_time), formatDuration(r.snoreSeconds * 1000))
        HeadlineCell(Modifier.weight(1f), stringResource(R.string.report_snore_share), String.format("%.1f%%", r.snoreSharePercent))
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeadlineCell(Modifier.weight(1f), stringResource(R.string.report_snore_events), "${r.snoreEventCount}")
        HeadlineCell(
            Modifier.weight(1f),
            stringResource(R.string.report_peak_intensity),
            r.peakDbfs?.let { Formatting.dbfs(it) } ?: "—",
        )
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeadlineCell(
            Modifier.weight(1f),
            stringResource(R.string.report_longest_burst),
            r.longestSnore?.let { formatDuration(it.durationMs) } ?: "—",
        )
        HeadlineCell(
            Modifier.weight(1f),
            stringResource(R.string.report_longest_bout),
            r.boutStats?.let { formatDuration(it.longestBoutMs) } ?: "—",
        )
    }
}

@Composable
private fun HeadlineCell(modifier: Modifier, label: String, value: String, subtitle: String? = null) {
    // fillMaxHeight + the row's IntrinsicSize.Min keep each pair of cards equal height — the
    // subtitle-bearing score card used to stretch taller than its neighbour.
    Card(modifier = modifier.fillMaxHeight()) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * One row of the loudest-first section: the episode's peak, its snore count and time range,
 * and a play button when any member event carries a clip. Tapping the row selects the
 * episode's loudest event (details + labeling appear in [SelectedEventCard]).
 */
@Composable
private fun LoudEpisodeRow(
    episode: com.sleepanalysis.domain.report.EventEpisode,
    playing: Boolean,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onSelect: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    R.string.report_episode_summary,
                    pluralStringResource(R.plurals.report_episode_bursts, episode.snoreCount, episode.snoreCount),
                    Formatting.dbfs(episode.peakDbfs),
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                // A same-instant episode reads "05:05 – 05:05"; show the single time then.
                if (episode.startMs == episode.endMs) {
                    Formatting.time(episode.startMs)
                } else {
                    "${Formatting.time(episode.startMs)} – ${Formatting.time(episode.endMs)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (episode.clip == null) {
                // Inline under the summary: a right-side no-clip text starved the weighted
                // column down to a ~15-char sliver (2026-11-28 device review).
                Text(
                    stringResource(R.string.report_no_clip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (episode.clip != null) {
            PlayStopButton(playing = playing, onPlay = onPlay, onStop = onStop)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SelectedEventCard(
    selected: com.sleepanalysis.data.db.entity.AcousticEventEntity?,
    playing: Boolean,
    hasClip: Boolean,
    onPlay: (com.sleepanalysis.data.db.entity.AcousticEventEntity) -> Unit,
    onStop: () -> Unit,
    onLabel: (com.sleepanalysis.domain.labels.EventUserLabel) -> Unit,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (selected == null) {
                Text(stringResource(R.string.report_tap_event), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    "${eventTypeLabel(selected.type)} · ${Formatting.time(selected.startMs)} · " +
                        formatDuration(selected.durationMs) + " · " + selected.intensityTier,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    Formatting.dbfs(selected.peakDbfs) + " peak · " +
                        "confidence ${String.format("%.2f", selected.confidence)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (hasClip) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (playing) {
                            OutlinedButton(onClick = onStop) { Text(stringResource(R.string.report_stop_playback)) }
                        } else {
                            Button(onClick = { onPlay(selected) }) { Text(stringResource(R.string.report_play)) }
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.report_no_clip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Detector decision inputs (debug visibility — not measurements, no clinical meaning).
                com.sleepanalysis.monitoring.detection.EventFeatures.fromJson(selected.featuresJson)?.let { f ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.report_features_title),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.report_features_snr, "%.1f".format(f.snrPeakDb), "%.1f".format(f.snrMeanDb)) + "\n" +
                                stringResource(R.string.report_features_ratio, "%.2f".format(f.lowBandRatioPeak), "%.2f".format(f.lowBandRatioMean)) + "\n" +
                                stringResource(R.string.report_features_floor, "%.1f".format(f.noiseFloorDbfsMean)) + "\n" +
                                stringResource(R.string.report_features_enter, f.enterWindows),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    stringResource(R.string.report_label_caption),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                com.sleepanalysis.ui.components.EventLabelChips(
                    isSelected = { selected.userLabel == it.name },
                    onLabel = onLabel,
                )
            }
        }
    }
}

@Composable
private fun EventRow(
    event: com.sleepanalysis.data.db.entity.AcousticEventEntity,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(
        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    )) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    Formatting.time(event.startMs) + "  ·  " + eventTypeLabel(event.type) +
                        "  ·  " + event.intensityTier,
                    style = MaterialTheme.typography.bodyMedium,
                )
                com.sleepanalysis.domain.labels.EventUserLabel.fromKey(event.userLabel)?.let { labeled ->
                    Text(
                        stringResource(R.string.report_labeled_prefix) + " " + labeled.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                formatDuration(event.durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun eventTypeLabel(type: String): String = when (type) {
    EventType.SNORE -> "Snoring"
    EventType.COUGH -> "Cough"
    EventType.SPEECH -> "Speech"
    EventType.LOUD_BREATHING -> "Loud breathing"
    EventType.OTHER_NOISE -> "Other noise"
    else -> "Sound"
}

/**
 * "Generate morning report" row at the top of the Morning Summary (docs/NIGHT_REPORT.md §2):
 * one tap pulls this night's Garmin + Health Connect data (gated like the silent backfills,
 * skipped when already present) and updates the report in place. The status line comes from
 * the VM's pure mapping — running phases while busy, otherwise the last attempt's outcome,
 * including the distinct "stage timeline not available yet" line; no line before any attempt.
 */
@Composable
private fun RefreshReportCard(
    refresh: RefreshState,
    garminStatus: com.sleepanalysis.domain.report.GarminLinkStatus,
    hasStageTimeline: Boolean,
    garminStageMinutes: Map<String, Long>,
    importRunning: Boolean,
    onRefresh: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick = onRefresh,
            enabled = refresh.phase == RefreshPhase.IDLE && !importRunning,
        ) {
            Text(stringResource(R.string.report_garmin_refresh))
        }
        when (
            refreshStatusLine(
                refresh.phase,
                garminStatus,
                refresh.completedAtMs,
                hasStageTimeline,
                garminStageMinutes,
                refresh.garminBudgetBlocked,
            )
        ) {
            RefreshStatusLine.SYNCING -> Text(
                stringResource(R.string.report_garmin_refresh_syncing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RefreshStatusLine.UPDATING -> Text(
                stringResource(R.string.report_garmin_refresh_updating),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RefreshStatusLine.NOT_AVAILABLE -> Text(
                stringResource(R.string.report_garmin_refresh_not_available),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RefreshStatusLine.RETRY_BLOCKED -> Text(
                stringResource(R.string.report_garmin_refresh_retry_blocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RefreshStatusLine.STAGES_PENDING -> Text(
                stringResource(R.string.report_garmin_refresh_stages_pending),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RefreshStatusLine.INCLUDED -> {
                val at = refresh.completedAtMs
                if (at != null) {
                    Text(
                        stringResource(R.string.report_garmin_refresh_included, Formatting.time(at)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            RefreshStatusLine.NONE -> {}
        }
    }
}

/**
 * Garmin device-reported metrics — always labeled "Garmin estimate", never clinical
 * (M10–M13, M18). The stage timeline (bout stage + per-stage snoring minutes) lives in
 * [StageTimelineCard] below — it renders with or without a Garmin link; this card keeps the
 * Garmin-owned vendor totals and flags a missing timeline for its totals-only line.
 */
@Composable
private fun GarminCard(
    metrics: List<com.sleepanalysis.domain.report.GarminMetric>,
    snoreSeconds: Long,
    sleep: com.sleepanalysis.domain.report.GarminSleepSummary?,
    garminStageMinutes: Map<String, Long>,
    hasStageTimeline: Boolean,
    garminSleepScore: Double?,
    captureWindowStartMs: Long,
    captureWindowEndMs: Long,
    timeZone: String,
    importState: com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState,
    onImport: () -> Unit,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.report_garmin_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.report_garmin_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (sleep != null) {
                // The vendor/acoustic join made honest: Garmin's own window vs the captured
                // night. A zero overlap means the payload belongs to a different night.
                LabelValueRow(
                    stringResource(R.string.report_garmin_windows),
                    "Phone " + Formatting.time(captureWindowStartMs) + "–" + Formatting.time(captureWindowEndMs) +
                        " · Garmin " + Formatting.time(sleep.sleepStartMs) + "–" + Formatting.time(sleep.sleepEndMs),
                )
                Text(
                    stringResource(R.string.report_garmin_linked),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (sleep.overlapWithCaptureMs > 0) {
                    LabelValueRow(
                        stringResource(R.string.report_garmin_overlap),
                        formatDuration(sleep.overlapWithCaptureMs) + " / " +
                            formatDuration(sleep.captureWindowEndMs - sleep.captureWindowStartMs),
                    )
                } else {
                    Text(
                        stringResource(R.string.report_garmin_no_overlap),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // Tail/head of the two windows (display-only): the watch saw sleep the phone
                // never heard (tail), and/or sleep had already begun when capture started
                // (head). The overlap line above stays the honest join metric.
                if (sleep.tailMs > 0) {
                    Text(
                        stringResource(
                            R.string.report_garmin_tail,
                            // Session zone, matching the windows line's intent and the hourly
                            // bars — one night, one clock (pre-existing device-zone lines here
                            // stay as they are).
                            Formatting.time(sleep.sleepEndMs, timeZone),
                            formatDuration(sleep.tailMs),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (sleep.headMs > 0) {
                    Text(
                        stringResource(R.string.report_garmin_head, formatDuration(sleep.headMs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Validator warnings for THIS import (stale/implausible/mismatch —
                // GarminValidators): live from the import state; the persistent ones ride on
                // the night's validity grade above.
                (importState as? com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.Success)
                    ?.warnings?.takeIf { it.isNotEmpty() }
                    ?.let { warnings ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            warnings.forEach { warning ->
                                Text(
                                    garminWarningText(warning.id),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                // Headline vendor number + where the worst stretch fell (timeline when stored).
                (sleep.sleepScore ?: garminSleepScore)?.let {
                    LabelValueRow(
                        stringResource(R.string.report_garmin_score),
                        String.format(java.util.Locale.US, "%.0f / 100", it),
                        valueFontWeight = FontWeight.SemiBold,
                    )
                }
                if (garminStageMinutes.isNotEmpty()) {
                    Text(
                        garminStageMinutes.entries.joinToString(" · ") { (stage, minutes) ->
                            "$stage ${formatDuration(minutes * 60_000)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (garminStageMinutes.isNotEmpty() && !hasStageTimeline) {
                    // Totals only (no sleepLevels timeline stored): the totals-level
                    // comparison; with a timeline the section below shows the per-stage view.
                    Text(
                        stringResource(
                            R.string.report_garmin_snore_vs_stages,
                            formatDuration(snoreSeconds * 1000),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (garminStageMinutes.isNotEmpty()) {
                    // The stage footnote: vendor stages are estimates — agreement with
                    // sleep-lab stages is fair-to-moderate in the literature (κ 0.21–0.54,
                    // cited in docs, not here). The timeline section below carries its own
                    // provenance-labeled footnote.
                    Text(
                        stringResource(R.string.report_garmin_stages_estimate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (metrics.isEmpty()) {
                Text(
                    stringResource(R.string.report_garmin_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                metrics.forEach { metric ->
                    LabelValueRow(
                        garminMetricLabel(metric.measurementType),
                        formatGarminValue(metric) + "  (Garmin estimate)",
                    )
                }
            }
            when (val s = importState) {
                is com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.Importing ->
                    Text(stringResource(R.string.settings_import_running, s.date), style = MaterialTheme.typography.bodySmall)
                is com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.NotReady ->
                    Text(
                        stringResource(R.string.settings_import_not_ready),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                is com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.Error ->
                    Text(s.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                is com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.Success ->
                    Text(
                        stringResource(R.string.settings_import_done, s.metricsImported, s.endpointsStored),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                else -> {}
            }
            OutlinedButton(onClick = onImport, enabled = importState !is com.sleepanalysis.data.garmin.GarminImportManager.GarminImportState.Importing) {
                Text(stringResource(R.string.report_garmin_import))
            }
        }
    }
}

/**
 * The night's stage timeline section — longest-bout stage + snoring minutes per stage —
 * independent of the Garmin card's link status: the rows come from whichever vendor import
 * wrote them (Health Connect or Garmin), and [stageSource] labels which (rendered empty
 * when the night has no timeline). The vendor stage TOTALS (garminStageMinutes) stay in
 * the Garmin card — measurement rows, not the timeline.
 */
@Composable
private fun StageTimelineCard(
    longestBoutStage: com.sleepanalysis.domain.report.BoutStage?,
    snoreMinutesByStage: List<com.sleepanalysis.domain.report.StageSnoreMinutes>,
    stageSource: String?,
    stageSpans: List<com.sleepanalysis.domain.report.StageSpan>,
) {
    if (longestBoutStage == null && snoreMinutesByStage.isEmpty() && stageSpans.isEmpty()) return
    val fromHealthConnect =
        stageSource == com.sleepanalysis.domain.report.ReportAssembler.STAGE_SOURCE_WEARABLE
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(
                    if (fromHealthConnect) R.string.report_stage_timeline_hc
                    else R.string.report_stage_timeline_garmin,
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (stageSpans.isNotEmpty()) {
                // Compact strip ABOVE the per-stage text: one segment per stage span, width
                // ∝ duration, color ∝ stage — the night's shape at a glance. Adjacent
                // same-stage spans merge (vendor timelines arrive per-epoch; dozens of
                // fragments draw nothing new).
                val merged = remember(stageSpans) { mergeStageStrip(stageSpans) }
                Row(
                    Modifier.fillMaxWidth().height(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    merged.forEach { span ->
                        androidx.compose.foundation.layout.Box(
                            Modifier
                                .weight((span.endMs - span.startMs).coerceAtLeast(1L).toFloat())
                                .fillMaxHeight()
                                .background(stageColor(span.stage)),
                        )
                    }
                }
            }
            if (snoreMinutesByStage.isNotEmpty()) {
                // Timeline available: snoring minutes per vendor stage.
                Text(
                    snoreMinutesByStage.joinToString(" · ") {
                        String.format(java.util.Locale.US, "%s %dm", it.stage, it.snoreMinutes)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            longestBoutStage?.let { bs ->
                Text(
                    stringResource(
                        R.string.report_garmin_bout_stage,
                        bs.stage,
                        String.format(java.util.Locale.US, "%.0f", bs.coveredFraction * 100),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The stage footnote, labeled by provenance: Health Connect rows carry their own
            // wording, Garmin rows keep the watch-estimate caveat.
            Text(
                stringResource(
                    if (fromHealthConnect) R.string.report_hc_stages
                    else R.string.report_garmin_stages_estimate,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Adjacent same-stage spans merged for the strip (vendor timelines arrive per-epoch). */
private fun mergeStageStrip(
    spans: List<com.sleepanalysis.domain.report.StageSpan>,
): List<com.sleepanalysis.domain.report.StageSpan> = buildList {
    for (span in spans.sortedBy { it.startMs }) {
        if (span.endMs <= span.startMs) continue
        val last = lastOrNull()
        if (last != null && last.stage == span.stage) {
            set(lastIndex, last.copy(endMs = maxOf(last.endMs, span.endMs)))
        } else {
            add(span)
        }
    }
}

/** Vendor stage → strip color (deep/light/REM/awake) — display-only, one palette. */
private fun stageColor(stage: String): Color = when (stage) {
    "DEEP" -> Color(0xFF3949AB)
    "LIGHT" -> Color(0xFF7FD1E8)
    "REM" -> Color(0xFFAB47BC)
    "AWAKE" -> Color(0xFFF0A45B)
    else -> Color(0xFF5B8BA6)
}

/** Garmin validator warning id → localized text; unknown ids render raw (version drift safety). */
@Composable
private fun garminWarningText(id: String): String = when (id) {
    "garmin_stale" -> stringResource(R.string.report_garmin_warning_stale)
    "garmin_no_overlap" -> stringResource(R.string.report_garmin_warning_no_overlap)
    "garmin_stage_mismatch" -> stringResource(R.string.report_garmin_warning_stage_mismatch)
    "garmin_tst_mismatch" -> stringResource(R.string.report_garmin_warning_tst_mismatch)
    "garmin_span_overlap" -> stringResource(R.string.report_garmin_warning_span_overlap)
    "garmin_implausible" -> stringResource(R.string.report_garmin_warning_implausible)
    "garmin_spo2_distrust" -> stringResource(R.string.report_garmin_warning_spo2_distrust)
    else -> id
}

private fun garminMetricLabel(type: String): String = when (type) {
    "VENDOR_SLEEP_DURATION" -> "Sleep duration"
    "VENDOR_SLEEP_SCORE" -> "Sleep score"
    "VENDOR_HRV_RMSSD" -> "HRV (rMSSD)"
    "VENDOR_BODY_BATTERY" -> "Body Battery"
    "VENDOR_RESTING_HEART_RATE" -> "Resting heart rate"
    "VENDOR_DEEP_SLEEP" -> "Deep sleep"
    "VENDOR_LIGHT_SLEEP" -> "Light sleep"
    "VENDOR_REM_SLEEP" -> "REM sleep"
    "VENDOR_AWAKE_SLEEP" -> "Awake during sleep"
    "VENDOR_AVG_HEART_RATE_SLEEP" -> "Avg heart rate (sleep)"
    "VENDOR_RESPIRATION_AVG_SLEEP" -> "Avg respiration (sleep)"
    "VENDOR_SLEEP_STRESS_AVG" -> "Avg sleep stress"
    "VENDOR_STRESS_DAILY_AVG" -> "Daily stress average"
    "VENDOR_SPO2_AVG_SLEEP" -> "SpO₂ average (sleep)"
    "VENDOR_SPO2_LOWEST_SLEEP" -> "SpO₂ lowest (sleep)"
    "VENDOR_SLEEP_AWAKENINGS" -> "Awakenings"
    "VENDOR_NAP_TIME" -> "Nap time"
    "VENDOR_SLEEP_NEED" -> "Sleep need (Garmin baseline)"
    "VENDOR_SLEEP_FACTOR_DURATION" -> "Sleep score: duration"
    "VENDOR_SLEEP_FACTOR_QUALITY" -> "Sleep score: quality"
    "VENDOR_SLEEP_FACTOR_STRESS" -> "Sleep score: stress"
    "VENDOR_SLEEP_FACTOR_TIMING" -> "Sleep score: timing"
    else -> type.lowercase().replace('_', ' ')
}

private fun formatGarminValue(metric: com.sleepanalysis.domain.report.GarminMetric): String = when (metric.unit) {
    "SECONDS" -> formatDuration(metric.value.toLong() * 1000)
    "BPM" -> "${metric.value.toInt()} bpm"
    "MS" -> "${metric.value.toInt()} ms"
    "PERCENT" -> "${metric.value.toInt()} %"
    "BREATHS_PER_MINUTE" -> "${metric.value.toInt()} brpm"
    "MINUTES" -> "${metric.value.toInt()} min"
    else -> "${metric.value.toInt()}"
}

/** Self-logged lifestyle factors for the session's date — user-entered context, not measurements. */
@Composable
private fun DailyFactorsCard(factors: List<com.sleepanalysis.domain.report.FactorEntry>) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.report_factors_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            factors.forEach { factor ->
                val label = com.sleepanalysis.domain.factors.DailyFactor.fromKey(factor.factorKey)?.label
                    ?: factor.factorKey.lowercase().replace('_', ' ')
                when {
                    factor.factorKey == com.sleepanalysis.domain.factors.DailyFactor.NOTES.key -> {
                        Text("$label: ${factor.valueText}", style = MaterialTheme.typography.bodyMedium)
                    }
                    factor.factorKey == com.sleepanalysis.domain.factors.DailyFactor.ALCOHOL.key -> {
                        val units = factor.valueNum?.takeIf { it > 1.0 }?.toInt()
                        Text(
                            if (units != null) "$label: $units units" else label,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    factor.factorKey == com.sleepanalysis.domain.factors.DailyFactor.STRESS.key -> {
                        Text("$label: ${factor.valueNum?.toInt()} / 5", style = MaterialTheme.typography.bodyMedium)
                    }
                    factor.factorKey == com.sleepanalysis.domain.factors.DailyFactor.MORNING_RATING.key -> {
                        Text("$label: ${factor.valueNum?.toInt()} / 5", style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                stringResource(R.string.report_factors_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
