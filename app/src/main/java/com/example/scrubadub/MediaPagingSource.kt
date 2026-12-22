package com.example.scrubadub

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the review screen covers (R6.9 to R6.12): one album or one month, in a [SortOrder].
 * An item's date is [LibraryQuery.DATE_SQL]: date taken, else date modified.
 */
sealed interface ReviewSelection {
    /** Shown in the review header and the Start cleaning list. */
    val label: String

    /** MediaStore filter, combined with "not trashed" by [MediaPagingSource]. */
    fun sqlSelection(): Pair<String, Array<String>>

    /** Same rule as [sqlSelection], for photos already in memory. */
    fun matches(item: LibraryItem): Boolean

    /** Encoded for SavedStateHandle. */
    fun encode(): ArrayList<String>

    data class Album(val bucketId: String, override val label: String) : ReviewSelection {
        override fun sqlSelection() = "${MediaStore.MediaColumns.BUCKET_ID} = ?" to arrayOf(bucketId)

        override fun matches(item: LibraryItem) = item.bucketId == bucketId

        override fun encode() = arrayListOf(KIND_ALBUM, bucketId, "", label)
    }

    /** [startMillis] inclusive, [endMillis] exclusive, local time. */
    data class Month(val startMillis: Long, val endMillis: Long, override val label: String) : ReviewSelection {
        // CAST: selection args bind as text, and an expression (unlike a column) has no numeric
        // affinity, so without it SQLite compares number with text and nothing matches (seen on Samsung).
        override fun sqlSelection(): Pair<String, Array<String>> =
            "${LibraryQuery.DATE_SQL} >= CAST(? AS INTEGER) AND ${LibraryQuery.DATE_SQL} < CAST(? AS INTEGER)" to
                arrayOf(startMillis.toString(), endMillis.toString())

        override fun matches(item: LibraryItem) = item.dateMillis in startMillis until endMillis

        override fun encode() = arrayListOf(KIND_MONTH, startMillis.toString(), endMillis.toString(), label)
    }

    companion object {
        private const val KIND_ALBUM = "album"
        private const val KIND_MONTH = "month"

        fun decode(encoded: List<String>?): ReviewSelection? {
            if (encoded == null || encoded.size != 4) return null
            val (kind, a, b, label) = encoded
            return when (kind) {
                KIND_ALBUM -> Album(a, label)
                KIND_MONTH -> {
                    val start = a.toLongOrNull() ?: return null
                    val end = b.toLongOrNull() ?: return null
                    Month(start, end, label)
                }
                else -> null
            }
        }
    }
}

/** Review order by date within a selection (R6.13). */
enum class SortOrder(val label: String, val sql: String) {
    NEWEST_FIRST("Date: newest", "DESC"),
    OLDEST_FIRST("Date: oldest", "ASC");

    companion object {
        fun fromName(name: String?): SortOrder = entries.firstOrNull { it.name == name } ?: NEWEST_FIRST
    }
}

/** Photos and videos together: MediaStore's Files collection, filtered by media type. */
object LibraryQuery {
    val COLLECTION: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /** Images and videos only (no audio, documents or other files), not trashed. */
    val BASE_SELECTION =
        "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (" +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})" +
            " AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"

    fun isVideo(mediaType: Int) = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO

    /**
     * An item's date in millis: DATE_TAKEN, else DATE_MODIFIED (seconds). Apps like WhatsApp strip
     * the date taken, and DATE_ADDED is when the file reached this phone (a phone transfer puts the
     * whole library in one month); DATE_MODIFIED keeps the original date, as Samsung Gallery shows.
     */
    val DATE_SQL =
        "(CASE WHEN ${MediaStore.MediaColumns.DATE_TAKEN} > 0 THEN ${MediaStore.MediaColumns.DATE_TAKEN}" +
            " ELSE ${MediaStore.MediaColumns.DATE_MODIFIED} * 1000 END)"

    /** Same rule as [DATE_SQL], for a row already read. */
    fun dateMillis(taken: Long, modifiedSeconds: Long): Long = if (taken > 0) taken else modifiedSeconds * 1000
}

/** One photo or video in the library index used for the Start cleaning counts and progress. */
data class LibraryItem(
    val id: Long,
    val bucketId: String?,
    val bucketName: String?,
    val isVideo: Boolean,
    /** [LibraryQuery.dateMillis]: date taken, else date modified. Millis. */
    val dateMillis: Long,
)

/**
 * Pages through non-trashed photos and videos together by date in [sortOrder], limited to
 * [selection] when given.
 * Keys are page numbers (0, 1, 2, ...).
 */
class MediaPagingSource(
    private val contentResolver: ContentResolver,
    private val selection: ReviewSelection? = null,
    private val sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
) : PagingSource<Long, MediaItem>() {

    override suspend fun load(params: LoadParams<Long>): LoadResult<Long, MediaItem> {
        val pageSize = PAGE_SIZE
        val pageNumber = (params.key ?: 0L).coerceAtLeast(0L)
        val offset = pageNumber * pageSize

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.SIZE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
        )

        val base = LibraryQuery.BASE_SELECTION
        val (where, whereArgs) = selection?.sqlSelection()
            ?.let { (sql, args) -> "$base AND ($sql)" to args }
            ?: (base to emptyArray())

        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
            if (whereArgs.isNotEmpty()) putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, whereArgs)
            putString(
                ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                "${LibraryQuery.DATE_SQL} ${sortOrder.sql}, ${MediaStore.MediaColumns._ID} ${sortOrder.sql}",
            )
            putInt(ContentResolver.QUERY_ARG_LIMIT, pageSize)
            putInt(ContentResolver.QUERY_ARG_OFFSET, offset.toInt())
        }

        return try {
            val items: List<MediaItem> = withContext(Dispatchers.IO) {
                contentResolver.query(LibraryQuery.COLLECTION, projection, queryArgs, null)?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
                    val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                    val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val typeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                    val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
                    val widthColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
                    val heightColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
                    buildList<MediaItem> {
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idColumn)
                            val isVideo = LibraryQuery.isVideo(cursor.getInt(typeColumn))
                            add(
                                MediaItem(
                                    id = id,
                                    contentUri = MediaItem.uriFor(id, isVideo),
                                    dateTaken = LibraryQuery.dateMillis(cursor.getLong(dateColumn), cursor.getLong(modifiedColumn)),
                                    size = cursor.getLong(sizeColumn),
                                    displayName = cursor.getString(nameColumn) ?: "",
                                    isVideo = isVideo,
                                    durationMs = cursor.getLong(durationColumn),
                                    width = cursor.getInt(widthColumn),
                                    height = cursor.getInt(heightColumn),
                                ),
                            )
                        }
                    }
                }
            } ?: return LoadResult.Error(Exception("Failed to query MediaStore"))

            LoadResult.Page(
                data = items,
                // prevKey lets a refresh that starts mid-list load the earlier pages back in.
                prevKey = if (pageNumber > 0) pageNumber - 1 else null,
                nextKey = if (items.size < pageSize) null else pageNumber + 1,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Long, MediaItem>): Long? {
        return state.anchorPosition?.let { position ->
            state.closestPageToPosition(position)?.prevKey?.plus(1)
                ?: state.closestPageToPosition(position)?.nextKey?.minus(1)
        }
    }

    companion object {
        const val PAGE_SIZE = 50
    }
}
