package com.sleepanalysis.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sleepanalysis.R
import com.sleepanalysis.data.db.entity.SleepSessionEntity
import com.sleepanalysis.data.repo.SessionRepository
import com.sleepanalysis.domain.policy.MeasurementType
import com.sleepanalysis.ui.components.formatDateTime
import com.sleepanalysis.ui.components.formatDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One History row: the session plus its headline stored measurements (null when no row). */
data class HistoryRow(
    val session: SleepSessionEntity,
    val validityGrade: String?,
    val snoreScore: Int?,
    val snoreMinutes: Long?,
    val garminScore: Int?,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
) : ViewModel() {

    /**
     * Sessions joined with their headline measurement rows (validity grade, snore score,
     * snoring minutes, Garmin score). Re-read on every session change (delete, finalize) via
     * ONE indexed query (MeasurementDao.historyRows) — never one query per session.
     */
    val rows: StateFlow<List<HistoryRow>> = sessionRepository.observeSessions()
        .map { sessions ->
            val measurements = sessionRepository.historyMeasurements()
            sessions.map { session ->
                val rows = measurements[session.id].orEmpty()
                fun num(type: String): Double? =
                    rows.firstOrNull { it.measurementType == type }?.valueNum
                fun text(type: String): String? =
                    rows.firstOrNull { it.measurementType == type }?.valueText
                HistoryRow(
                    session = session,
                    validityGrade = text(MeasurementType.NIGHT_VALIDITY.name),
                    snoreScore = num(MeasurementType.SNORE_SCORE.name)?.toInt(),
                    snoreMinutes = num(MeasurementType.SNORE_TIME.name)?.toLong()?.div(60),
                    garminScore = num(MeasurementType.VENDOR_SLEEP_SCORE.name)?.toInt(),
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun deleteNight(sessionId: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            sessionRepository.deleteNight(sessionId)
            onDone()
        }
    }

    fun deleteAll(onDone: () -> Unit) {
        viewModelScope.launch {
            sessionRepository.deleteAllData()
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenReport: (Long) -> Unit,
    onOpenTrends: () -> Unit = {},
    onOpenInsights: () -> Unit = {},
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var deleteNightId by remember { mutableStateOf<Long?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    val deletedMsg = stringResource(R.string.history_deleted_toast)
    val deletedAllMsg = stringResource(R.string.history_delete_all_done)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    TextButton(onClick = onOpenTrends) {
                        Text(stringResource(R.string.history_trends))
                    }
                    TextButton(onClick = onOpenInsights) {
                        Text(stringResource(R.string.history_insights))
                    }
                    TextButton(onClick = { confirmDeleteAll = true }) {
                        Text(stringResource(R.string.history_delete_all))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (rows.isEmpty()) {
                item { Text(stringResource(R.string.history_empty)) }
            }
            items(rows.size) { index ->
                val row = rows[index]
                val session = row.session
                Card(onClick = { onOpenReport(session.id) }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(formatDateTime(session.startedAt), fontWeight = FontWeight.SemiBold)
                                Text(
                                    (session.endedAt?.let { formatDuration(it - session.startedAt) } ?: stringResource(R.string.history_in_progress)) +
                                        " · " + session.status.lowercase(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { deleteNightId = session.id }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.history_delete_night))
                            }
                        }
                        // Finalized nights gain their headline numbers — in-progress rows stay
                        // as-is. Grade letter reads red on a D, same rule as the trend row.
                        if (session.endedAt != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                row.validityGrade?.let { grade ->
                                    Text(
                                        grade,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (grade == "D") {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                row.snoreScore?.let {
                                    Text(
                                        stringResource(R.string.history_row_score, it),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                row.snoreMinutes?.takeIf { it > 0 }?.let {
                                    Text(
                                        stringResource(R.string.history_row_snoring, formatDuration(it * 60_000)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                row.garminScore?.let {
                                    Text(
                                        stringResource(R.string.history_row_garmin, it),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteNightId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteNightId = null },
            title = { Text(stringResource(R.string.history_delete_confirm_title)) },
            text = { Text(stringResource(R.string.history_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteNight(id) {
                        deleteNightId = null
                        scope.launch { snackbarHostState.showSnackbar(deletedMsg) }
                    }
                }) { Text(stringResource(R.string.history_delete_night)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteNightId = null }) { Text(stringResource(R.string.history_cancel)) }
            },
        )
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text(stringResource(R.string.history_delete_all_confirm_title)) },
            text = { Text(stringResource(R.string.history_delete_all_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteAll {
                        confirmDeleteAll = false
                        scope.launch { snackbarHostState.showSnackbar(deletedAllMsg) }
                    }
                }) { Text(stringResource(R.string.history_delete_all)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) { Text(stringResource(R.string.history_cancel)) }
            },
        )
    }
}
