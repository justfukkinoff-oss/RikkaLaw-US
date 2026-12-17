package me.rerere.rikkalaw.ui.pages.workbench

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.mission.MissionBudgetTiers
import me.rerere.rikkalaw.data.mission.MissionLimits

/**
 * Batch 4 - Budget Tier Selection Row (shared with New Task and Run Limits dialog boxes).
 *
 * `selected == null` is displayed as "custom": as long as the four budget fields do not exactly equal a certain range, it is custom.
 * Does not guess for the user.
 */
@Composable
fun MissionBudgetTierPicker(
    selected: MissionBudgetTiers.Tier?,
    onSelect: (MissionBudgetTiers.Tier?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.mission_budget_tier_label),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MissionBudgetTiers.Tier.entries.forEach { tier ->
                FilterChip(
                    selected = selected == tier,
                    onClick = { onSelect(tier) },
                    label = { Text(text = stringResource(tier.labelRes())) },
                )
            }
            FilterChip(
                selected = selected == null,
                // Customization is not an "action", it just lets the user know that it is in a customized state; click it without inputting.
                onClick = { if (selected != null) onSelect(null) },
                label = { Text(text = stringResource(R.string.mission_budget_tier_custom)) },
            )
        }
    }
}

/** Derived conclusions below the gear selection, such as "Single round 60 minutes · Maximum continuation of 12 rounds · Budget 3,000,000 tokens · Ending 10 minutes". */
@Composable
fun MissionBudgetSummary(
    limits: MissionLimits,
    modifier: Modifier = Modifier,
) {
    val summary = MissionBudgetTiers.summary(limits)
    Text(
        text = stringResource(
            R.string.mission_budget_summary,
            summary.roundTimeoutMinutes,
            summary.maxResumeRounds,
            MissionBudgetTiers.formatTokenBudget(summary.tokenBudget),
            summary.wrapUpMinutes,
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Stall name (chip copy). */
fun MissionBudgetTiers.Tier.labelRes(): Int = when (this) {
    MissionBudgetTiers.Tier.FAST -> R.string.mission_budget_tier_fast
    MissionBudgetTiers.Tier.STANDARD -> R.string.mission_budget_tier_standard
    MissionBudgetTiers.Tier.LONG -> R.string.mission_budget_tier_long
}
