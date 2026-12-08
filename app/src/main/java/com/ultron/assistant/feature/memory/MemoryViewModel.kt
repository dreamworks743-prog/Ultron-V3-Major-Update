package com.ultron.assistant.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.domain.repository.ConversationRepository
import com.ultron.assistant.domain.repository.MemoryCategory
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MemoryUiState(
    val selectedCategory: String = "all",
    val searchQuery: String = "",
    val allMemories: List<UserMemory> = emptyList(),
    val visibleMemories: List<UserMemory> = emptyList(),
    val conversationCount: Int = 0
)

sealed interface MemoryAction {
    data class SelectCategory(val category: String) : MemoryAction
    data class UpdateSearch(val query: String) : MemoryAction
    data class AddMemory(val content: String, val category: String) : MemoryAction
    data class ForgetMemory(val id: String) : MemoryAction
}

@HiltViewModel
class MemoryViewModel @Inject constructor(
    private val userMemories: UserMemoryRepository,
    private val conversations: ConversationRepository
) : ViewModel() {

    private val localFilter = MutableStateFlow("all" to "")

    val state: StateFlow<MemoryUiState> = combine(
        userMemories.observeAll(),
        conversations.observeAll(),
        localFilter
    ) { memories, convos, (category, query) ->
        val cleanQuery = query.trim().lowercase()
        val filtered = memories.filter { mem ->
            val catMatch = category == "all" || mem.category.equals(category, ignoreCase = true)
            val textMatch = cleanQuery.isBlank() ||
                mem.content.lowercase().contains(cleanQuery) ||
                mem.key.lowercase().contains(cleanQuery) ||
                mem.category.lowercase().contains(cleanQuery)
            catMatch && textMatch
        }
        MemoryUiState(
            selectedCategory = category,
            searchQuery = query,
            allMemories = memories,
            visibleMemories = filtered,
            conversationCount = convos.size
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        MemoryUiState()
    )

    fun onAction(action: MemoryAction) {
        when (action) {
            is MemoryAction.SelectCategory ->
                localFilter.update { action.category to it.second }
            is MemoryAction.UpdateSearch ->
                localFilter.update { it.first to action.query }
            is MemoryAction.AddMemory -> viewModelScope.launch {
                val content = action.content.trim()
                if (content.isNotBlank()) {
                    val importance = if (action.category == MemoryCategory.LEARNED_RULE) 5 else 4
                    userMemories.remember(
                        content = content,
                        category = action.category,
                        importance = importance,
                        provenance = "user"
                    )
                }
            }
            is MemoryAction.ForgetMemory -> viewModelScope.launch {
                userMemories.forgetById(action.id)
            }
        }
    }
}
