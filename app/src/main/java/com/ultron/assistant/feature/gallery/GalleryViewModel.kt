package com.ultron.assistant.feature.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.domain.gallery.GalleryImage
import com.ultron.assistant.domain.gallery.MediaStoreGalleryHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GalleryUiState(
    val images: List<GalleryImage> = emptyList(),
    val loading: Boolean = false,
    val message: String? = null
)

@HiltViewModel
class GalleryViewModel @Inject constructor(
    private val helper: MediaStoreGalleryHelper
) : ViewModel() {

    private val _state = MutableStateFlow(GalleryUiState())
    val state: StateFlow<GalleryUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        _state.value = _state.value.copy(loading = true)
        viewModelScope.launch {
            val images = helper.queryGallery()
            _state.value = GalleryUiState(images = images, loading = false)
        }
    }

    fun delete(image: GalleryImage) {
        viewModelScope.launch {
            val ok = helper.delete(image.uri)
            _state.value = _state.value.copy(
                message = if (ok) "Deleted ${image.displayName}" else "Could not delete image"
            )
            refresh()
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }
}
