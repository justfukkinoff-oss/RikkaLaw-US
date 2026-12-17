package me.rerere.rikkalaw.service

/**
 * Batch B — Old "Cronded Task/Workflow" automatic retirement switch.
 *
 * Starting from this batch, the old two automation lines are retired at the product level: the entrances to the settings page and workbench drawer have been removed, and the execution interface
 * ([CronJobScheduler], [CronJobWorker], [me.rerere.rikkalaw.workflow.execution.WorkflowEngine])
 * and corresponding LLM tool registrations (cron_* / workflow_*) are closed entirely when [ENABLED] == false.
 *
 * Design trade-offs:
 * - Use constants instead of BuildConfig/user settings: decommissioning is one-way and does not expose the risk of reopening at runtime.
 * - The entry code is just wrapped in `if (ENABLED)` and does not delete: tool implementation, engine logic, page, routing, strings
 * Keep everything as it is and will be cleaned up in the next version.
 * - Old database tables (scheduled_job/scheduled_job_run/workflow series) with entities remain read-only,
 * No migration or deletion to avoid the loss of old user history; there will no longer be any writers.
 * - The queued WorkManager task (CronJobWorker) will end silently and return success, and no more run records will be generated.
 */
object LegacyAutomation {
    const val ENABLED: Boolean = false
}