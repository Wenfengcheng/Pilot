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

    /** At most this many phrases are learned from a session's own history. */
    internal const val MAX_LEARNED = 2

    /**
     * Extracts high-signal short prompts automatically from a session's user turns, at most [max]:
     * repeated prompts (count >= 2) first, sorted by (count desc, recency desc), then the most recent
     * single-use clean short prompts. Prompts in [exclude] (lowercase: removed by the user, or already
     * pinned / global) are skipped.
     */
    internal fun extractAutoLearnedPhrases(
        turns: List<ChatTurn>,
        max: Int = MAX_LEARNED,
        exclude: Set<String> = emptySet()
    ): List<String> {
        if (turns.isEmpty() || max <= 0) return emptyList()
        data class Stats(val display: String, var count: Int, var lastIndex: Int)
        val statsByNorm = LinkedHashMap<String, Stats>()

        turns.forEachIndexed { idx, turn ->
            val trimmed = turn.userText.trim()
            if (!isCleanShortQuickPhrase(trimmed)) return@forEachIndexed
            val norm = trimmed.lowercase()
            if (norm in exclude) return@forEachIndexed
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
        val recentSingle = statsByNorm.values
            .filter { it.count == 1 }
            .sortedByDescending { it.lastIndex }
        return (repeated + recentSingle).take(max).map { it.display }
    }

    /**
     * Composes the per-session quick-reply bar, the phrases the user chose first and in their order:
     * 1. Per-session pinned phrases (and 确认执行 while a plan waits)
     * 2. Global phrases
     * 3. At most [SessionQuickPhrases.MAX_LEARNED] phrases learned from this session, minus [hiddenLearned]
     * 4. Lightweight context hints
     */
    internal fun resolve(
        turns: List<ChatTurn>,
        globalPhrases: List<String>,
        sessionPinnedPhrases: List<String> = emptyList(),
        hasChangesets: Boolean = false,
        hasPendingPlan: Boolean = false,
        hiddenLearned: Set<String> = emptySet(),
        maxCount: Int = 14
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

        sessionPinnedPhrases.forEach { addIfNew(it, QuickPhraseSource.SESSION_PINNED) }
        if (hasPendingPlan) addIfNew("确认执行", QuickPhraseSource.CONTEXT_HINT)
        globalPhrases.forEach { addIfNew(it, QuickPhraseSource.GLOBAL) }
        // Learned ones never repeat a chosen phrase, so they always get their slots.
        val chosen = (sessionPinnedPhrases + globalPhrases).mapTo(HashSet()) { it.trim().lowercase() }
        extractAutoLearnedPhrases(turns, exclude = hiddenLearned + chosen).forEach { addIfNew(it, QuickPhraseSource.AUTO_LEARNED) }
        if (hasChangesets) {
            addIfNew("跑下测试", QuickPhraseSource.CONTEXT_HINT)
            addIfNew("看下 diff", QuickPhraseSource.CONTEXT_HINT)
        }

        return result
    }
}
