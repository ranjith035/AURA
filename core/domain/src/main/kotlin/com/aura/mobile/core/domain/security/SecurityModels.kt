package com.aura.mobile.core.domain.security

import kotlinx.serialization.Serializable

@Serializable
enum class Capability(val id: String, val label: String) {
    NOTES_READ("notes.read", "Read notes"),
    NOTES_WRITE("notes.write", "Create and update notes"),
    NOTES_DELETE("notes.delete", "Delete notes"),
    REMINDERS_READ("reminders.read", "List reminders"),
    REMINDERS_CREATE("reminders.create", "Create reminders"),
    REMINDERS_COMPLETE("reminders.complete", "Complete reminders"),
    REMINDERS_CANCEL("reminders.cancel", "Cancel reminders"),
    FILES_READ_SELECTED("files.read_selected", "Read user-selected documents"),
    MEMORY_READ("memory.read", "Read saved memories"),
    MEMORY_WRITE("memory.write", "Propose or save memories"),
    MEMORY_DELETE("memory.delete", "Delete memories"),
    APPS_READ("apps.read", "List installed launchable apps"),
    APPS_LAUNCH("apps.launch", "Launch apps and Android intents"),
    ACCESSIBILITY_READ("accessibility.read", "Read screen UI hierarchy & (x, y) coordinates"),
    ACCESSIBILITY_INTERACT("accessibility.interact", "Tap UI elements via Accessibility (requires approval)"),
    WEB_ACCESS("web.access", "Connect to internet via web.search and web.fetch (opt-in)")
}

@Serializable
enum class RiskTier(val level: Int, val label: String) {
    READ_ONLY(0, "Read-only"),
    REVERSIBLE_WRITE(1, "Reversible write"),
    EXTERNAL_COMMUNICATION(2, "External communication"),
    DESTRUCTIVE(3, "Destructive"),
    FINANCIAL_SECURITY(4, "Financial / security-sensitive")
}

sealed class PolicyDecision {
    data object Allow : PolicyDecision()
    data class RequireApproval(val reason: String) : PolicyDecision()
    data class Deny(val reason: String) : PolicyDecision()
}

data class SecurityPolicyConfig(
    val grantedCapabilities: Set<Capability> = Capability.entries.toSet(),
    val requireApprovalForReversibleWrites: Boolean = false
)
