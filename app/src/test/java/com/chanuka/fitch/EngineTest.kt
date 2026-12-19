package com.chanuka.fitch

import com.chanuka.fitch.data.CookieFile
import com.chanuka.fitch.data.normal
import com.chanuka.fitch.engine.DownloadRequest
import com.chanuka.fitch.engine.EngineKind
import com.chanuka.fitch.engine.Formats
import com.chanuka.fitch.engine.ReadProblem
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.engine.YtDlpJson
import com.chanuka.fitch.engine.audioSize
import com.chanuka.fitch.engine.sizeText
import com.chanuka.fitch.storage.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    private val ytJson = """
        WARNING: something harmless
        {"id":"abc","title":"Sunset timelapse","uploader":"Lanka Drone Club","duration":252,"thumbnail":"https://i.ytimg.com/vi/abc/hq.jpg",
         "formats":[
          {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","filesize":4000000,"tbr":129},
          {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","filesize":3500000},
          {"format_id":"137","ext":"mp4","vcodec":"avc1.640028","acodec":"none","height":1080,"width":1920,"filesize":144000000,"tbr":4500},
          {"format_id":"248","ext":"webm","vcodec":"vp9","acodec":"none","height":1080,"width":1920,"filesize":100000000,"tbr":3000},
          {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","height":720,"filesize_approx":78000000,"tbr":2400},
          {"format_id":"18","ext":"mp4","vcodec":"avc1.42001E","acodec":"mp4a.40.2","height":360,"tbr":600},
          {"format_id":"sb0","ext":"mhtml","vcodec":"none","acodec":"none","height":90}
         ]}
    """.trimIndent()

    @Test fun readsYtDlpJson() {
        val p = YtDlpJson.parse(ytJson, "https://youtu.be/abc", Site.YOUTUBE)
        assertEquals("Sunset timelapse", p.title)
        assertEquals("Lanka Drone Club", p.author)
        assertEquals(EngineKind.YTDLP, p.engine)
        assertEquals(listOf(1080, 720, 360), p.videoOptions.map { it.height })
        // 1080p: best video (by bitrate) plus the biggest audio.
        assertEquals(148_000_000L, p.videoOptions[0].sizeBytes)
        assertEquals("H.264", p.videoOptions[0].detail)
        // 360p already has audio: its size is from bitrate x length.
        assertEquals((600 * 1000 / 8.0 * 252).toLong(), p.videoOptions[2].sizeBytes)
        assertTrue(p.hasAudio)
        assertEquals("4:12", p.kindLine)
    }

    @Test fun audioOnlySite() {
        val j = """{"id":"s","title":"Song","duration":60,"formats":[{"format_id":"mp3","vcodec":"none","acodec":"mp3","tbr":128}]}"""
        val p = YtDlpJson.parse(j, "u", Site.OTHER)
        assertTrue(p.videoOptions.isEmpty())
        assertTrue(p.hasAudio)
    }

    @Test(expected = ReadProblem.NothingFound::class) fun noJsonIsNothingFound() {
        YtDlpJson.parse("ERROR: nope", "u", Site.OTHER)
    }

    @Test fun videoOptionsWithoutFfmpeg() {
        val r = DownloadRequest(url = "u", site = Site.YOUTUBE, title = "t", engine = "YTDLP", height = 720, container = "MP4")
        val o = Formats.options(r, "/out", "/c.txt", "UA").toMap()
        assertTrue(o["-f"]!!.startsWith("bv*[height<=720][vcodec^=avc1]+ba[ext=m4a]"))
        assertTrue(o["-f"]!!.contains("[ext=webm]+ba[ext=webm]"))
        assertEquals("res:720", o["-S"])
        assertEquals("never", o["--fixup"])
        assertFalse(o.containsKey("--merge-output-format"))
        assertFalse(o.containsKey("--embed-metadata"))
        assertEquals("/c.txt", o["--cookies"])
        assertEquals("User-Agent:UA", o["--add-header"])
    }

    @Test fun audioOptionsWithoutFfmpeg() {
        val r = DownloadRequest(url = "u", site = Site.YOUTUBE, title = "t", engine = "YTDLP", mode = "AUDIO", audioFormat = "OPUS")
        val o = Formats.options(r, "/out", null, null).toMap()
        assertEquals("ba[acodec=opus]/ba[ext=webm]/ba/b", o["-f"])
        assertFalse(o.containsKey("-x"))
        assertFalse(o.containsKey("--audio-format"))
        assertEquals("ba[ext=m4a]/ba[acodec^=mp4a]/ba/b", Formats.options(r.copy(audioFormat = "M4A"), "/o", null, null).toMap()["-f"])
    }

    @Test fun audioChoicesFromYtDlp() {
        val p = YtDlpJson.parse(ytJson, "https://youtu.be/abc", Site.YOUTUBE)
        assertEquals(listOf("M4A", "OPUS"), p.audioOptions.map { it.format })
        assertEquals(129, p.audioOptions[0].kbps)
        assertEquals(4_000_000L, p.audioOptions[0].sizeBytes)
    }

    @Test fun oldChoicesBecomeFfmpegFree() {
        val c = com.chanuka.fitch.data.Choice(audioFormat = "MP3", container = "MKV")
        assertEquals("M4A", c.normal().audioFormat)
        assertEquals("MP4", c.normal().container)
    }

    @Test fun youtubePeek() {
        val p = com.chanuka.fitch.engine.Peeker.parse("""{"title":"Song","author_name":"Band","thumbnail_url":"https://i.ytimg.com/vi/x/hq.jpg"}""")!!
        assertEquals("Song", p.title); assertEquals("Band", p.author)
    }

    @Test fun progressLine() {
        val (total, speed) = Formats.parseProgressLine("[download]  45.3% of ~ 148.21MiB at  4.10MiB/s ETA 00:14")
        assertEquals((148.21 * 1024 * 1024).toLong(), total)
        assertEquals("4.10 MB/s", speed)
    }

    @Test fun sizes() {
        assertEquals("148 MB", sizeText(148_000_000))
        assertEquals("1.2 GB", sizeText(1_200_000_000))
        assertEquals("9.8 MB", sizeText(9_800_000))
        assertEquals("size unknown", sizeText(null))
        assertEquals(10_080_000L, audioSize(320, 252.0))
    }

    @Test fun cookieFileOnlyForItsSite() {
        val text = CookieFile.netscape(Site.INSTAGRAM, "sessionid=abc; csrftoken=x y; bad\tname=1", now = 0)
        val lines = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(2, lines.size)
        assertEquals(".instagram.com\tTRUE\t/\tTRUE\t31536000\tsessionid\tabc", lines[0])
        assertEquals("", CookieFile.netscape(Site.YOUTUBE, "a=b"))
    }

    @Test fun safeFileNames() {
        assertEquals("a b c", FileNames.safe("a/b:c"))
        assertEquals("Fitch download", FileNames.safe("///"))
        assertTrue(FileNames.safe("x".repeat(300)).length <= 90)
        assertEquals("jpg", FileNames.extFromUrl("https://scontent.cdninstagram.com/v/t51/123_n.jpg?stp=dst", false))
        assertEquals("mp4", FileNames.extFromUrl("https://video.xx.fbcdn.net/o1/v/t2/f2/m69/abc?efg=1", true))
        assertEquals("audio/mpeg", FileNames.mime("mp3"))
    }
}

