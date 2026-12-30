package io.github.rinceyuan.pilot.ui.chat

import io.github.rinceyuan.pilot.data.ChatTurn

enum class QuickPhraseSource {
    SESSION_PINNED,
    AUTO_LEARNED,
    CONTEXT_HINT,
    GLOBAL
}

data class ResolvedQuickPhrase(
    val text: String,
    val source: QuickPhraseSource
) {
    val isSessionSpecific: Boolean
        get() = source != QuickPhraseSource.GLOBAL
}

internal object SessionQuickPhrases {
    private const val MIN_LEN = 2
    private const val MAX_LEN = 24
    private val URL_REGEX = Regex("""(?i)(https?://|www\.)""")
    private val PATH_REGEX = Regex("""([A-Za-z]:\\|\\\\|\.(kt|java|py|js|ts|json|yaml|yml|xml|log|txt|md|apk)\b)""")

    internal fun isCleanShortQuickPhrase(raw: String): Boolean {
        val text = raw.trim()
        if (text.length !in MIN_LEN..MAX_LEN) return false
        if (text.contains('\n') || text.contains('\r')) return false
        if (text.contains("```") || text.contains('{') || text.contains('}')) return false
        if (URL_REGEX.containsMatchIn(text)) return false
        if (PATH_REGEX.containsMatchIn(text)) return false
        if (text.startsWith("/") && text.count { it == '/' } >= 2) return false
        return true
    }

    /**
     * Extracts high-signal short prompts automatically from a session's user turns:
     * - Repeated prompts (count >= 2) are promoted first, sorted by (count desc, recency desc).
     * - If fewer than 3 repeated prompts exist, supplements with up to [maxRecentFallback] most recent
     *   clean short prompts from this session.
     */
    internal fun extractAutoLearnedPhrases(
        turns: List<ChatTurn>,
        maxRepeated: Int = 4,
        maxRecentFallback: Int = 2
    ): List<String> {
        if (turns.isEmpty()) return emptyList()
        data class Stats(val display: String, var count: Int, var lastIndex: Int)
        val statsByNorm = LinkedHashMap<String, Stats>()

        turns.forEachIndexed { idx, turn ->
            val trimmed = turn.userText.trim()
            if (!isCleanShortQuickPhrase(trimmed)) return@forEachIndexed
            val norm = trimmed.lowercase()
            val existing = statsByNorm[norm]
            if (existing != null) {
                existing.count += 1
                existing.lastIndex = idx
            } else {
                statsByNorm[norm] = Stats(display = trimmed, count = 1, lastIndex = idx)
            }
        }
        if (statsByNorm.isEmpty()) return emptyList()

        val repeated = statsByNorm.values
            .filter { it.count >= 2 }
            .sortedWith(compareByDescending<Stats> { it.count }.thenByDescending { it.lastIndex })
            .take(maxRepeated)
            .map { it.display }

        val out = ArrayList<String>(repeated)
        if (out.size < 3 && maxRecentFallback > 0) {
            val repeatedNorms = repeated.mapTo(HashSet()) { it.lowercase() }
            val recentSingle = statsByNorm.values
                .filter { it.count == 1 && it.display.lowercase() !in repeatedNorms }
                .sortedByDescending { it.lastIndex }
                .take(maxRecentFallback)
                .map { it.display }
            out.addAll(recentSingle)
        }
        return out
    }

    /**
     * Composes the per-session quick-reply bar from 3 priority layers:
     * 1. Per-session pinned phrases
     * 2. Auto-learned phrases from this session's turns + lightweight context hints
     * 3. Global fallback phrases
     */
    internal fun resolve(
        turns: List<ChatTurn>,
        globalPhrases: List<String>,
        sessionPinnedPhrases: List<String> = emptyList(),
        hasChangesets: Boolean = false,
        hasPendingPlan: Boolean = false,
        maxCount: Int = 8
    ): List<ResolvedQuickPhrase> {
        val result = ArrayList<ResolvedQuickPhrase>(maxCount)
        val seen = HashSet<String>()

        fun addIfNew(raw: String, source: QuickPhraseSource) {
            if (result.size >= maxCount) return
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return
            if (seen.add(trimmed.lowercase())) {
                result.add(ResolvedQuickPhrase(trimmed, source))
            }
        }

        // Layer 1: Per-session pinned phrases
        sessionPinnedPhrases.forEach { addIfNew(it, QuickPhraseSource.SESSION_PINNED) }

        // Layer 2a: Auto-learned frequent / recent short prompts from this session
        extractAutoLearnedPhrases(turns).forEach { addIfNew(it, QuickPhraseSource.AUTO_LEARNED) }

        // Layer 2b: Lightweight context-aware hints (zero LLM calls)
        if (hasPendingPlan) {
            addIfNew("确认执行", QuickPhraseSource.CONTEXT_HINT)
        }
        if (hasChangesets) {
            addIfNew("跑下测试", QuickPhraseSource.CONTEXT_HINT)
            addIfNew("看下 diff", QuickPhraseSource.CONTEXT_HINT)
        }

        // Layer 3: Global fallback phrases
        globalPhrases.forEach { addIfNew(it, QuickPhraseSource.GLOBAL) }

        return result
    }
}
