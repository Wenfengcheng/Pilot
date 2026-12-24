package io.github.rinceyuan.pilot.data

/** `x-copilot/session` operation `getSessionUsage`: AI credits consumed by the session so far. */
data class SessionCreditsUsage(
    val aiCreditsStatus: String? = null,
    val totalNanoAiu: Double? = null
) {
    /** 1 AIU = 1e9 nano AIU; GitHub surfaces AIU as "AI credits". */
    val credits: Double? get() = totalNanoAiu?.div(1_000_000_000.0)
}

data class AutoTierOption(
    /** Tier id sent as the `auto` model's `autoTier` config (e.g. `balance`, `hydrafusion`). */
    val id: String,
    /** Routing family: `auto` or `fusion`. */
    val type: String,
    val displayName: String,
    val description: String = "",
    val enabled: Boolean = true,
    val pickerVisible: Boolean = true,
    val disabledReason: String? = null,
    val statusMessage: String? = null,
    val promoMessage: String? = null,
    val discountPercent: Int? = null,
    val showPromoBanner: Boolean = false
)

/** `x-copilot/session` operation `getAutoTiers`: account-bound tiers the `auto` model can route with. */
data class AutoTiersInfo(
    val defaultTier: String? = null,
    val tiers: List<AutoTierOption> = emptyList()
)

/** Extra `createSession` config resolved via `resolveSessionConfig` (target / branch / image generation). */
data class CreateSessionExtras(
    /** `workspace` (bind the directory) or `worktree` (fresh git worktree). */
    val target: String = "workspace",
    /** Ref from `sessionConfigCompletions` for `checkoutBranch`, e.g. `refs/heads/main`. */
    val checkoutBranch: String? = null,
    val imageGeneration: Boolean = false
)

/** One `sessionConfigCompletions` item. */
data class ConfigCompletionItem(val value: String, val label: String, val description: String = "")

/** Entry of the host terminal catalogue (`root/terminalsChanged`) or a background shell. */
data class TerminalInfo(
    val uri: String,
    val title: String,
    val running: Boolean = true,
    val ownedByClientId: String? = null
)

/** Live view of one subscribed `ahp-terminal:` channel. */
data class TerminalViewState(
    val uri: String? = null,
    val title: String = "",
    val output: String = "",
    val running: Boolean = true,
    val exitCode: Int? = null,
    val claimClientId: String? = null,
    val claimKind: String? = null,
    val error: String? = null
)

data class AutomationRunInfo(
    val uri: String,
    val status: String,
    val createdAt: String? = null,
    val completedAt: String? = null,
    val origin: String? = null,
    val primarySession: String? = null
)

data class AutomationInfo(
    val uri: String,
    val title: String,
    val prompt: String = "",
    val enabled: Boolean = true,
    val nextRunAt: String? = null,
    val runCount: Int? = null,
    val triggerSummary: String = "",
    val operations: Set<String> = emptySet(),
    val runs: List<AutomationRunInfo> = emptyList()
)

data class AutomationsState(
    val subscribed: Boolean = false,
    val loading: Boolean = false,
    val entries: List<AutomationInfo> = emptyList(),
    val error: String? = null
)
