package com.example.scrubadub

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class UndoEntry(
    val mediaId: Long,
    val decision: Decision,
)

/**
 * Review progress is tracked by media id, not by list position: the current card is the first
 * photo in the paged list whose id is not in [decidedIds]. That way the list can be refreshed
 * (new permission grant, new photos taken, photos removed elsewhere) without losing our place.
 *
 * Decisions live in Room ([DecisionDao]); every queue below is derived from that table, so they
 * survive the app being closed.
 */
class ReviewViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val decisionDao = ScrubadubDatabase.get(application).decisionDao()

    /** null until the first read from Room completes. */
    private val decisions: StateFlow<List<DecisionEntity>?> = decisionDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val pager = Pager(
        config = PagingConfig(pageSize = MediaPagingSource.PAGE_SIZE),
        pagingSourceFactory = { MediaPagingSource(contentResolver = application.contentResolver) },
    )

    // Hold back the photo list until saved decisions are loaded, so already-reviewed photos
    // never flash up as the current card on startup.
    val pagingFlow: Flow<PagingData<MediaItem>> = flow {
        decisions.filterNotNull().first()
        emitAll(pager.flow)
    }.cachedIn(viewModelScope)

    private fun <T> derive(transform: (List<DecisionEntity>) -> T): StateFlow<T> =
        decisions
            .map { transform(it.orEmpty()) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, transform(emptyList()))

    val decidedIds: StateFlow<Set<Long>> = derive { list -> list.mapTo(HashSet()) { it.mediaId } }

    val undoStack: StateFlow<List<UndoEntry>> = derive { list -> list.map { UndoEntry(it.mediaId, it.decision) } }

    val keptCount: StateFlow<Int> = derive { list -> list.count { it.decision == Decision.KEEP } }

    val pendingDeletes: StateFlow<List<MediaItem>> = derive { it.itemsFor(Decision.DELETE) }

    val pendingFavorites: StateFlow<List<MediaItem>> = derive { it.itemsFor(Decision.FAVORITE) }

    val waitingRoom: StateFlow<List<MediaItem>> = derive { it.itemsFor(Decision.WAITING_ROOM) }

    fun onCommit(decision: Decision, mediaItem: MediaItem) {
        if (mediaItem.id in decidedIds.value) return
        Log.d("Swipe", "decide decision=$decision mediaId=${mediaItem.id}")
        viewModelScope.launch {
            decisionDao.upsert(DecisionEntity.from(mediaItem, decision, decidedAt = System.currentTimeMillis()))
        }
    }

    fun undo() {
        viewModelScope.launch {
            val undone = decisionDao.popLatest()
            Log.d("Swipe", "undo decision=${undone?.decision} mediaId=${undone?.mediaId}")
        }
    }
}

private fun List<DecisionEntity>.itemsFor(decision: Decision): List<MediaItem> =
    filter { it.decision == decision }.map { it.toMediaItem() }
