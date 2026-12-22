package com.chanuka.fitch.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.chanuka.fitch.data.SavedFile
import com.chanuka.fitch.engine.Site
import java.io.File

/**
 * Copies a finished file into the phone's shared storage through MediaStore:
 * Download/Fitch/<Site>/ for videos and photos (they also show in the Gallery), Music/Fitch/ for audio.
 * No storage permission is needed for this on Android 10 and newer.
 */
class Saver(private val context: Context, private val tree: () -> String? = { null }) {

    fun save(file: File, site: Site, niceName: String): SavedFile {
        val ext = file.extension.lowercase().ifEmpty { "bin" }
        val mime = FileNames.mime(ext)
        // Your own folder; if it was removed or its permission is gone, the normal place is used so nothing is lost.
        tree()?.let { t -> runCatching { return saveToTree(Uri.parse(t), file, site, "${FileNames.safe(niceName)}.$ext", mime) } }
        val audio = mime.startsWith("audio/")
        val folder = if (audio) "${Environment.DIRECTORY_MUSIC}/Fitch" else "${Environment.DIRECTORY_DOWNLOADS}/Fitch/${site.folder}"
        val name = "${FileNames.safe(niceName)}.$ext"
        val collection: Uri = if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: error("The phone's storage refused the file.")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } } ?: error("Could not write the file.")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return SavedFile(uri.toString(), mime, name, file.length(), folder)
    }

    fun delete(saved: SavedFile) {
        val uri = Uri.parse(saved.uri)
        runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
            else context.contentResolver.delete(uri, null, null)
        }
    }

    private fun saveToTree(tree: Uri, file: File, site: Site, name: String, mime: String): SavedFile {
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val folder = child(tree, site.folder) ?: DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, site.folder) ?: root
        val doc = DocumentsContract.createDocument(resolver, folder, mime, name) ?: error("The folder refused the file.")
        try {
            resolver.openOutputStream(doc)?.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } } ?: error("Could not write the file.")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
        return SavedFile(doc.toString(), mime, name, file.length(), "${folderName(tree.toString())}/${site.folder}")
    }

    private fun child(tree: Uri, name: String): Uri? {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return null
    }

    companion object {
        /** "Movies/Fitch" from a folder address, to show in the app. */
        fun folderName(tree: String): String = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').ifEmpty { "Phone storage" } }.getOrDefault("Your folder")
    }
}

object FileNames {
    /** A short file name with no characters that phones or computers reject. */
    fun safe(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}#%{}^~\[\]`]"""), " ")
            .replace(Regex("""\s+"""), " ").trim().trim('.')
        return cleaned.take(90).trim().ifEmpty { "Fitch download" }
    }

    fun mime(ext: String): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "gif" -> "image/gif"
        "vtt" -> "text/vtt"
        "srt" -> "application/x-subrip"
        else -> "application/octet-stream"
    }

    /** File extension from a direct link like https://…/abc_n.jpg?stp=… */
    fun extFromUrl(url: String, isVideo: Boolean): String {
        val path = url.substringBefore('?').substringAfterLast('/')
        val ext = path.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("jpg", "jpeg", "png", "webp", "heic", "mp4", "mov", "webm", "gif")) ext else if (isVideo) "mp4" else "jpg"
    }
}
