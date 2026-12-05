package com.aura.mobile.core.domain.security

import com.aura.mobile.core.domain.tool.ToolDefinition

/**
 * Deterministic policy engine that enforces capability checks and risk tiers
 * outside of the LLM. The model cannot override these rules.
 */
class PolicyEngine(
    private var config: SecurityPolicyConfig = SecurityPolicyConfig()
) {
    fun updateConfig(newConfig: SecurityPolicyConfig) {
        config = newConfig
    }

    fun currentConfig(): SecurityPolicyConfig = config

    fun evaluate(tool: ToolDefinition): PolicyDecision {
        val missingCapabilities = tool.requiredCapabilities.filterNot { it in config.grantedCapabilities }
        if (missingCapabilities.isNotEmpty()) {
            val missingIds = missingCapabilities.joinToString(", ") { it.id }
            return PolicyDecision.Deny("Missing required permission(s): $missingIds")
        }

        return when (tool.riskTier) {
            RiskTier.FINANCIAL_SECURITY -> PolicyDecision.Deny(
                "Financial and security-sensitive actions are blocked in MVP."
            )
            RiskTier.DESTRUCTIVE -> PolicyDecision.RequireApproval(
                "Destructive action '${tool.name}' requires explicit user confirmation."
            )
            RiskTier.EXTERNAL_COMMUNICATION -> PolicyDecision.RequireApproval(
                "External communication '${tool.name}' requires explicit user confirmation."
            )
            RiskTier.REVERSIBLE_WRITE -> {
                if (config.requireApprovalForReversibleWrites) {
                    PolicyDecision.RequireApproval(
                        "Write action '${tool.name}' requires approval under current policy."
                    )
                } else {
                    PolicyDecision.Allow
                }
            }
            RiskTier.READ_ONLY -> PolicyDecision.Allow
        }
    }
}
