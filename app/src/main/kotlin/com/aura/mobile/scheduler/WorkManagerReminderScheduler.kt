package com.aura.mobile.scheduler

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.aura.mobile.core.domain.model.ReminderItem
import com.aura.mobile.core.domain.tool.ReminderScheduler
import kotlinx.datetime.Clock
import java.util.concurrent.TimeUnit

class WorkManagerReminderScheduler(
    private val context: Context
) : ReminderScheduler {

    override fun scheduleReminder(reminder: ReminderItem) {
        val delayMs = (reminder.dueAt.toEpochMilliseconds() - Clock.System.now().toEpochMilliseconds())
            .coerceAtLeast(1_000L)

        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    ReminderWorker.KEY_REMINDER_ID to reminder.id,
                    ReminderWorker.KEY_TITLE to reminder.title,
                    ReminderWorker.KEY_NOTES to reminder.notes
                )
            )
            .addTag(tagFor(reminder.id))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueNameFor(reminder.id),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    override fun cancelReminder(reminderId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueNameFor(reminderId))
    }

    private fun uniqueNameFor(reminderId: String) = "aura_reminder_$reminderId"
    private fun tagFor(reminderId: String) = "reminder:$reminderId"
}
