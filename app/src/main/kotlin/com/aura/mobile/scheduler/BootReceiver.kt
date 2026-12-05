package com.aura.mobile.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aura.mobile.AuraApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Re-schedules persisted Room reminders after device reboot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        val app = context.applicationContext as? AuraApplication
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val scheduled = app.container.reminderRepository.getScheduledReminders()
                scheduled.forEach { reminder ->
                    app.container.reminderScheduler.scheduleReminder(reminder)
                }
                app.container.auditRepository.log(
                    taskId = null,
                    eventType = "BOOT_RECONCILE",
                    detail = "Rescheduled ${scheduled.size} reminder(s) after boot."
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
