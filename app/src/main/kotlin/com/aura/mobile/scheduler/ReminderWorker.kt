package com.aura.mobile.scheduler

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aura.mobile.AuraApplication
import com.aura.mobile.core.domain.model.ReminderStatus

class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val reminderId = inputData.getString(KEY_REMINDER_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Reminder"
        val notes = inputData.getString(KEY_NOTES).orEmpty()

        NotificationHelper.showReminderNotification(applicationContext, reminderId, title, notes)

        val app = applicationContext as? AuraApplication
        if (app != null) {
            app.container.reminderRepository.updateReminderStatus(reminderId, ReminderStatus.TRIGGERED)
            app.container.auditRepository.log(
                taskId = null,
                eventType = "REMINDER_TRIGGERED",
                detail = "Delivered reminder '$title'"
            )
        }
        return Result.success()
    }

    companion object {
        const val KEY_REMINDER_ID = "reminder_id"
        const val KEY_TITLE = "title"
        const val KEY_NOTES = "notes"
    }
}
