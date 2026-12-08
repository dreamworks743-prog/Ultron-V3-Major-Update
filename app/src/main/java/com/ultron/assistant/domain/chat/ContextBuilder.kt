package com.ultron.assistant.domain.chat

import com.ultron.assistant.domain.model.GenerationSettings
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.domain.provider.ChatTurn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns stored history into the turns sent to a model, inside a token budget.
 *
 * Budget arithmetic, in order:
 *   total        = min(settings.contextTokens, model.contextTokens)
 *   reserved     = system prompt + maxOutputTokens + RESERVE_SLACK
 *   available    = total - reserved
 *
 * Selection walks backwards from the newest message, which guarantees the
 * current question always survives. Rules that are not negotiable:
 *
 *  - the newest user message is always included, even if it alone exceeds the
 *    budget; it is truncated in the middle rather than dropped, because
 *    silently answering a different question is worse than visible truncation,
 *  - a TOOL result is never included without the assistant turn that requested
 *    it; orphaned tool messages make models hallucinate a second tool call,
 *  - FAILED and PENDING messages are excluded: they are UI state, not history,
 *  - PARTIAL assistant messages are included and marked, so the model knows the
 *    previous answer was cut off instead of assuming it finished.
 */
@Singleton
class ContextBuilder @Inject constructor() {

    data class Result(
        val turns: List<ChatTurn>,
        val estimatedPromptTokens: Int,
        val droppedMessages: Int,
        val truncatedNewest: Boolean,
        val droppedSummary: String? = null
    )

    fun build(
        history: List<Message>,
        settings: GenerationSettings,
        modelContextTokens: Int?
    ): Result {
        val total = minOf(settings.contextTokens, modelContextTokens ?: Int.MAX_VALUE)
        val systemCost = TokenEstimator.estimateMessage(settings.systemPrompt)
        val reserved = systemCost + settings.maxOutputTokens + RESERVE_SLACK
        val available = (total - reserved).coerceAtLeast(MIN_AVAILABLE)

        val eligible = history.filter { it.isEligible() }
        if (eligible.isEmpty()) {
            return Result(emptyList(), systemCost, 0, false)
        }

        val selected = ArrayDeque<Message>()
        var used = 0
        var truncatedNewest = false
        var index = eligible.lastIndex

        // The newest message is mandatory.
        val newest = eligible[index]
        val newestCost = TokenEstimator.estimateMessage(newest.renderContent())
        if (newestCost > available) {
            val kept = truncateMiddle(newest.renderContent(), available)
            selected.addFirst(newest.copy(content = kept))
            truncatedNewest = true
            used = available
        } else {
            selected.addFirst(newest)
            used = newestCost
        }
        index--

        while (index >= 0) {
            val message = eligible[index]
            val cost = TokenEstimator.estimateMessage(message.renderContent())
            if (used + cost > available) break
            selected.addFirst(message)
            used += cost
            index--
        }

        dropOrphanToolTurns(selected)

        val dropped = eligible.size - selected.size
        val summary = if (dropped > 0) summarizeDropped(eligible.take(dropped)) else null
        return Result(
            turns = selected.map { it.toTurn() },
            estimatedPromptTokens = used + systemCost,
            droppedMessages = dropped,
            truncatedNewest = truncatedNewest,
            droppedSummary = summary
        )
    }

    private fun summarizeDropped(dropped: List<Message>): String? {
        if (dropped.isEmpty()) return null
        val highlights = dropped
            .filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT }
            .take(4)
            .mapNotNull { msg ->
                val clean = msg.content.replace(Regex("\\s+"), " ").trim().take(72)
                if (clean.isBlank()) null else "${msg.role.name.lowercase()}: $clean"
            }
        if (highlights.isEmpty()) return null
        return "Earlier conversation summary (${dropped.size} older message(s) trimmed): " +
            highlights.joinToString(" | ").take(340)
    }

    private fun Message.isEligible(): Boolean = when {
        role == MessageRole.SYSTEM -> false // the system prompt is added by the adapter
        state == MessageState.FAILED -> false
        state == MessageState.PENDING -> false
        content.isBlank() && toolCalls.isEmpty() -> false
        else -> true
    }

    private fun Message.renderContent(): String = when {
        state == MessageState.PARTIAL && role == MessageRole.ASSISTANT ->
            content + PARTIAL_SUFFIX
        else -> content
    }

    private fun Message.toTurn(): ChatTurn = ChatTurn(
        role = role,
        content = renderContent(),
        images = emptyList(),
        toolName = if (role == MessageRole.TOOL) toolCalls.firstOrNull()?.toolName else null
    )

    /**
     * Removes leading TOOL turns whose requesting assistant turn was trimmed
     * away, and any assistant turn that proposed tools whose results were
     * trimmed. Runs from the front because trimming only ever removes a prefix.
     */
    private fun dropOrphanToolTurns(selected: ArrayDeque<Message>) {
        while (selected.isNotEmpty() && selected.first().role == MessageRole.TOOL) {
            selected.removeFirst()
        }
        if (selected.isNotEmpty() &&
            selected.first().role == MessageRole.ASSISTANT &&
            selected.first().toolCalls.isNotEmpty() &&
            selected.drop(1).none { it.role == MessageRole.TOOL }
        ) {
            selected.removeFirst()
        }
    }

    /**
     * Keeps the head and the tail of an oversized message. The head carries the
     * instruction, the tail usually carries the question; the middle is the
     * least load-bearing part of a long paste.
     */
    private fun truncateMiddle(text: String, budgetTokens: Int): String {
        val budgetChars = (budgetTokens * 3.6).toInt().coerceAtLeast(400)
        if (text.length <= budgetChars) return text
        val head = (budgetChars * 0.6).toInt()
        val tail = budgetChars - head - TRUNCATION_NOTICE.length
        if (tail <= 0) return text.take(budgetChars)
        return text.take(head) + TRUNCATION_NOTICE + text.takeLast(tail)
    }

    companion object {
        /** Covers tool schema framing and tokenizer drift on the server side. */
        const val RESERVE_SLACK = 256
        const val MIN_AVAILABLE = 512
        const val PARTIAL_SUFFIX = "\n[This reply was cut off before it finished.]"
        const val TRUNCATION_NOTICE = "\n\n[… middle of this message removed to fit the context window …]\n\n"
    }
}
