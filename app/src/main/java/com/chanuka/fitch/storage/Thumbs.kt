package com.chanuka.fitch.storage

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import com.chanuka.fitch.data.SavedFile
import java.io.File

/** Small pictures of finished downloads, kept on the phone: links to Instagram and Facebook pictures stop working after a while. */
object Thumbs {
    private fun dir(context: Context) = File(context.filesDir, "thumbs").apply { mkdirs() }
    private fun file(context: Context, id: Long) = File(dir(context), "$id.jpg")

    /** A picture of the saved file itself, or null (sound, or a type Android can't show). */
    fun of(context: Context, saved: SavedFile, side: Int): Bitmap? =
        if (saved.mime.startsWith("image/") || saved.mime.startsWith("video/"))
            runCatching { context.contentResolver.loadThumbnail(Uri.parse(saved.uri), Size(side, side), null) }.getOrNull()
        else null

    /** Returns the address of the kept picture, or null when none could be made. */
    suspend fun keep(context: Context, id: Long, saved: SavedFile?, remote: String?, userAgent: String): String? {
        val to = file(context, id)
        val made = saved?.let { of(context, it, 640) }
        if (made != null) runCatching { to.outputStream().use { made.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
        else if (remote?.startsWith("https://") == true) runCatching { DirectDownload.fetch(remote, to, userAgent) { _, _ -> } }
        return if (to.length() > 0) Uri.fromFile(to).toString() else null
    }

    fun delete(context: Context, id: Long) { file(context, id).delete() }
    fun wipe(context: Context) { dir(context).deleteRecursively() }
}
