package com.example.scrubadub

import android.app.Application
import android.content.ContentResolver
import android.content.ContentUris
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class UndoEntry(
    val mediaId: Long,
    val decision: Decision,
)

/** A photo Scrubadub moved to the system trash. [expiresAtMillis] is when Android deletes it for good. */
data class TrashedItem(
    val mediaItem: MediaItem,
    val expiresAtMillis: Long?,
)

/** A favorite. Room is the source of truth; [flaggedInAndroid] says whether MediaStore IS_FAVORITE is set too. */
data class FavoriteItem(
    val mediaItem: MediaItem,
    val flaggedInAndroid: Boolean,
)

/** What MediaStore currently says about one photo. */
private data class MediaStoreState(
    val isTrashed: Boolean,
    val isFavorite: Boolean,
    val expiresAtMillis: Long?,
)

/**
 * Review progress is tracked by media id, not by list position: the current card is the first
 * photo in the paged list whose id is not in [decidedIds]. That way the list can be refreshed
 * (new permission grant, new photos taken, photos removed elsewhere) without losing our place.
 *
 * Decisions live in Room ([DecisionDao]) and every queue below is derived from that table.
 * Trash and favorite changes in MediaStore are made through the system's createTrashRequest /
 * createFavoriteRequest (standard Android, same on every brand); [reconcile] then reads MediaStore
 * back and records in Room what actually happened.
 */
class ReviewViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val contentResolver: ContentResolver = application.contentResolver
    private val decisionDao = ScrubadubDatabase.get(application).decisionDao()

    /** null until the first read from Room completes. */
    private val decisions: StateFlow<List<DecisionEntity>?> = decisionDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Trash expiry per media id, filled in by [reconcile]. */
    private val trashExpiries = MutableStateFlow<Map<Long, Long>>(emptyMap())

    private val reconcileMutex = Mutex()

    private val pager = Pager(
        config = PagingConfig(pageSize = MediaPagingSource.PAGE_SIZE),
        pagingSourceFactory = { MediaPagingSource(contentResolver = contentResolver) },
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

    /** Only decisions not yet carried out in MediaStore can be undone. */
    val undoStack: StateFlow<List<UndoEntry>> = derive { list ->
        list.filter { it.appliedAt == null }.map { UndoEntry(it.mediaId, it.decision) }
    }

    val keptCount: StateFlow<Int> = derive { list -> list.count { it.decision == Decision.KEEP } }

    /** Swiped left, not yet in the system trash. */
    val pendingDeletes: StateFlow<List<MediaItem>> = derive { list ->
        list.filter { it.decision == Decision.DELETE && it.appliedAt == null }.map { it.toMediaItem() }
    }

    /** In the system trash, newest first. */
    val trashedItems: StateFlow<List<TrashedItem>> = combine(decisions, trashExpiries) { list, expiries ->
        list.orEmpty()
            .filter { it.decision == Decision.DELETE && it.appliedAt != null }
            .sortedByDescending { it.appliedAt }
            .map { TrashedItem(it.toMediaItem(), expiries[it.mediaId]) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favorites: StateFlow<List<FavoriteItem>> = derive { list ->
        list.filter { it.decision == Decision.FAVORITE }
            .sortedByDescending { it.decidedAt }
            .map { FavoriteItem(it.toMediaItem(), flaggedInAndroid = it.appliedAt != null) }
    }

    val waitingRoom: StateFlow<List<MediaItem>> = derive { list ->
        list.filter { it.decision == Decision.WAITING_ROOM }.map { it.toMediaItem() }
    }

    fun onCommit(decision: Decision, mediaItem: MediaItem) {
        if (mediaItem.id in decidedIds.value) return
        Log.d(TAG, "decide decision=$decision mediaId=${mediaItem.id}")
        viewModelScope.launch {
            decisionDao.upsert(DecisionEntity.from(mediaItem, decision, decidedAt = System.currentTimeMillis()))
        }
    }

    fun undo() {
        viewModelScope.launch {
            val undone = decisionDao.popLatestUnapplied()
            Log.d(TAG, "undo decision=${undone?.decision} mediaId=${undone?.mediaId}")
        }
    }

    /** Change a pending delete or a favorite to Keep (no MediaStore change). */
    fun keepInstead(mediaId: Long) {
        viewModelScope.launch { decisionDao.setDecision(listOf(mediaId), Decision.KEEP) }
    }

    // ---- MediaStore requests. Each returns the system confirmation to launch, or null. ----

    /** Moves up to [MAX_BATCH] pending deletes to the system trash. */
    fun trashRequest(): IntentSender? =
        mediaStoreRequest(pendingDeletes.value.take(MAX_BATCH).map { it.contentUri }) { uris ->
            MediaStore.createTrashRequest(contentResolver, uris, true).intentSender
        }

    fun restoreRequest(mediaIds: List<Long>): IntentSender? =
        mediaStoreRequest(urisFor(mediaIds)) { uris ->
            MediaStore.createTrashRequest(contentResolver, uris, false).intentSender
        }

    /** Sets Android's favorite flag on favorites that don't have it yet. */
    fun favoriteFlagRequest(): IntentSender? =
        mediaStoreRequest(
            favorites.value.filterNot { it.flaggedInAndroid }.take(MAX_BATCH).map { it.mediaItem.contentUri },
        ) { uris -> MediaStore.createFavoriteRequest(contentResolver, uris, true).intentSender }

    fun unfavoriteFlagRequest(mediaId: Long): IntentSender? =
        mediaStoreRequest(urisFor(listOf(mediaId))) { uris ->
            MediaStore.createFavoriteRequest(contentResolver, uris, false).intentSender
        }

    private fun urisFor(mediaIds: List<Long>): List<Uri> =
        mediaIds.map { ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it) }

    private fun mediaStoreRequest(uris: List<Uri>, create: (List<Uri>) -> IntentSender): IntentSender? {
        if (uris.isEmpty()) return null
        return try {
            create(uris)
        } catch (e: Exception) {
            // Thrown e.g. if a photo was deleted elsewhere; reconcile drops those rows.
            Log.w(TAG, "MediaStore request failed for ${uris.size} items", e)
            reconcile()
            null
        }
    }

    // ---- Reconcile Room with MediaStore ----

    /**
     * Reads trash / favorite state from MediaStore for every Delete and Favorite decision and
     * records it in Room. Run after each system request and whenever the app resumes, so changes
     * made in other apps (restore from a gallery's trash, photo deleted for good) are picked up.
     */
    fun reconcile() {
        viewModelScope.launch {
            reconcileMutex.withLock {
                val rows = decisionDao.getByDecisions(listOf(Decision.DELETE, Decision.FAVORITE))
                if (rows.isEmpty()) {
                    trashExpiries.value = emptyMap()
                    return@withLock
                }
                val states = withContext(Dispatchers.IO) { queryStates(rows.map { it.mediaId }) }
                val now = System.currentTimeMillis()

                val gone = mutableListOf<Long>()
                val nowApplied = mutableListOf<Long>()
                val nowUnapplied = mutableListOf<Long>()
                val restored = mutableListOf<Long>()
                for (row in rows) {
                    val state = states[row.mediaId]
                    if (state == null) {
                        gone += row.mediaId // deleted for good, here or in another app
                        continue
                    }
                    val inMediaStore = if (row.decision == Decision.DELETE) state.isTrashed else state.isFavorite
                    when {
                        inMediaStore && row.appliedAt == null -> nowApplied += row.mediaId
                        !inMediaStore && row.appliedAt != null ->
                            if (row.decision == Decision.DELETE) restored += row.mediaId else nowUnapplied += row.mediaId
                    }
                }
                if (gone.isNotEmpty()) decisionDao.deleteAll(gone)
                if (nowApplied.isNotEmpty()) decisionDao.setApplied(nowApplied, now)
                if (nowUnapplied.isNotEmpty()) decisionDao.setApplied(nowUnapplied, null)
                // Out of the trash again (restored here or in a gallery app): treat as kept.
                if (restored.isNotEmpty()) decisionDao.setDecision(restored, Decision.KEEP)

                trashExpiries.value = states
                    .filterValues { it.isTrashed && it.expiresAtMillis != null }
                    .mapValues { it.value.expiresAtMillis!! }
                Log.d(
                    TAG,
                    "reconcile rows=${rows.size} found=${states.size} gone=${gone.size} applied=${nowApplied.size} " +
                        "unapplied=${nowUnapplied.size} restored=${restored.size}",
                )
            }
        }
    }

    private fun queryStates(mediaIds: List<Long>): Map<Long, MediaStoreState> {
        val result = HashMap<Long, MediaStoreState>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.IS_TRASHED,
            MediaStore.Images.Media.IS_FAVORITE,
            MediaStore.Images.Media.DATE_EXPIRES,
        )
        mediaIds.chunked(QUERY_CHUNK).forEach { chunk ->
            val queryArgs = Bundle().apply {
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${MediaStore.Images.Media._ID} IN (${chunk.joinToString(",") { "?" }})",
                )
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
                // Include trashed items, which MediaStore hides by default.
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            }
            contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, queryArgs, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val trashedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.IS_TRASHED)
                val favoriteColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.IS_FAVORITE)
                val expiresColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_EXPIRES)
                while (cursor.moveToNext()) {
                    result[cursor.getLong(idColumn)] = MediaStoreState(
                        isTrashed = cursor.getInt(trashedColumn) == 1,
                        isFavorite = cursor.getInt(favoriteColumn) == 1,
                        // DATE_EXPIRES is in seconds.
                        expiresAtMillis = if (cursor.isNull(expiresColumn)) null else cursor.getLong(expiresColumn) * 1000,
                    )
                }
            }
        }
        return result
    }

    companion object {
        private const val TAG = "Swipe"

        /** Max photos per system request, to keep the request well under Binder size limits. */
        const val MAX_BATCH = 500

        /** SQLite bound-argument limit is 999 on older versions. */
        private const val QUERY_CHUNK = 500
    }
}
