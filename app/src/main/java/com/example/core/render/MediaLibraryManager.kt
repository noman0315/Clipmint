package com.example.core.render

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream

data class ReactionPreset(val emoji: String, val label: String)

/**
 * Local, zero-permission media libraries for Background Music folders,
 * Custom Sound Effects (auto-selected by cue type), and Reaction stickers/images.
 */
object MediaLibraryManager {

    val BUILT_IN_FONTS = listOf(
        "Montserrat Black",
        "Anton",
        "Bebas Neue",
        "Poppins Black",
        "Archivo Black",
        "Lilita One",
        "Luckiest Guy",
        "Bangers",
        "Permanent Marker",
        "Bungee"
    )

    val SPOKEN_WORD_COLORS = listOf(
        "FFE14D" to "Yellow",
        "4DFF7C" to "Green",
        "00E5FF" to "Cyan",
        "FF4D6D" to "Pink",
        "FF9F1C" to "Orange",
        "C77DFF" to "Purple",
        "FFFFFF" to "White"
    )

    val OTHER_WORD_COLORS = listOf(
        "FFFFFF" to "White",
        "E2E8F0" to "Light Grey",
        "FFE14D" to "Yellow",
        "94A3B8" to "Muted",
        "111827" to "Dark"
    )

    val REACTION_PRESETS = listOf(
        ReactionPreset("", "None"),
        ReactionPreset("🔥", "Fire"),
        ReactionPreset("😱", "Shock"),
        ReactionPreset("😂", "Laugh"),
        ReactionPreset("💯", "Facts"),
        ReactionPreset("🤯", "Mindblown"),
        ReactionPreset("💀", "Dead"),
        ReactionPreset("🏆", "W"),
        ReactionPreset("👀", "Look")
    )

    private val AUDIO_EXTS = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac")
    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif")
    private val VIDEO_EXTS = setOf("mp4", "webm", "mov", "mkv")

    fun musicDir(context: Context): File = File(context.filesDir, "music_library").apply { mkdirs() }
    fun sfxDir(context: Context): File = File(context.filesDir, "sfx_library").apply { mkdirs() }
    fun reactionDir(context: Context): File = File(context.filesDir, "reaction_library").apply { mkdirs() }
    fun logoDir(context: Context): File = File(context.filesDir, "logo_library").apply { mkdirs() }
    fun brollDir(context: Context): File = File(context.filesDir, "broll_library").apply { mkdirs() }

    fun listMusicTracks(context: Context): List<File> =
        musicDir(context).listFiles()?.filter { it.isFile && it.extension.lowercase() in AUDIO_EXTS }
            ?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun listCustomSfx(context: Context): List<File> =
        sfxDir(context).listFiles()?.filter { it.isFile && it.extension.lowercase() in AUDIO_EXTS }
            ?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun listReactionImages(context: Context): List<File> =
        reactionDir(context).listFiles()?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXTS }
            ?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun listLogos(context: Context): List<File> =
        logoDir(context).listFiles()?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXTS }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun listBRollVideos(context: Context): List<File> =
        brollDir(context).listFiles()?.filter { it.isFile && it.extension.lowercase() in VIDEO_EXTS }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun musicVolumeForLevel(level: String): Float = when (level.lowercase()) {
        "off", "" -> 0f
        "low" -> 0.10f
        "high" -> 0.35f
        else -> 0.20f // medium
    }

    /**
     * Imports all audio files from a SAF document tree folder into filesDir/music_library/.
     */
    fun importMusicFolder(context: Context, treeUri: Uri): Int {
        val dir = musicDir(context)
        var imported = 0
        try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: "track_${imported}.mp3"
                    val mime = cursor.getString(mimeIdx).orEmpty()
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (mime.startsWith("audio/") || ext in AUDIO_EXTS) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                        val dest = File(dir, safeName)
                        if (copyUri(context, docUri, dest)) imported++
                    }
                }
            }
        } catch (_: Exception) {
            // Return count imported so far
        }
        return imported
    }

    fun importAudioToLibrary(context: Context, uri: Uri, targetDir: File, prefix: String): File? {
        val name = "${prefix}_${System.currentTimeMillis() % 100000}.mp3"
        val dest = File(targetDir, name)
        return if (copyUri(context, uri, dest)) dest else null
    }

    fun importSfxToLibrary(context: Context, uri: Uri, kindTag: String): File? {
        val safeTag = kindTag.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "sfx" }
        val dest = File(sfxDir(context), "${safeTag}_${System.currentTimeMillis() % 100000}.wav")
        return if (copyUri(context, uri, dest)) dest else null
    }

    fun importReactionToLibrary(context: Context, uri: Uri): File? {
        val dest = File(reactionDir(context), "react_${System.currentTimeMillis() % 100000}.png")
        return if (copyUri(context, uri, dest)) dest else null
    }

    fun importLogoToLibrary(context: Context, uri: Uri): File? {
        val dest = File(logoDir(context), "logo_${System.currentTimeMillis() % 100000}.png")
        return if (copyUri(context, uri, dest)) dest else null
    }

    /**
     * Auto-selects a matching custom SFX file from filesDir/sfx_library/ based on cue kind,
     * falling back cleanly to ClipMint's synthesized WAV SFX generator when none is imported.
     */
    fun resolveSfxFile(context: Context, cueKind: String, useCustomAuto: Boolean): File {
        if (useCustomAuto) {
            val all = listCustomSfx(context)
            if (all.isNotEmpty()) {
                val exact = all.firstOrNull { it.name.lowercase().contains(cueKind.lowercase()) }
                if (exact != null) return exact
                // Otherwise pick deterministically by cue hash so edits get variety
                return all[(cueKind.hashCode().let { if (it < 0) -it else it }) % all.size]
            }
        }
        return SfxGenerator.getOrCreateSfx(context, cueKind)
    }

    private fun copyUri(context: Context, uri: Uri, dest: File): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out, 64 * 1024) }
            } ?: return false
            dest.exists() && dest.length() > 0L
        } catch (_: Exception) {
            false
        }
    }
}
