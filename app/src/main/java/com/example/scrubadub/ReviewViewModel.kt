package com.example.scrubadub

import android.app.Application
import android.content.ContentResolver
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.scrubadub.ui.theme.ThemeChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

/** Reviewed vs. total photos in the library (R2.14, R6.8). Trashed photos count in neither. */
data class ReviewProgress(
    val reviewed: Int,
    val total: Int?,
) {
    val left: Int? get() = total?.let { (it - reviewed).coerceAtLeast(0) }

    val fraction: Float get() = if (total == null || total == 0) 0f else (reviewed.toFloat() / total).coerceIn(0f, 1f)

    val percent: Int get() = (fraction * 100).toInt()
}

/** Numbers on the home screen (R6.1, R6.2). */
data class HomeStats(
    val spaceClearedBytes: Long,
    val favorites: Int,
    val kept: Int,
    val deleted: Int,
    val pendingDeletes: Int,
    val waitingRoom: Int,
    val progress: ReviewProgress,
    /** Total size per box; deleted bytes are [spaceClearedBytes]. */
    val favoritesBytes: Long = 0,
    val keptBytes: Long = 0,
    val waitingRoomBytes: Long = 0,
)

data class SummaryGroup(
    val decision: Decision,
    val count: Int,
    val bytes: Long,
)

/** What happened in one review session (R3.3). [groups] are in the design's order. */
data class SessionSummary(
    val reviewed: Int,
    val groups: List<SummaryGroup>,
)

/**
 * One row of the Start cleaning list (R6.10, R6.11): an album or month, how many of its photos
 * are left to review, and the newest photo or video as its thumbnail.
 */
data class SelectionGroup(
    val selection: ReviewSelection,
    val total: Int,
    val left: Int,
    val thumbnail: MediaItem?,
) {
    val done: Boolean get() = left == 0
}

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
 *
 * Settings ([SettingsDao]) hold the theme, the current session's start time and the
 * Space cleared / deleted counters, which only grow when photos go to trash (R6.1).
 */
class ReviewViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val contentResolver: ContentResolver = application.contentResolver
    private val database = ScrubadubDatabase.get(application)
    private val decisionDao = database.decisionDao()
    private val settingsDao = database.settingsDao()

    /** null until the first read from Room completes. */
    private val decisions: StateFlow<List<DecisionEntity>?> = decisionDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Trash expiry per media id, filled in by [reconcile]. */
    private val trashExpiries = MutableStateFlow<Map<Long, Long>>(emptyMap())

    /** Every non-trashed photo (id, album, date); null until first loaded. */
    private val libraryIndex = MutableStateFlow<List<LibraryItem>?>(null)

    private val reconcileMutex = Mutex()

    init {
        viewModelScope.launch { reconcileMutex.withLock { ensureCounters() } }
    }

    // ---- Settings ----

    /** null until loaded, so the app can wait instead of flashing the wrong theme. */
    val themeChoice: StateFlow<ThemeChoice?> = settingsDao.observe(KEY_THEME)
        .map { ThemeChoice.fromName(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setThemeChoice(choice: ThemeChoice) {
        viewModelScope.launch { settingsDao.put(SettingEntity(KEY_THEME, choice.name)) }
    }

    private fun longSetting(name: String): StateFlow<Long?> = settingsDao.observe(name)
        .map { it?.toLongOrNull() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val sessionStartedAt: StateFlow<Long?> = longSetting(KEY_SESSION_STARTED_AT)
    private val spaceClearedBytes: StateFlow<Long?> = longSetting(KEY_SPACE_CLEARED_BYTES)
    private val deletedCount: StateFlow<Long?> = longSetting(KEY_DELETED_COUNT)

    // ---- Inspect mode (R2.17) ----

    private val _inspecting = MutableStateFlow<MediaItem?>(null)

    /** The photo or video open in inspect mode, shown over every screen; null when closed. */
    val inspecting: StateFlow<MediaItem?> = _inspecting

    fun inspect(item: MediaItem) {
        _inspecting.value = item
    }

    fun closeInspect() {
        _inspecting.value = null
    }

    // ---- Review selection (album or month) ----

    /** The album or month being reviewed; null means the whole library. Survives process death. */
    val reviewSelection: StateFlow<ReviewSelection?> = savedStateHandle
        .getStateFlow<ArrayList<String>?>(KEY_SELECTION, null)
        .map { ReviewSelection.decode(it) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            ReviewSelection.decode(savedStateHandle.get<ArrayList<String>>(KEY_SELECTION)),
        )

    fun setReviewSelection(selection: ReviewSelection) {
        savedStateHandle[KEY_SELECTION] = selection.encode()
    }

    /**
     * The review order of the current album or month (R6.13). Each one remembers its own, in
     * Room; newest first until changed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val sortOrder: StateFlow<SortOrder> = reviewSelection
        .flatMapLatest { observeSortOrder(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SortOrder.NEWEST_FIRST)

    fun setSortOrder(order: SortOrder) {
        val key = sortKey(reviewSelection.value)
        viewModelScope.launch { settingsDao.put(SettingEntity(key, order.name)) }
    }

    // Room re-reads this on every settings write, so only pass on real changes.
    private fun observeSortOrder(selection: ReviewSelection?): Flow<SortOrder> =
        settingsDao.observe(sortKey(selection)).map { SortOrder.fromName(it) }.distinctUntilChanged()

    private fun sortKey(selection: ReviewSelection?): String = KEY_SORT_PREFIX + when (selection) {
        is ReviewSelection.Album -> "album:${selection.bucketId}"
        is ReviewSelection.Month -> "month:${selection.startMillis}"
        null -> "all"
    }

    // ---- Photo list ----

    // Hold back the photo list until saved decisions are loaded, so already-reviewed photos
    // never flash up as the current card on startup. A new selection or order starts a new pager.
    @OptIn(ExperimentalCoroutinesApi::class)
    val pagingFlow: Flow<PagingData<MediaItem>> = flow {
        decisions.filterNotNull().first()
        emitAll(
            reviewSelection.flatMapLatest { selection ->
                observeSortOrder(selection).flatMapLatest { sortOrder ->
                    Pager(
                        config = PagingConfig(pageSize = MediaPagingSource.PAGE_SIZE),
                        pagingSourceFactory = { MediaPagingSource(contentResolver, selection, sortOrder) },
                    ).flow
                }
            },
        )
    }.cachedIn(viewModelScope)

    // ---- Queues derived from Room ----

    private fun <T> derive(transform: (List<DecisionEntity>) -> T): StateFlow<T> =
        decisions
            .map { transform(it.orEmpty()) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, transform(emptyList()))

    val decidedIds: StateFlow<Set<Long>> = derive { list -> list.mapTo(HashSet()) { it.mediaId } }

    /** Only decisions not yet carried out in MediaStore can be undone. */
    val undoStack: StateFlow<List<UndoEntry>> = derive { list ->
        list.filter { it.appliedAt == null }.map { UndoEntry(it.mediaId, it.decision) }
    }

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

    /** Favorites, newest first. Unflagged ones are queued and get flagged at the next Done (R3.2). */
    val favorites: StateFlow<List<FavoriteItem>> = derive { list ->
        list.filter { it.decision == Decision.FAVORITE }
            .sortedByDescending { it.decidedAt }
            .map { FavoriteItem(it.toMediaItem(), flaggedInAndroid = it.appliedAt != null) }
    }

    /** Kept, most recently decided first (R6.6). Includes photos restored from the trash. */
    val kept: StateFlow<List<MediaItem>> = derive { list ->
        list.filter { it.decision == Decision.KEEP }
            .sortedByDescending { it.decidedAt }
            .map { it.toMediaItem() }
    }

    /** Waiting room, oldest first (the order they were sent there). */
    val waitingRoom: StateFlow<List<MediaItem>> = derive { list ->
        list.filter { it.decision == Decision.WAITING_ROOM }.map { it.toMediaItem() }
    }

    /** Whole library, for the home screen (R6.8). */
    val progress: StateFlow<ReviewProgress> = combine(libraryIndex, decidedIds) { index, decided ->
        progressOf(index, decided) { true }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, ReviewProgress(0, null))

    /** The current album or month, for the review header (R2.14). */
    val selectionProgress: StateFlow<ReviewProgress> =
        combine(libraryIndex, decidedIds, reviewSelection) { index, decided, selection ->
            progressOf(index, decided) { selection?.matches(it) ?: true }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, ReviewProgress(0, null))

    private inline fun progressOf(
        index: List<LibraryItem>?,
        decided: Set<Long>,
        include: (LibraryItem) -> Boolean,
    ): ReviewProgress {
        if (index == null) return ReviewProgress(0, null)
        var total = 0
        var reviewed = 0
        for (item in index) {
            if (!include(item)) continue
            total++
            if (item.id in decided) reviewed++
        }
        return ReviewProgress(reviewed, total)
    }

    /** Start cleaning, Album view: most left first, fully reviewed dimmed at the bottom (R6.10). */
    val albumGroups: StateFlow<List<SelectionGroup>?> = combine(libraryIndex, decidedIds) { index, decided ->
        index ?: return@combine null
        index.groupBy { it.bucketId.orEmpty() }
            .map { (bucketId, items) ->
                val name = items.firstNotNullOfOrNull { it.bucketName }?.takeIf { it.isNotBlank() } ?: "Unknown album"
                group(ReviewSelection.Album(bucketId, name), items, decided)
            }
            .sortedWith(compareBy<SelectionGroup> { it.done }.thenByDescending { it.left }.thenBy { it.selection.label })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Start cleaning, Month view: newest first, fully reviewed dimmed at the bottom (R6.11). */
    val monthGroups: StateFlow<List<SelectionGroup>?> = combine(libraryIndex, decidedIds) { index, decided ->
        index ?: return@combine null
        val zone = ZoneId.systemDefault()
        val labelFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
        index.groupBy { YearMonth.from(Instant.ofEpochMilli(it.dateMillis).atZone(zone)) }
            .map { (month, items) ->
                val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                month to group(ReviewSelection.Month(start, end, month.format(labelFormat)), items, decided)
            }
            .sortedWith(compareBy<Pair<YearMonth, SelectionGroup>> { it.second.done }.thenByDescending { it.first })
            .map { it.second }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun group(selection: ReviewSelection, items: List<LibraryItem>, decided: Set<Long>): SelectionGroup {
        val newest = items.maxByOrNull { it.dateMillis }
        return SelectionGroup(
            selection = selection,
            total = items.size,
            left = items.count { it.id !in decided },
            thumbnail = newest?.let {
                MediaItem(
                    id = it.id,
                    contentUri = MediaItem.uriFor(it.id, it.isVideo),
                    dateTaken = it.dateMillis,
                    size = 0,
                    displayName = "",
                    isVideo = it.isVideo,
                )
            },
        )
    }

    val homeStats: StateFlow<HomeStats> = combine(
        decisions,
        progress,
        spaceClearedBytes,
        deletedCount,
    ) { list, progress, space, deleted ->
        val rows = list.orEmpty()
        HomeStats(
            spaceClearedBytes = space ?: 0L,
            favorites = rows.count { it.decision == Decision.FAVORITE },
            kept = rows.count { it.decision == Decision.KEEP },
            deleted = (deleted ?: 0L).toInt(),
            pendingDeletes = rows.count { it.decision == Decision.DELETE && it.appliedAt == null },
            waitingRoom = rows.count { it.decision == Decision.WAITING_ROOM },
            progress = progress,
            favoritesBytes = rows.filter { it.decision == Decision.FAVORITE }.sumOf { it.size },
            keptBytes = rows.filter { it.decision == Decision.KEEP }.sumOf { it.size },
            waitingRoomBytes = rows.filter { it.decision == Decision.WAITING_ROOM }.sumOf { it.size },
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        HomeStats(0L, 0, 0, 0, 0, 0, ReviewProgress(0, null)),
    )

    // ---- Review session and summary ----

    /** Marks the start of a review session, unless one is already running (R3.13). */
    fun ensureSessionStarted() {
        viewModelScope.launch {
            if (settingsDao.get(KEY_SESSION_STARTED_AT) == null) {
                settingsDao.put(SettingEntity(KEY_SESSION_STARTED_AT, System.currentTimeMillis().toString()))
            }
        }
    }

    /**
     * Ends the session (Done) and fixes the summary's time window. The summary stays live within
     * that window, so it reflects undo-free later changes such as Apply delete.
     */
    fun finishSession() {
        val now = System.currentTimeMillis()
        savedStateHandle[KEY_SUMMARY_FROM] = sessionStartedAt.value ?: 0L
        savedStateHandle[KEY_SUMMARY_TO] = now
        viewModelScope.launch { settingsDao.remove(KEY_SESSION_STARTED_AT) }
    }

    val sessionSummary: StateFlow<SessionSummary?> = combine(
        decisions,
        savedStateHandle.getStateFlow<Long?>(KEY_SUMMARY_FROM, null),
        savedStateHandle.getStateFlow<Long?>(KEY_SUMMARY_TO, null),
    ) { list, from, to ->
        if (from == null || to == null) return@combine null
        val rows = list.orEmpty().filter { it.decidedAt in from..to }
        SessionSummary(
            reviewed = rows.size,
            groups = listOf(Decision.KEEP, Decision.DELETE, Decision.FAVORITE, Decision.WAITING_ROOM).map { decision ->
                val inGroup = rows.filter { it.decision == decision }
                SummaryGroup(decision, inGroup.size, inGroup.sumOf { it.size })
            },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ---- Decisions ----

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

    /** Pending deletes back to unreviewed (R3.7 "Remove from queue"). */
    fun removeFromDeleteQueue(mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch { decisionDao.deleteAll(mediaIds) }
    }

    /** Waiting-room swipe mode: keep, delete (queued) or favorite (queued) a waiting-room photo (R4.7). */
    fun decideInWaitingRoom(mediaId: Long, decision: Decision) {
        viewModelScope.launch { decisionDao.setDecisionIfUnapplied(mediaId, decision) }
    }

    /** Undo in waiting-room swipe mode. Ignored if the decision was already carried out in MediaStore. */
    fun returnToWaitingRoom(mediaId: Long) {
        viewModelScope.launch { decisionDao.setDecisionIfUnapplied(mediaId, Decision.WAITING_ROOM) }
    }

    // ---- MediaStore requests. Each returns the system confirmation to launch, or null. ----

    /** Moves pending deletes to the system trash: [mediaIds] if given, else all (up to [MAX_BATCH]). */
    fun trashRequest(mediaIds: List<Long>? = null): IntentSender? {
        val pending = pendingDeletes.value
        val chosen = if (mediaIds == null) pending else pending.filter { it.id in mediaIds.toSet() }
        return mediaStoreRequest(chosen.take(MAX_BATCH).map { it.contentUri }) { uris ->
            MediaStore.createTrashRequest(contentResolver, uris, true).intentSender
        }
    }

    /** Trash request for waiting-room photos (R4.5). Call [onWaitingRoomTrashed] once the user confirms. */
    fun waitingRoomTrashRequest(items: List<MediaItem>): IntentSender? =
        mediaStoreRequest(items.take(MAX_BATCH).map { it.contentUri }) { uris ->
            MediaStore.createTrashRequest(contentResolver, uris, true).intentSender
        }

    /** Records confirmed waiting-room deletes, then reads MediaStore back so they count as trashed. */
    fun onWaitingRoomTrashed(mediaIds: List<Long>) {
        viewModelScope.launch {
            decisionDao.setDecision(mediaIds, Decision.DELETE)
            reconcileNow()
        }
    }

    fun restoreRequest(items: List<MediaItem>): IntentSender? =
        mediaStoreRequest(items.take(MAX_BATCH).map { it.contentUri }) { uris ->
            MediaStore.createTrashRequest(contentResolver, uris, false).intentSender
        }

    /** Sets Android's favorite flag on queued favorites (applied at Done, R3.2). */
    fun favoriteFlagRequest(): IntentSender? =
        mediaStoreRequest(
            favorites.value.filterNot { it.flaggedInAndroid }.take(MAX_BATCH).map { it.mediaItem.contentUri },
        ) { uris -> MediaStore.createFavoriteRequest(contentResolver, uris, true).intentSender }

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

    // ---- Library index ----

    /**
     * Reads id, album and date of every non-trashed photo: the totals behind progress and the
     * Start cleaning counts. Light columns only, so it stays quick on large libraries. Run on resume.
     */
    fun refreshLibraryCount() {
        viewModelScope.launch {
            val index = withContext(Dispatchers.IO) {
                try {
                    queryLibraryIndex()
                } catch (e: Exception) {
                    Log.w(TAG, "library index failed", e)
                    null
                }
            }
            if (index != null) libraryIndex.value = index
        }
    }

    private fun queryLibraryIndex(): List<LibraryItem>? {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
        )
        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, LibraryQuery.BASE_SELECTION)
        }
        return contentResolver.query(LibraryQuery.COLLECTION, projection, queryArgs, null)
            ?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val bucketIdColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
                val bucketNameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                val takenColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
                val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val typeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                ArrayList<LibraryItem>(cursor.count).apply {
                    while (cursor.moveToNext()) {
                        val taken = if (cursor.isNull(takenColumn)) 0L else cursor.getLong(takenColumn)
                        add(
                            LibraryItem(
                                id = cursor.getLong(idColumn),
                                bucketId = cursor.getString(bucketIdColumn),
                                bucketName = cursor.getString(bucketNameColumn),
                                isVideo = LibraryQuery.isVideo(cursor.getInt(typeColumn)),
                                // Same rule as ReviewSelection.Month's SQL.
                                dateMillis = LibraryQuery.dateMillis(taken, cursor.getLong(modifiedColumn)),
                            ),
                        )
                    }
                }
            }
    }

    // ---- Reconcile Room with MediaStore ----

    /**
     * Reads trash / favorite state from MediaStore for every Delete and Favorite decision and
     * records it in Room. Run after each system request and whenever the app resumes, so changes
     * made in other apps (restore from a gallery's trash, photo deleted for good) are picked up.
     */
    fun reconcile() {
        viewModelScope.launch { reconcileNow() }
    }

    private suspend fun reconcileNow() {
        reconcileMutex.withLock {
            val rows = decisionDao.getByDecisions(listOf(Decision.DELETE, Decision.FAVORITE))
            if (rows.isEmpty()) {
                trashExpiries.value = emptyMap()
                return@withLock
            }
            val states = withContext(Dispatchers.IO) { queryStates(rows.map { it.mediaId }) }
            val now = System.currentTimeMillis()

            val gone = mutableListOf<Long>()
            val nowApplied = mutableListOf<DecisionEntity>()
            val nowUnapplied = mutableListOf<Long>()
            val restored = mutableListOf<DecisionEntity>()
            for (row in rows) {
                val state = states[row.mediaId]
                if (state == null) {
                    gone += row.mediaId // deleted for good, here or in another app
                    continue
                }
                val inMediaStore = if (row.decision == Decision.DELETE) state.isTrashed else state.isFavorite
                when {
                    inMediaStore && row.appliedAt == null -> nowApplied += row
                    !inMediaStore && row.appliedAt != null ->
                        if (row.decision == Decision.DELETE) restored += row else nowUnapplied += row.mediaId
                }
            }
            if (gone.isNotEmpty()) decisionDao.deleteAll(gone)
            if (nowApplied.isNotEmpty()) decisionDao.setApplied(nowApplied.map { it.mediaId }, now)
            if (nowUnapplied.isNotEmpty()) decisionDao.setApplied(nowUnapplied, null)
            // Out of the trash again (restored here or in a gallery app): treat as kept.
            if (restored.isNotEmpty()) decisionDao.setDecision(restored.map { it.mediaId }, Decision.KEEP)

            // Space cleared counts at the moment photos go to trash and is not reduced when they
            // are later deleted for good (R6.1). A restore gives the space back, so it is subtracted.
            val trashedNow = nowApplied.filter { it.decision == Decision.DELETE }
            val bytesDelta = trashedNow.sumOf { it.size } - restored.sumOf { it.size }
            val countDelta = trashedNow.size - restored.size
            if (bytesDelta != 0L || countDelta != 0) addToCounters(bytesDelta, countDelta)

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

    /** First run on schema v3: start the counters from what is already in the trash. Call under the mutex. */
    private suspend fun ensureCounters() {
        if (settingsDao.get(KEY_SPACE_CLEARED_BYTES) != null) return
        val trashed = decisionDao.getByDecisions(listOf(Decision.DELETE)).filter { it.appliedAt != null }
        settingsDao.put(SettingEntity(KEY_SPACE_CLEARED_BYTES, trashed.sumOf { it.size }.toString()))
        settingsDao.put(SettingEntity(KEY_DELETED_COUNT, trashed.size.toString()))
    }

    /** Call under the mutex. */
    private suspend fun addToCounters(bytes: Long, count: Int) {
        ensureCounters()
        val currentBytes = settingsDao.get(KEY_SPACE_CLEARED_BYTES)?.toLongOrNull() ?: 0L
        val currentCount = settingsDao.get(KEY_DELETED_COUNT)?.toLongOrNull() ?: 0L
        settingsDao.put(SettingEntity(KEY_SPACE_CLEARED_BYTES, (currentBytes + bytes).coerceAtLeast(0L).toString()))
        settingsDao.put(SettingEntity(KEY_DELETED_COUNT, (currentCount + count).coerceAtLeast(0L).toString()))
    }

    private fun queryStates(mediaIds: List<Long>): Map<Long, MediaStoreState> {
        val result = HashMap<Long, MediaStoreState>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.IS_TRASHED,
            MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.MediaColumns.DATE_EXPIRES,
        )
        mediaIds.chunked(QUERY_CHUNK).forEach { chunk ->
            val queryArgs = Bundle().apply {
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})",
                )
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
                // Include trashed items, which MediaStore hides by default.
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            }
            // Files collection: photos and videos in one query.
            contentResolver.query(LibraryQuery.COLLECTION, projection, queryArgs, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val trashedColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_TRASHED)
                val favoriteColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
                val expiresColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_EXPIRES)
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

        private const val KEY_THEME = "theme"
        private const val KEY_SESSION_STARTED_AT = "session_started_at"
        private const val KEY_SPACE_CLEARED_BYTES = "space_cleared_bytes"
        private const val KEY_DELETED_COUNT = "deleted_count"
        private const val KEY_SUMMARY_FROM = "summary_from"
        private const val KEY_SUMMARY_TO = "summary_to"
        private const val KEY_SORT_PREFIX = "sort:"
        private const val KEY_SELECTION = "review_selection"
    }
}
