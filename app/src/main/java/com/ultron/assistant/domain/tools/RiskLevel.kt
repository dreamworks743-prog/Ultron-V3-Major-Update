package com.ultron.assistant.domain.tools

/**
 * Risk drives the default approval policy. The ordering is meaningful: a higher
 * ordinal is more dangerous, and the pipeline's approval stage compares against
 * it. Do not reorder without auditing ApprovalPolicy.
 */
enum class RiskLevel {
    /** Pure reads with no side effect. Runs automatically. */
    READ_ONLY,

    /** Creates something reversible, e.g. a draft. Approve once or by policy. */
    REVERSIBLE_WRITE,

    /** Leaves the device: fetch, send, post. Always approved in v0.1. */
    EXTERNAL,

    /** Overwrites or deletes. Dry-run plus explicit approval. Not used in v0.1. */
    DESTRUCTIVE,

    /** Money, credentials, permissions. Strong re-auth. Not used in v0.1. */
    SENSITIVE,

    /** Never executes under any circumstance. */
    PROHIBITED;

    val requiresApproval: Boolean
        get() = this >= REVERSIBLE_WRITE && this != PROHIBITED
}
