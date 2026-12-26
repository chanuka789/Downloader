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
import com.chanuka.fitch.engine.heightFor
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
        // No height filter (it broke tall videos): the short side is sorted with -S res.
        assertTrue(o["-f"]!!.startsWith("bv*[vcodec^=avc1]+ba[ext=m4a]"))
        assertFalse(o["-f"]!!.contains("height<="))
        assertTrue(o["-f"]!!.contains("[ext=webm]+ba[ext=webm]"))
        assertEquals("res:720", o["-S"])
        assertEquals("never", o["--fixup"])
        assertFalse(o.containsKey("--merge-output-format"))
        assertFalse(o.containsKey("--embed-metadata"))
        assertEquals("/c.txt", o["--cookies"])
        assertEquals("User-Agent:UA", o["--add-header"])
        // The exact format picked in the popup comes first.
        val exact = Formats.options(r.copy(formatId = "136+140"), "/out", null, null).toMap()["-f"]!!
        assertTrue(exact.startsWith("136+140/bv*[vcodec^=avc1]"))
    }

    @Test fun tallReelQualityIsTheShortSide() {
        val j = """{"id":"r","title":"Reel","duration":30,"formats":[
          {"format_id":"dash-a","ext":"m4a","vcodec":"none","acodec":"mp4a.40.5","tbr":64},
          {"format_id":"dash-540","ext":"mp4","vcodec":"avc1.4d401e","acodec":"none","width":540,"height":960,"tbr":600},
          {"format_id":"dash-1080","ext":"mp4","vcodec":"avc1.64001f","acodec":"none","width":1080,"height":1920,"tbr":3000},
          {"format_id":"dash-720","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":720,"height":1280,"tbr":1500},
          {"format_id":"8","ext":"mp4","vcodec":"avc1","acodec":"mp4a","width":480,"height":854,"tbr":800,"url":"https://cdn/p.mp4"}
        ]}"""
        val p = YtDlpJson.parse(j, "https://www.facebook.com/reel/1", Site.FACEBOOK)
        // A 1080×1920 reel is 1080p (not "1440p"), and each choice names its exact files.
        // 540p and 480p share the 480p choice.
        assertEquals(listOf(1080, 720, 480), p.videoOptions.map { it.height })
        assertEquals("dash-1080+dash-a", p.videoOptions[0].mp4)
        assertEquals("dash-1080+dash-a", p.videoOptions[0].webm)
        assertEquals("8", p.videoOptions[2].mp4)
    }

    @Test fun webmAboveMp4Qualities() {
        val p = YtDlpJson.parse(
            """{"id":"x","title":"t","duration":10,"formats":[
              {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","tbr":129},
              {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","tbr":130},
              {"format_id":"137","ext":"mp4","vcodec":"avc1.640028","acodec":"none","width":1920,"height":1080,"tbr":4500},
              {"format_id":"248","ext":"webm","vcodec":"vp9","acodec":"none","width":1920,"height":1080,"tbr":3000},
              {"format_id":"271","ext":"webm","vcodec":"vp9","acodec":"none","width":2560,"height":1440,"tbr":9000}]}""",
            "u", Site.YOUTUBE,
        )
        assertEquals("271+251", p.videoOptions[0].mp4) // no MP4 at 1440p: saved as WEBM
        assertEquals("VP9", p.videoOptions[0].detail)
        assertEquals("137+140", p.videoOptions[1].mp4)
        assertEquals("248+251", p.videoOptions[1].webm)
    }

    @Test fun facebookHdWithoutHeightIsBest() {
        val p = YtDlpJson.parse(
            """{"id":"f","title":"t","formats":[{"format_id":"sd","url":"https://v/sd.mp4","ext":"mp4"},{"format_id":"hd","url":"https://v/hd.mp4","ext":"mp4"}]}""",
            "u", Site.FACEBOOK,
        )
        assertEquals(1, p.videoOptions.size)
        assertEquals("hd", p.videoOptions[0].mp4)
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

    // A real Facebook answer (Dec 2026): sharp files are VP9 or AV1 video-only with AAC sound; "sd"/"hd" have no size info.
    private val fbJson = """{"id":"f","title":"t","duration":28,"formats":[
      {"format_id":"946537014817549a","ext":"m4a","vcodec":"none","acodec":"mp4a.40.5","tbr":45.5,"url":"https://v/a.m4a","protocol":"https"},
      {"format_id":"sd","ext":"mp4","url":"https://v/sd.mp4","protocol":"https"},
      {"format_id":"hd","ext":"mp4","url":"https://v/hd.mp4","protocol":"https"},
      {"format_id":"741818234911414v","ext":"mp4","vcodec":"vp09.00.21.08","acodec":"none","width":360,"height":640,"tbr":284.7,"url":"https://v/360.mp4","protocol":"https"},
      {"format_id":"2101075653735394v","ext":"mp4","vcodec":"vp09.00.31.08","acodec":"none","width":720,"height":1280,"tbr":1212,"url":"https://v/720.mp4","protocol":"https"},
      {"format_id":"555v","ext":"mp4","vcodec":"av01.0.08M.08","acodec":"none","width":1080,"height":1920,"tbr":2500,"url":"https://v/1080av1.mp4","protocol":"https"}
    ]}"""

    @Test fun facebookVp9IsOfferedInItsRealQuality() {
        val p = YtDlpJson.parse(fbJson, "u", Site.FACEBOOK)
        // AV1 needs Android 14 to be saved: left out here. VP9 qualities are offered (saved as WEBM).
        assertEquals(listOf(720, 360, 0), p.videoOptions.map { it.height })
        // Facebook's own HD file is offered too, with no made-up size.
        assertEquals("hd", p.videoOptions[2].mp4)
        assertEquals(null, p.videoOptions[2].sizeBytes)
        assertEquals("2101075653735394v+946537014817549a", p.videoOptions[0].mp4)
        assertEquals("VP9", p.videoOptions[0].detail)
        val p14 = YtDlpJson.parse(fbJson, "u", Site.FACEBOOK, av1Mp4 = true)
        assertEquals(listOf(1080, 720, 360, 0), p14.videoOptions.map { it.height })
        assertEquals("555v+946537014817549a", p14.videoOptions[0].mp4)
        assertEquals("AV1", p14.videoOptions[0].detail)
    }

    @Test fun av1OnlyOnOlderPhonesShowsNoWrongSize() {
        // The reported case: "Best · AV1 · 11.3 MB" was shown, but the 5.5 MB "hd" file was saved.
        val p = YtDlpJson.parse("""{"id":"f","title":"t","duration":28,"vcodec":"av01.0.08M.08","height":1920,"filesize_approx":11300000,"formats":[
          {"format_id":"a","ext":"m4a","vcodec":"none","acodec":"mp4a.40.5","tbr":45,"url":"https://v/a"},
          {"format_id":"hd","ext":"mp4","url":"https://v/hd.mp4"},
          {"format_id":"v","ext":"mp4","vcodec":"av01.0.08M.08","acodec":"none","width":1080,"height":1920,"tbr":3000,"url":"https://v/v"}]}""", "u", Site.FACEBOOK)
        assertEquals("hd", p.videoOptions.single().mp4)
        assertEquals(null, p.videoOptions.single().sizeBytes)
        assertFalse(p.videoOptions.single().detail == "AV1")
    }

    @Test fun startingQualityIsNeverTheLowestByMistake() {
        val o = YtDlpJson.parse(fbJson, "u", Site.FACEBOOK, av1Mp4 = true).videoOptions
        assertEquals(1080, o.heightFor(com.chanuka.fitch.data.Choice(height = 0).normal().height))
        assertEquals(720, o.heightFor(720))
        assertEquals(360, o.heightFor(144))
        assertEquals(0, o.filter { it.height == 0 }.heightFor(1080))
    }

    @Test fun noFfmpegComesAfterTheLibrarysOwnLocation() {
        // Same order as youtubedl-android: our options, its own "--ffmpeg-location", then our commands.
        val req = com.yausername.youtubedl_android.YoutubeDLRequest("https://e.x/v")
        req.addCommands(com.chanuka.fitch.engine.YtDlpArgs.NO_FFMPEG)
        req.addOption("--ffmpeg-location", "/lib/libffmpeg.so")
        val cmd = req.buildCommand()
        assertEquals("", cmd[cmd.lastIndexOf("--ffmpeg-location") + 1])
        assertEquals("https://e.x/v", cmd.last())
    }

    @Test fun resamplerKeepsLengthAndChannels() {
        val r = com.chanuka.fitch.storage.Resampler(44_100, 48_000, 2)
        var outFrames = 0
        // One second of stereo sound, fed in uneven pieces.
        val piece = ShortArray(2 * 1000) { (it / 2 * 7).toShort() }
        var inFrames = 0
        while (inFrames < 44_100) {
            val n = minOf(1000, 44_100 - inFrames)
            outFrames += r.process(piece.copyOf(n * 2)).size / 2
            inFrames += n
        }
        assertTrue("got $outFrames frames", outFrames in 47_950..48_050)
        // Six channels become two.
        val six = com.chanuka.fitch.storage.Resampler(48_000, 48_000, 6)
        assertEquals(2, six.outChannels)
        assertEquals(200, six.process(ShortArray(600)).size)
    }
}
