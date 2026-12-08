package com.ultron.assistant.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.data.memory.HermesMemoryStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class HermesFile { USER, MEMORY, SOUL }

data class HermesUiState(
    val user: String = "",
    val memory: String = "",
    val soul: String = "",
    val autoEvolve: Boolean = true,
    val activeFile: HermesFile = HermesFile.USER,
    val status: String? = null
) {
    fun contentOf(file: HermesFile): String = when (file) {
        HermesFile.USER -> user
        HermesFile.MEMORY -> memory
        HermesFile.SOUL -> soul
    }
}

@HiltViewModel
class HermesViewModel @Inject constructor(
    private val store: HermesMemoryStore
) : ViewModel() {

    private val _state = MutableStateFlow(
        HermesUiState(
            user = store.state.value.user,
            memory = store.state.value.memory,
            soul = store.state.value.soul,
            autoEvolve = store.autoEvolveEnabled
        )
    )
    val state: StateFlow<HermesUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            store.state.collect { s ->
                _state.value = _state.value.copy(user = s.user, memory = s.memory, soul = s.soul)
            }
        }
    }

    fun selectFile(file: HermesFile) {
        _state.value = _state.value.copy(activeFile = file)
    }

    fun setAutoEvolve(enabled: Boolean) {
        store.setAutoEvolve(enabled)
        _state.value = _state.value.copy(autoEvolve = enabled)
    }

    fun save(file: HermesFile, content: String) {
        viewModelScope.launch {
            when (file) {
                HermesFile.USER -> store.replaceUser(content)
                HermesFile.MEMORY -> store.replaceMemory(content)
                HermesFile.SOUL -> store.replaceSoul(content)
            }
            _state.value = _state.value.copy(status = "Saved ${file.name.lowercase()}.md")
        }
    }

    fun reset() {
        viewModelScope.launch {
            store.resetToDefaults()
            _state.value = _state.value.copy(status = "Reset to defaults")
        }
    }

    fun clearStatus() {
        _state.value = _state.value.copy(status = null)
    }
}
