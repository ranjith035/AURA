package com.aura.mobile.scheduler

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.aura.mobile.AuraApplication
import com.aura.mobile.core.domain.agent.AgentRunEvent
import com.aura.mobile.core.domain.model.ChatMessage
import com.aura.mobile.core.domain.model.MessageRole
import com.aura.mobile.core.domain.skills.SkillRunOutcome
import kotlinx.datetime.Clock
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Executes queued autonomous tasks or skills in the background via WorkManager,
 * persisting every step and checkpoint in Room and posting notifications on completion or approval.
 */
class AgentTaskWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? AuraApplication ?: return Result.failure()

        val taskId = inputData.getString(KEY_TASK_ID)
        if (!taskId.isNullOrBlank()) {
            return runPersistedAgentTask(app, taskId)
        }

        val skillName = inputData.getString(KEY_SKILL_NAME) ?: return Result.failure()
        val target = inputData.getString(KEY_TARGET).orEmpty()
        return runSkill(app, skillName, target)
    }

    private suspend fun runPersistedAgentTask(app: AuraApplication, taskId: String): Result {
        val task = app.container.taskRepository.getTask(taskId) ?: return Result.failure()
        var finalResult: Result = Result.success()

        app.container.agentRuntime.resumeTask(taskId).collect { event ->
            when (event) {
                is AgentRunEvent.Completed -> {
                    app.container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = task.conversationId,
                            role = MessageRole.ASSISTANT,
                            content = event.answer,
                            timestamp = Clock.System.now(),
                            taskId = event.task.id
                        )
                    )
                    NotificationHelper.showTaskNotification(
                        applicationContext,
                        taskId,
                        "AURA Background Task Complete",
                        event.answer.take(200)
                    )
                    finalResult = Result.success()
                }
                is AgentRunEvent.ApprovalRequired -> {
                    NotificationHelper.showTaskNotification(
                        applicationContext,
                        taskId,
                        "AURA Needs Approval",
                        event.request.reason
                    )
                    finalResult = Result.success()
                }
                is AgentRunEvent.Failed -> {
                    NotificationHelper.showTaskNotification(
                        applicationContext,
                        taskId,
                        "AURA Background Task Failed",
                        event.error
                    )
                    finalResult = Result.failure()
                }
                else -> Unit
            }
        }
        return finalResult
    }

    private suspend fun runSkill(app: AuraApplication, skillName: String, target: String): Result {
        return when (val outcome = app.container.skillRunner.runSkill("default-conversation", skillName, target)) {
            is SkillRunOutcome.Succeeded -> {
                NotificationHelper.showTaskNotification(
                    applicationContext,
                    outcome.task.id,
                    "AURA Completed: $skillName",
                    outcome.summary.take(180)
                )
                Result.success()
            }
            is SkillRunOutcome.AwaitingApproval -> {
                NotificationHelper.showTaskNotification(
                    applicationContext,
                    outcome.task.id,
                    "AURA Needs Approval: $skillName",
                    outcome.approval.reason
                )
                Result.success()
            }
            is SkillRunOutcome.Failed -> {
                NotificationHelper.showTaskNotification(
                    applicationContext,
                    outcome.task.id,
                    "AURA Task Failed: $skillName",
                    outcome.reason
                )
                Result.failure()
            }
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_SKILL_NAME = "skill_name"
        const val KEY_TARGET = "target"

        fun enqueueTask(context: Context, taskId: String, delaySeconds: Long = 2L) {
            val request = OneTimeWorkRequestBuilder<AgentTaskWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInputData(workDataOf(KEY_TASK_ID to taskId))
                .addTag("agent_task:$taskId")
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "aura_task_$taskId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun enqueueSkill(context: Context, skillName: String, target: String = "", delaySeconds: Long = 3L) {
            val request = OneTimeWorkRequestBuilder<AgentTaskWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setInputData(
                    workDataOf(
                        KEY_SKILL_NAME to skillName,
                        KEY_TARGET to target
                    )
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "aura_skill_$skillName",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
