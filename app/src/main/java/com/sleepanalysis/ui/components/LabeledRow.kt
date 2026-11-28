package com.sleepanalysis.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle

/**
 * Label-left / control-right setting row (plan T4f) — the one Row the Switch, Checkbox and
 * time-button rows share; each screen keeps only its control. The control is measured FIRST
 * under the shared value-first contract ([labelValueRowMeasurePolicy], 2026-11-28 device
 * review): the old unweighted SpaceBetween pair let a long label hog the row and squeeze a
 * text control into one-character columns at large font scale. Common-case visuals unchanged
 * (label left, control right, vertically centered).
 */
@Composable
fun LabeledRow(
    label: String,
    labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    control: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        measurePolicy = labelValueRowMeasurePolicy(centerVertically = true),
        content = {
            Text(label, style = labelStyle)
            control()
        },
    )
}
