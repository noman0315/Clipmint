package com.example.core.media

import android.content.Context
import java.io.File

/**
 * Central storage helper for ClipMint.
 *
 * - Disposable clipping/working files (source videos, .srt/.vtt files, extracted audio, chunks,
 *   temp renders, and exported ZIP fallbacks) are placed in `Android/media/<package>/...`
 *   so users on Android 10+ can browse and delete them directly in normal File Managers
 *   without needing Shizuku or root (zero extra storage permissions required).
 * - Reusable libraries (sound effects, reactions, music, logos, Pexels/Pixabay B-roll)
 *   stay inside protected app-private `filesDir/<name>_library/` folders and are never deleted
 *   by storage cleanup.
 */
object AppStorage {
    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v")
    private val SUBTITLE_EXTS = setOf("srt", "vtt")
    private val AUDIO_TEMP_EXTS = setOf("flac", "wav", "m4a", "mp3", "aac", "ogg")

    fun mediaRoot(context: Context): File {
        @Suppress("DEPRECATION")
        val extMedia = runCatching { context.externalMediaDirs?.firstOrNull { it != null } }.getOrNull()
        val root = extMedia ?: context.getExternalFilesDir(null) ?: context.filesDir
        return root.apply { mkdirs() }
    }

    fun displayMediaPath(context: Context): String = "Android/media/${context.packageName}/"

    fun runsBaseDir(context: Context): File =
        File(mediaRoot(context), "runs").apply { mkdirs() }

    fun sourcesDir(context: Context): File =
        File(mediaRoot(context), "sources").apply { mkdirs() }

    fun exportsDir(context: Context): File =
        File(mediaRoot(context), "exports").apply { mkdirs() }

    /**
     * Resolves the folder for a run, keeping backwards compatibility with older runs stored
     * under `Android/data/<package>/files/runs/` before v1.2.
     */
    fun resolveRunDir(context: Context, runId: Long): File {
        val folderName = "run_$runId"
        val newDir = File(File(mediaRoot(context), "runs"), folderName)
        if (newDir.exists()) return newDir

        val legacyExt = context.getExternalFilesDir("runs")?.let { File(it, folderName) }
        if (legacyExt != null && legacyExt.exists()) return legacyExt

        val legacyInt = File(File(context.filesDir, "runs"), folderName)
        if (legacyInt.exists()) return legacyInt

        return newDir.apply { mkdirs() }
    }

    fun allSourceDirs(context: Context): List<File> = buildList {
        add(File(mediaRoot(context), "sources"))
        context.getExternalFilesDir("sources")?.let { add(it) }
        add(File(context.filesDir, "sources"))
    }.distinctBy { it.absolutePath }

    fun allRunsBaseDirs(context: Context): List<File> = buildList {
        add(File(mediaRoot(context), "runs"))
        context.getExternalFilesDir("runs")?.let { add(it) }
        add(File(context.filesDir, "runs"))
    }.distinctBy { it.absolutePath }

    /**
     * Returns true only for disposable working files inside a `run_<id>/` folder.
     * Always preserves `clips/`, `broll/`, `transcript*.json`, `highlights.json`, `meta.json`,
     * and `scenes.json`.
     */
    fun isDisposableRunEntry(entry: File): Boolean {
        val name = entry.name.lowercase()
        if (entry.isDirectory) {
            return name == "chunks" || name == "ranking" || name == "tmp"
        }
        val ext = entry.extension.lowercase()
        return when {
            name == "transcript.json" || name == "highlights.json" || name == "meta.json" || name == "scenes.json" -> false
            ext in SUBTITLE_EXTS -> true
            ext == "tmp" || ext == "part" || ext == "ass" -> true
            name.startsWith("audio") && ext in AUDIO_TEMP_EXTS -> true
            name.startsWith("chunk_") && ext in AUDIO_TEMP_EXTS -> true
            name.startsWith("source") && ext in VIDEO_EXTS -> true
            ext in VIDEO_EXTS -> true
            else -> false
        }
    }

    /**
     * Returns true when a cache child should be cleared (protects generated `sfx` sound effects).
     */
    fun shouldClearCacheEntry(entry: File): Boolean =
        entry.name.lowercase() != "sfx"
}
