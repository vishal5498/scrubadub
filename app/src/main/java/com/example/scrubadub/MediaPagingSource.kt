package com.example.scrubadub

import android.content.ContentResolver
import android.content.ContentUris
import android.os.Bundle
import android.provider.MediaStore
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pages through non-trashed images, newest first. Keys are page numbers (0, 1, 2, ...). */
class MediaPagingSource(
    private val contentResolver: ContentResolver,
) : PagingSource<Long, MediaItem>() {

    override suspend fun load(params: LoadParams<Long>): LoadResult<Long, MediaItem> {
        val pageSize = PAGE_SIZE
        val pageNumber = (params.key ?: 0L).coerceAtLeast(0L)
        val offset = pageNumber * pageSize

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.SIZE,
        )

        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Images.Media.IS_TRASHED} = 0")
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Images.Media.DATE_TAKEN} DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, pageSize)
            putInt(ContentResolver.QUERY_ARG_OFFSET, offset.toInt())
        }

        return try {
            val items: List<MediaItem> = withContext(Dispatchers.IO) {
                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    queryArgs,
                    null,
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                    val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                    val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    buildList<MediaItem> {
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idColumn)
                            add(
                                MediaItem(
                                    id = id,
                                    contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                                    dateTaken = cursor.getLong(dateColumn),
                                    size = cursor.getLong(sizeColumn),
                                    displayName = cursor.getString(nameColumn) ?: "",
                                ),
                            )
                        }
                    }
                }
            } ?: return LoadResult.Error(Exception("Failed to query MediaStore images"))

            LoadResult.Page(
                data = items,
                // prevKey lets a refresh that starts mid-list load the newer pages back in.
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
