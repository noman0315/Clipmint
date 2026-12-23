package com.example.core.render

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32

/**
 * Installs bundled caption TTF fonts from `assets/fonts/` into `filesDir/fonts/`
 * (copying only when missing or changed), writes a minimal fontconfig `fonts.conf`
 * pointing to `filesDir/fonts` and `/system/fonts`, and builds properly escaped
 * FFmpeg `subtitles` filter expressions with `fontsdir=`.
 */
object CaptionFontManager {
    private const val ASSETS_FONTS_DIR = "fonts"
    private const val FONTCONFIG_FILE_NAME = "fonts.conf"
    private const val FONT_EXTENSIONS = "ttf,otf"

    @Volatile
    private var lastVerifiedStamp: String? = null

    fun fontsDir(context: Context): File = File(context.filesDir, "fonts")

    fun fontsConfFile(context: Context): File = File(context.filesDir, FONTCONFIG_FILE_NAME)

    fun fontCacheDir(context: Context): File = File(context.cacheDir, "fontconfig")

    /**
     * Copies bundled TTF/OTF files from `assets/fonts/` to `filesDir/fonts/` only if
     * missing or changed, and writes a minimal `fonts.conf` pointing to both
     * `filesDir/fonts` and `/system/fonts`.
     */
    @Synchronized
    fun ensureFontsInstalled(context: Context): File {
        val appCtx = context.applicationContext
        val dir = fontsDir(appCtx).apply { mkdirs() }
        val cache = fontCacheDir(appCtx).apply { mkdirs() }
        val confFile = fontsConfFile(appCtx)

        val assetNames = try {
            appCtx.assets.list(ASSETS_FONTS_DIR)
                ?.filter { name ->
                    val ext = name.substringAfterLast('.', "").lowercase()
                    ext == "ttf" || ext == "otf"
                }
                ?.sorted()
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }

        val currentStamp = "${dir.absolutePath}|${assetNames.joinToString(",")}"
        val allExist = assetNames.isNotEmpty() && assetNames.all { File(dir, it).let { f -> f.exists() && f.length() > 0L } }
        if (currentStamp == lastVerifiedStamp && allExist && confFile.exists() && confFile.length() > 0L) {
            return dir
        }

        val assetManager = appCtx.assets
        for (name in assetNames) {
            val dest = File(dir, name)
            try {
                val assetBytes = assetManager.open("$ASSETS_FONTS_DIR/$name").use { it.readBytes() }
                val shouldCopy = if (!dest.exists() || dest.length() != assetBytes.size.toLong()) {
                    true
                } else {
                    crc32Of(dest) != crc32Of(assetBytes)
                }
                if (shouldCopy) {
                    val tmp = File(dir, "$name.tmp")
                    FileOutputStream(tmp).use { out -> out.write(assetBytes) }
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                }
            } catch (_: Throwable) {
                // Keep going so remaining fonts are still installed
            }
        }

        writeFontsConfIfNeeded(confFile, dir, cache)
        if (assetNames.isNotEmpty() && assetNames.all { File(dir, it).exists() }) {
            lastVerifiedStamp = currentStamp
        }
        return dir
    }

    fun listInstalledFonts(context: Context): List<File> {
        val dir = fontsDir(context)
        val allowed = FONT_EXTENSIONS.split(',').toSet()
        return dir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in allowed && it.length() > 0L }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }

    /**
     * Escapes a filesystem path for use inside a single-quoted FFmpeg filter option.
     */
    fun escapeFfmpegFilterPath(path: String): String = path
        .replace("\\", "/")
        .replace(":", "\\:")
        .replace("'", "'\\\\''")

    /**
     * Builds an FFmpeg `subtitles` filter string referencing both the `.ass` file
     * and `fontsdir=<filesDir/fonts>` with properly escaped paths.
     */
    fun buildSubtitlesFilter(assFile: File, fontsDir: File): String {
        val escapedAss = escapeFfmpegFilterPath(assFile.absolutePath)
        val escapedFontsDir = escapeFfmpegFilterPath(fontsDir.absolutePath)
        return "subtitles='$escapedAss':fontsdir='$escapedFontsDir'"
    }

    private fun writeFontsConfIfNeeded(confFile: File, fontsDir: File, cacheDir: File) {
        val xml = buildString {
            appendLine("""<?xml version="1.0"?>""")
            appendLine("""<!DOCTYPE fontconfig SYSTEM "fonts.dtd">""")
            appendLine("""<fontconfig>""")
            appendLine("""  <dir>${escapeXml(fontsDir.absolutePath)}</dir>""")
            appendLine("""  <dir>/system/fonts</dir>""")
            appendLine("""  <cachedir>${escapeXml(cacheDir.absolutePath)}</cachedir>""")
            appendLine("""</fontconfig>""")
        }
        try {
            val needsWrite = !confFile.exists() || confFile.readText(Charsets.UTF_8) != xml
            if (needsWrite) {
                confFile.parentFile?.mkdirs()
                confFile.writeText(xml, Charsets.UTF_8)
            }
        } catch (_: Throwable) {
            // Non-fatal; FFmpeg still receives explicit fontsdir=
        }
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun crc32Of(bytes: ByteArray): Long {
        val crc = CRC32()
        crc.update(bytes)
        return crc.value
    }

    private fun crc32Of(file: File): Long {
        val crc = CRC32()
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                crc.update(buf, 0, read)
            }
        }
        return crc.value
    }
}
