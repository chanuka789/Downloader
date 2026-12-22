package com.chanuka.fitch.engine

/**
 * Turns yt-dlp's error output into a short, plain reason.
 * Only the "ERROR:" lines are read: the rest of the output holds web addresses and post numbers,
 * and a number like 7429 must never be mistaken for Instagram's "429 Too Many Requests".
 */
object YtDlpErrors {
    fun isStream(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".ts") || "/hls/" in path || ".mp4/" in path
    }

    fun classify(output: String, site: Site, signedIn: Boolean, url: String = ""): ReadProblem {
        val errors = output.lines().filter { it.contains("ERROR:") }.map { it.substringAfter("ERROR:").trim() }
        val detail = errors.lastOrNull()?.take(400) ?: output.lines().lastOrNull { it.isNotBlank() }?.trim()?.take(400)
        val m = errors.joinToString("\n").lowercase().ifEmpty { output.lowercase().takeLast(600) }
        val social = site == Site.INSTAGRAM || site == Site.FACEBOOK
        fun has(vararg words: String) = words.any { it in m }
        val tooMany = Regex("""http error 429|\b429\b.*too many|too many requests""").containsMatchIn(m)

        return when {
            has("name or service not known", "no address associated", "network is unreachable", "failed to resolve", "temporary failure in name resolution") ->
                ReadProblem.Offline(detail)
            // Instagram and Facebook often refuse people who aren't signed in, with many different messages.
            social && !signedIn && (tooMany || has("login", "log in", "rate-limit", "rate limit", "not available", "cookies", "private",
                "no video", "registered users", "empty media response", "unable to extract", "api is not granting access")) ->
                ReadProblem.SignInNeeded(site, "${site.label} often blocks downloads for people who aren't signed in. Sign in to ${site.label} once in Fitch, then try again.", detail)
            social && has("there is no video in this post", "no video formats found", "no video found") ->
                ReadProblem.SignInNeeded(site, "This post has photos. Sign in to ${site.label} in Fitch to download photos.", detail)
            tooMany -> ReadProblem.Failed("${site.label} asked to slow down. Wait a few minutes and try again.", detail)
            social && has("login", "log in", "checkpoint", "challenge") ->
                ReadProblem.SignInNeeded(site, "${site.label} wants you to sign in again. Open Accounts in Fitch and sign in.", detail)
            has("sign in to confirm") -> ReadProblem.Failed("${site.label} wants to check you're not a bot. Update the engine in Settings and try again later.", detail)
            has("private video", "this video is private") -> ReadProblem.NothingFound("This video is private.", detail)
            social && has("unsupported url", "cannot parse data") ->
                ReadProblem.Failed("${site.label} didn't give Fitch this video. Open it in the ${site.label} app and share it again.", detail)
            has("unsupported url") -> ReadProblem.NothingFound("Fitch can't download from this link.", detail)
            // The bare address of a stream, copied from a browser tab: sites only let their own page use it.
            isStream(url) && has("http error 4", "unable to download", "forbidden") ->
                ReadProblem.Failed("This is the address of the video stream, not of the page it is on, and the website refuses it. Open the video's page in your browser, tap Share there and pick Fitch.", detail)
            has("http error 403", "http error 401", "http error 412", "http error 451") ->
                ReadProblem.Failed("The website refused Fitch. If the video needs an account there, Fitch can't open it. Otherwise share the page again, because links can expire.", detail)
            has("video unavailable", "has been removed", "http error 404", "does not exist") -> ReadProblem.NothingFound("This is not available. It may be removed or private.", detail)
            else -> ReadProblem.Failed(detail?.take(200) ?: "Something went wrong. Update the engine in Settings and try again.", detail)
        }
    }
}
