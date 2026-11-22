package com.example.mpfor200.tools

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

data class PhotoItem(val uri: Uri, val name: String, val dateAdded: Long)

private fun selection(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
    else "${MediaStore.Images.Media.DATA} LIKE ?"

private fun selectionArgs() =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        arrayOf("Pictures/BlackWhite%")
    else arrayOf("%Pictures/BlackWhite%")

fun countPhotos(ctx: Context): Int {
    var n = 0
    ctx.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Images.Media._ID),
        selection(), selectionArgs(), null
    )?.use { n = it.count }
    return n
}

fun loadPhotos(ctx: Context): List<PhotoItem> {
    val list = mutableListOf<PhotoItem>()
    ctx.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED),
        selection(), selectionArgs(),
        "${MediaStore.Images.Media.DATE_ADDED} DESC"
    )?.use { c ->
        val idC = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        val nC = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
        val dC = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
        while (c.moveToNext()) {
            list.add(
                PhotoItem(
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idC)),
                    c.getString(nC) ?: "IMG",
                    c.getLong(dC)
                )
            )
        }
    }
    return list
}
