package com.chanuka.fitch.engine

/** A download from what was found, with the usual choice in [wanted] (for links that were only queued). */
fun Preview.toRequest(wanted: DownloadRequest): DownloadRequest {
    if (engine == EngineKind.DIRECT) return wanted.copy(
        url = url, title = title, thumbnail = thumbnail, engine = "DIRECT", author = author, height = 0,
        items = preselected.sorted().mapNotNull { items.getOrNull(it) },
    )
    val audio = wanted.mode == "AUDIO" || videoOptions.isEmpty()
    val h = videoOptions.heightFor(wanted.height)
    return wanted.copy(
        url = url, title = title, thumbnail = thumbnail, engine = "YTDLP", author = author, useSignIn = usedSignIn, infoJson = infoJson,
        mode = if (audio) "AUDIO" else "VIDEO", height = h,
        audioFormat = audioOptions.firstOrNull { it.format == wanted.audioFormat }?.format ?: audioOptions.firstOrNull()?.format ?: wanted.audioFormat,
        formatId = if (audio) null else videoOptions.firstOrNull { it.height == h }?.let { if (wanted.container == "WEBM") it.webm else it.mp4 },
    )
}

/** One line for the list: "1080p · MP4", "M4A" or "3 photos, 1 video". */
fun DownloadRequest.describe(): String = when {
    engine == "DIRECT" -> {
        val v = items.count { it.isVideo }; val p = items.size - v
        listOfNotNull(p.takeIf { it > 0 }?.let { "$it photo" + if (it > 1) "s" else "" }, v.takeIf { it > 0 }?.let { "$it video" + if (it > 1) "s" else "" }).joinToString(", ")
    }
    mode == "AUDIO" -> audioFormat
    else -> (if (height > 0) "${height}p" else "Best") + " · " + container
}

/** What to do about a problem, in plain words. Null when the message already says it. */
fun adviceFor(message: String, detail: String?): String? {
    val t = (message + " " + (detail ?: "")).lowercase()
    return when {
        "no internet" in t || "unable to resolve host" in t || "timed out" in t || "connection" in t && "failed" in t -> "Check your Wi-Fi or mobile data, then tap Try again."
        "429" in t || "slow down" in t || "wait a few minutes" in t -> "Leave it for 10 to 15 minutes. Trying again quickly makes the wait longer."
        "enospc" in t || "no space" in t -> "Your phone is full. Delete some files, then tap Try again."
        "expired" in t -> "Share the post to Fitch again to get new links."
        "private video" in t || "members-only" in t || "removed" in t -> "Check that you can still open it in the site's own app."
        "sign in to confirm" in t || "not a bot" in t -> "YouTube is checking for robots. Wait a while, or try on another network."
        "yt-dlp" in t || "nonetype" in t || "unsupported url" in t || "extractor" in t -> "Update the download engine in Settings, then try again. If it still fails, use Copy details and send it to the developer."
        else -> null
    }
}

/** "Best", "Balanced" and "Small file" for people who don't want to think in numbers; empty when there is little to choose. */
fun List<VideoOption>.presets(): List<Pair<String, Int>> {
    val h = map { it.height }.filter { it > 0 }.sortedDescending()
    if (h.size < 3) return emptyList()
    val best = h.first()
    val small = h.firstOrNull { it <= 480 && it < best } ?: h.last()
    val middle = h.filter { it in (small + 1) until best }.let { m -> m.firstOrNull { it <= 720 } ?: m.lastOrNull() }
    return listOfNotNull("Best" to best, middle?.let { "Balanced" to it }, "Small file" to small)
}
