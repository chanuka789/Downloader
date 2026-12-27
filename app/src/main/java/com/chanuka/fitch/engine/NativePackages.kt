package com.chanuka.fitch.engine

import android.content.Context
import android.os.Build
import android.os.StatFs
import com.yausername.youtubedl_common.utils.ZipUtils
import java.io.File
import java.util.zip.ZipFile

/**
 * The engine's packages (Python, aria2c) are stored in the APK as "lib…zip.so" files. Android
 * normally unpacks them into the app's native library folder, and youtubedl-android unzips them
 * from there. Some phones' installers (seen on Huawei HarmonyOS) leave these files out, because they
 * are zips, not real libraries. Then Fitch unzips them itself, straight from its own APK, into the
 * same place, and tells the library they are ready.
 */
object NativePackages {
    private data class Pkg(val zip: String, val dir: String, val prefKey: String)
    private val packages = listOf(
        Pkg("libpython.zip.so", "python", "pythonLibVersion"),
        Pkg("libaria2c.zip.so", "aria2c", "aria2cLibVersion"),
    )
    private val programs = listOf("libpython.so", "libqjs.so", "libaria2c.so")

    private fun libDir(c: Context) = File(c.applicationInfo.nativeLibraryDir)
    private fun pkgDir(c: Context) = File(c.noBackupFilesDir, "youtubedl-android/packages")
    private fun prefs(c: Context) = c.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)

    /** Returns notes on what was fixed (empty when nothing was needed). */
    fun prepare(c: Context): List<String> {
        val notes = mutableListOf<String>()
        val abi = apkAbi(c) ?: return listOf("No engine files for this phone's processor in the APK")
        for (p in packages) {
            val inLib = File(libDir(c), p.zip)
            if (inLib.isFile && inLib.length() > 0) continue
            val dir = File(pkgDir(c), p.dir)
            // The library compares its saved version with the size of the (missing) file: "0".
            if (dir.isDirectory && prefs(c).getString(p.prefKey, null) == "0" && dir.list()?.isNotEmpty() == true) continue
            val tmp = File(c.cacheDir, "${p.zip}.tmp")
            try {
                ZipFile(c.applicationInfo.sourceDir).use { apk ->
                    val entry = apk.getEntry("lib/$abi/${p.zip}") ?: return@use
                    apk.getInputStream(entry).use { input -> tmp.outputStream().use { input.copyTo(it, 256 * 1024) } }
                }
                if (!tmp.isFile) { notes += "${p.zip} is not in the APK"; continue }
                dir.deleteRecursively(); dir.mkdirs()
                ZipUtils.unzip(tmp, dir)
                prefs(c).edit().putString(p.prefKey, "0").commit()
                notes += "Unpacked ${p.dir} from the APK (the installer had left it out)"
            } finally {
                tmp.delete()
            }
        }
        return notes
    }

    /** Deletes everything the engine unpacked, so the next start unpacks it again. */
    fun reset(c: Context) {
        File(c.noBackupFilesDir, "youtubedl-android").deleteRecursively()
        prefs(c).edit().clear().commit()
    }

    private fun apkAbi(c: Context): String? = runCatching {
        ZipFile(c.applicationInfo.sourceDir).use { apk ->
            Build.SUPPORTED_ABIS.firstOrNull { apk.getEntry("lib/$it/libpython.so") != null }
        }
    }.getOrNull()

    /** A plain report for the Engine check screen (no personal data). */
    fun report(c: Context, lastError: String?): String = buildString {
        val harmony = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "hw_sc.build.platform.version") as String
        }.getOrNull()?.takeIf { it.isNotBlank() }
        appendLine("Fitch ${runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull()}")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" + (harmony?.let { ", HarmonyOS $it" } ?: ""))
        val webView = runCatching { android.webkit.WebView.getCurrentWebViewPackage() }.getOrNull()
        appendLine("Web engine (for sign-in): ${webView?.packageName ?: "unknown"} ${webView?.versionName ?: ""}")
        appendLine("Early page script: " + if (runCatching { androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)) "supported" else "NOT supported")
        appendLine("Processor types: ${Build.SUPPORTED_ABIS.joinToString()}; APK has: ${apkAbi(c) ?: "none"}")
        appendLine()
        appendLine("Native library folder:")
        (programs + packages.map { it.zip }).forEach { n ->
            val f = File(libDir(c), n)
            appendLine("  $n: " + if (f.isFile) "${f.length()} bytes" + (if (n in programs && !f.canExecute()) " (not runnable)" else "") else "MISSING")
        }
        appendLine("Unpacked engine:")
        packages.forEach { p ->
            val d = File(pkgDir(c), p.dir)
            appendLine("  ${p.dir}: " + (if (d.isDirectory) "${d.walkTopDown().count()} files" else "not unpacked") + ", saved version ${prefs(c).getString(p.prefKey, null) ?: "none"}")
        }
        appendLine("  yt-dlp: " + (if (File(c.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp").isFile) "ready" else "not unpacked"))
        val free = runCatching { StatFs(c.filesDir.absolutePath).availableBytes / 1_000_000 }.getOrNull()
        appendLine("Free storage: ${free ?: "?"} MB")
        appendLine()
        appendLine("Last engine error:")
        append(lastError ?: "none")
    }
}
