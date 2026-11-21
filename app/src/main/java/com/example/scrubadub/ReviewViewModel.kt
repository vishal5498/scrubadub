package com.example.scrubadub

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalPagingApi::class)
data class UndoEntry(
    val mediaId: Long,
    val decision: Decision,
)

class ReviewViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val pager = Pager(
        config = PagingConfig(pageSize = MediaPagingSource.PAGE_SIZE),
        pagingSourceFactory = { MediaPagingSource(contentResolver = application.contentResolver) },
    )

    val pagingFlow: Flow<PagingData<MediaItem>> = pager.flow.cachedIn(viewModelScope)

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _undoStack = MutableStateFlow<List<UndoEntry>>(emptyList())
    val undoStack: StateFlow<List<UndoEntry>> = _undoStack.asStateFlow()

    private val _keptCount = MutableStateFlow(0)
    val keptCount: StateFlow<Int> = _keptCount.asStateFlow()

    private val _pendingDeletes = MutableStateFlow<List<MediaItem>>(emptyList())
    val pendingDeletes: StateFlow<List<MediaItem>> = _pendingDeletes.asStateFlow()

    private val _pendingFavorites = MutableStateFlow<List<MediaItem>>(emptyList())
    val pendingFavorites: StateFlow<List<MediaItem>> = _pendingFavorites.asStateFlow()

    private val _waitingRoom = MutableStateFlow<List<MediaItem>>(emptyList())
    val waitingRoom: StateFlow<List<MediaItem>> = _waitingRoom.asStateFlow()

    fun onCommit(decision: Decision, mediaItem: MediaItem) {
        Log.d("Swipe", "decide decision=$decision mediaId=${mediaItem.id} newIndex=${_currentIndex.value + 1}")
        _undoStack.value = _undoStack.value + UndoEntry(mediaId = mediaItem.id, decision = decision)
        when (decision) {
            Decision.KEEP -> _keptCount.value = _keptCount.value + 1
            Decision.DELETE -> _pendingDeletes.value = _pendingDeletes.value + mediaItem
            Decision.FAVORITE -> _pendingFavorites.value = _pendingFavorites.value + mediaItem
            Decision.WAITING_ROOM -> _waitingRoom.value = _waitingRoom.value + mediaItem
        }
        _currentIndex.value = _currentIndex.value + 1
    }

    fun undo(): Boolean {
        val last = _undoStack.value.lastOrNull() ?: return false
        Log.d("Swipe", "undo decision=${last.decision} newIndex=${_currentIndex.value - 1}")
        _undoStack.value = _undoStack.value.dropLast(1)
        when (last.decision) {
            Decision.KEEP -> _keptCount.value = (_keptCount.value - 1).coerceAtLeast(0)
            Decision.DELETE -> _pendingDeletes.value = _pendingDeletes.value.filter { it.id != last.mediaId }
            Decision.FAVORITE -> _pendingFavorites.value = _pendingFavorites.value.filter { it.id != last.mediaId }
            Decision.WAITING_ROOM -> _waitingRoom.value = _waitingRoom.value.filter { it.id != last.mediaId }
        }
        _currentIndex.value = _currentIndex.value - 1
        return true
    }
}