class YtDlpErrorsTest {
    @Test fun numberWith429IsNotRateLimit() {
        val out = "[Instagram] Extracting URL: https://www.instagram.com/p/DA4291xyz/\n[Instagram] 3429876: Downloading JSON\nERROR: [Instagram] DA4291xyz: Requested content is not available, rate-limit reached or login required. Use --cookies"
        val signedOut = com.chanuka.fitch.engine.YtDlpErrors.classify(out, Site.INSTAGRAM, signedIn = false)
        assertTrue(signedOut is ReadProblem.SignInNeeded)
        assertTrue(signedOut.detail!!.contains("login required"))
        val youtube = com.chanuka.fitch.engine.YtDlpErrors.classify("[youtube] 429abc: x\nERROR: [youtube] 429abc: Video unavailable", Site.YOUTUBE, false)
        assertTrue(youtube is ReadProblem.NothingFound)
    }

    @Test fun realRateLimitWhenSignedIn() {
        val r = com.chanuka.fitch.engine.YtDlpErrors.classify("ERROR: [Instagram] x: Unable to download JSON metadata: HTTP Error 429: Too Many Requests", Site.INSTAGRAM, signedIn = true)
        assertTrue(r is ReadProblem.Failed)
        assertTrue(r.message!!.contains("slow down"))
    }

