package com.sleepanalysis.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The ONE label/value measure policy behind [LabelValueRow] and [LabeledRow] (2026-11-28/29
 * device review). The trailing side's desired width comes from an INTRINSIC query — allowed
 * any number of times, unlike `measure()`, which a Measurable permits exactly once per pass
 * (an earlier two-pass draft crashed the report screen) — and the trailing side is then
 * measured ONCE under constraints decided up front: capped to ~[capFraction] of the row when
 * its desired width exceeds that (a long line, or fontScale ≈ 1.5 — common accessibility
 * setting), otherwise free to the remaining width (it only takes its intrinsic anyway). The
 * leading label gets whatever is left, so it always keeps a visible ~35% − gap: the plain
 * weighted/unweighted variants glued label to value ("Capture window00:31"), collapsed one
 * side into one-character-per-line columns, and an unweighted-then-weighted pair could leave
 * the label at maxWidth 0 — invisible.
 */
internal fun labelValueRowMeasurePolicy(
    gap: Dp = 8.dp,
    capFraction: Float = 0.65f,
    centerVertically: Boolean = false,
): MeasurePolicy = MeasurePolicy { measurables, constraints ->
    val labelMeasurable = measurables[0]
    val trailingMeasurable = measurables[1]
    val gapPx = gap.roundToPx()
    val available = constraints.maxWidth
    val cap = (available * capFraction).toInt()
    // Decide the trailing constraints BEFORE measuring — one measure() per measurable, ever.
    val desired = trailingMeasurable.maxIntrinsicWidth(Constraints.Infinity)
    val trailing = trailingMeasurable.measure(
        Constraints(maxWidth = if (desired > cap) cap else (available - gapPx).coerceAtLeast(0)),
    )
    val label = labelMeasurable.measure(
        Constraints(maxWidth = (available - trailing.width - gapPx).coerceAtLeast(0)),
    )
    val height = maxOf(label.height, trailing.height)
    layout(available, height) {
        val labelY = if (centerVertically) (height - label.height) / 2 else 0
        val trailingY = if (centerVertically) (height - trailing.height) / 2 else 0
        label.placeRelative(0, labelY)
        trailing.placeRelative(available - trailing.width, trailingY)
    }
}

/**
 * The report's ONE label/value row (2026-11-28 device review) — see
 * [labelValueRowMeasurePolicy] for the value-first/label-weighted contract. The label reads
 * bodyMedium onSurfaceVariant, the value right-aligned bodyMedium that wraps at word
 * boundaries and ellipsizes after 3 lines — never the glued labels or one-character columns
 * of the old unweighted SpaceBetween pairs.
 */
@Composable
fun LabelValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueFontWeight: FontWeight = FontWeight.Normal,
) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        measurePolicy = labelValueRowMeasurePolicy(),
        content = {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = valueFontWeight,
                textAlign = TextAlign.End,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}