    @Test fun offline() {
        val r = com.chanuka.fitch.engine.YtDlpErrors.classify("ERROR: Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>", Site.YOUTUBE, false)
        assertTrue(r is ReadProblem.Offline)
    }
}

class SpeedOptionsTest {
    @Test fun reusesSavedReadingAndDownloadsInParallel() {
        val r = DownloadRequest(url = "u", site = Site.YOUTUBE, title = "t", engine = "YTDLP")
        val o = Formats.options(r, "/out", null, null, infoJson = "/cache/info/x.json").toMap()
        assertEquals("/cache/info/x.json", o["--load-info-json"])
        assertEquals("8", o["--concurrent-fragments"])
        assertFalse(Formats.options(r, "/out", null, null).toMap().containsKey("--load-info-json"))
    }
}

class TurboTest {
    @Test fun turboUsesAria2c() {
        val r = DownloadRequest(url = "u", site = Site.YOUTUBE, title = "t", engine = "YTDLP", turbo = true)
        val o = Formats.options(r, "/out", null, null, cacheDir = "/c").toMap()
        assertEquals("libaria2c.so", o["--downloader"])
        assertEquals("/c", o["--cache-dir"])
        assertFalse(Formats.options(r.copy(turbo = false), "/out", null, null).toMap().containsKey("--downloader"))
    }

    @Test fun aria2cProgressLine() {
        val (total, speed) = Formats.parseProgressLine("[#2089b0 400.0KiB/33.2MiB(1%) CN:16 DL:4.1MiB ETA:9s]")
        assertEquals((33.2 * 1024 * 1024).toLong(), total)
        assertEquals("4.1 MB/s", speed)
    }
}

class FastReadTest {
    @Test fun youtubeArgs() {
        assertEquals("youtube:player_client=visionos;player_skip=webpage,configs", com.chanuka.fitch.engine.YtDlpArgs.youtube(Site.YOUTUBE, fast = true, dashy = false))
        assertEquals("youtube:player_client=visionos;player_skip=webpage,configs;formats=dashy", com.chanuka.fitch.engine.YtDlpArgs.youtube(Site.YOUTUBE, fast = true, dashy = true))
        assertEquals(null, com.chanuka.fitch.engine.YtDlpArgs.youtube(Site.INSTAGRAM, fast = true, dashy = true))
    }

    @Test fun fastReadMustHave720AndSound() {
        val p = YtDlpJson.parse(ytJson(), "u", Site.YOUTUBE)
        assertTrue(com.chanuka.fitch.engine.YtDlpArgs.fastIsEnough(p))
        assertFalse(com.chanuka.fitch.engine.YtDlpArgs.fastIsEnough(p.copy(videoOptions = p.videoOptions.filter { it.height < 720 })))
        assertFalse(com.chanuka.fitch.engine.YtDlpArgs.fastIsEnough(p.copy(audioOptions = emptyList())))
    }

    private fun ytJson() = """{"id":"a","title":"t","duration":100,"formats":[
        {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","filesize":1000},
        {"format_id":"137","ext":"mp4","vcodec":"avc1","acodec":"none","height":1080,"filesize":9000}]}"""
}
