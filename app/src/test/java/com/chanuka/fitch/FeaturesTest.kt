package com.chanuka.fitch

import com.chanuka.fitch.data.Updates
import com.chanuka.fitch.engine.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesTest {
    @Test fun samePostSameKey() {
        assertEquals(Links.key("https://youtu.be/abc?si=1"), Links.key("https://www.youtube.com/watch?v=abc&list=PL1"))
        assertEquals(Links.key("https://www.instagram.com/reel/Cx1/?igsh=q"), Links.key("https://instagram.com/user/p/Cx1/"))
        assertEquals(Links.key("https://m.facebook.com/watch/?v=5&rdid=x"), Links.key("https://www.facebook.com/watch/?v=5"))
        assertTrue(Links.key("https://www.facebook.com/photo/?fbid=1") != Links.key("https://www.facebook.com/photo/?fbid=2"))
        assertTrue(Links.key("https://e.com/v?id=1") != Links.key("https://e.com/v?id=2"))
    }

    @Test fun severalLinksInOneText() {
        val t = "one https://youtu.be/a, two https://www.instagram.com/p/B/ again https://www.youtube.com/watch?v=a"
        assertEquals(listOf("https://youtu.be/a", "https://www.instagram.com/p/B/"), Links.allUrls(t))
        assertEquals(emptyList<String>(), Links.allUrls("no link"))
    }

    @Test fun playlists() {
        assertEquals("https://www.youtube.com/playlist?list=PL1", Links.playlist("https://www.youtube.com/watch?v=a&list=PL1"))
        assertNull(Links.playlist("https://www.youtube.com/watch?v=a&list=RDabc"))
        assertTrue(Links.isOnlyPlaylist("https://www.youtube.com/playlist?list=PL1"))
        assertFalse(Links.isOnlyPlaylist("https://www.youtube.com/watch?v=a&list=PL1"))
        val p = YtDlpJson.playlist("""{"title":"Songs","entries":[{"id":"a","title":"One","duration":61.0,"thumbnails":[{"url":"https://i/1"}]},{"id":"b","title":"[Private video]"}]}""")
        assertEquals("Songs", p.title)
        assertEquals(listOf("https://www.youtube.com/watch?v=a"), p.videos.map { it.url })
    }

    @Test fun subtitles() {
        val p = YtDlpJson.parse("""{"id":"x","title":"t","duration":9,"formats":[{"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a","height":360}],
            "subtitles":{"ar":[{"ext":"srt","name":"Arabic"}],"en":[{"ext":"srt","name":"English"}],"live_chat":[{}]},
            "automatic_captions":{"si-orig":[{"ext":"srt"}],"en":[{"ext":"srt"}],"fr":[{"ext":"srt"}]}}""", "u", Site.YOUTUBE)
        assertEquals(listOf("en", "ar", "auto:si-orig", "auto:en"), p.subtitles.map { it.key })
        assertEquals("Sinhala (automatic)", p.subtitles[2].label)
        val r = DownloadRequest(url = "u", site = Site.YOUTUBE, title = "t", engine = "YTDLP", subs = "auto:si-orig")
        val o = Formats.options(r, "/o", null, null).toMap()
        assertTrue(o.containsKey("--write-auto-subs")); assertEquals("si-orig", o["--sub-langs"])
    }

    @Test fun presetsAndQueuedChoice() {
        val o = listOf(2160, 1080, 720, 480, 360, 0).map { VideoOption(it, null, "", mp4 = "f$it", webm = "w$it") }
        assertEquals(listOf("Best" to 2160, "Balanced" to 720, "Small file" to 480), o.presets())
        assertTrue(o.take(2).presets().isEmpty())
        val p = Preview("https://y/1", Site.YOUTUBE, "T", null, null, null, EngineKind.YTDLP, videoOptions = o)
        val r = p.toRequest(DownloadRequest(url = "x", site = Site.YOUTUBE, title = "x", engine = "AUTO", height = 1080))
        assertEquals("f1080", r.formatId); assertEquals("YTDLP", r.engine); assertEquals("1080p · MP4", r.describe())
        val photos = Preview("https://i/1", Site.INSTAGRAM, "T", null, null, null, EngineKind.DIRECT, items = listOf(MediaItem("https://a", false), MediaItem("https://b", true)), preselected = setOf(1))
        assertEquals("1 video", photos.toRequest(r).describe())
    }

    @Test fun streamAddressIsExplained() {
        val url = "https://cdn.example.com/hls/videos/20/x.mp4/master.m3u8?t=1"
        assertTrue(YtDlpErrors.isStream(url))
        assertFalse(YtDlpErrors.isStream("https://example.com/watch/5"))
        val e = YtDlpErrors.classify("ERROR: [generic] Unable to download webpage: HTTP Error 412: Precondition Failed", Site.OTHER, false, url)
        assertTrue(e.message!!.contains("Open the video's page in your browser"))
        assertNotNull(adviceFor("No internet connection.", null))
        assertNull(adviceFor("This playlist is empty or private.", null))
    }

    @Test fun olderAndroidGetsOnlyWhatItCanJoin() {
        val j = """{"id":"f","title":"t","duration":9,"formats":[{"format_id":"a","ext":"m4a","vcodec":"none","acodec":"mp4a.40.5","tbr":45,"url":"https://v/a"},
          {"format_id":"hd","ext":"mp4","url":"https://v/hd"},{"format_id":"v","ext":"mp4","vcodec":"vp09.00","acodec":"none","width":720,"height":1280,"tbr":900,"url":"https://v/v"}]}"""
        try {
            PhoneCan.sdk = 30
            assertEquals(listOf("hd"), YtDlpJson.parse(j, "u", Site.FACEBOOK).videoOptions.map { it.mp4 })
            PhoneCan.sdk = 31
            assertEquals(listOf("v+a", "hd"), YtDlpJson.parse(j, "u", Site.FACEBOOK).videoOptions.map { it.mp4 })
        } finally { PhoneCan.sdk = 34 }
    }

    @Test fun bareVideoFileIsAVideo() {
        val v = YtDlpJson.parse("""{"id":"h","title":"h","ext":"mp4","vcodec":null,"acodec":null,"direct":true,"format_id":"0","url":"https://e/h.mp4"}""", "u", Site.OTHER)
        assertEquals(1, v.videoOptions.size)
        assertTrue(YtDlpJson.parse("""{"id":"h","title":"h","ext":"mp3","direct":true,"url":"https://e/h.mp3"}""", "u", Site.OTHER).videoOptions.isEmpty())
    }

    @Test fun realSizesAndCleanTitles() {
        val p = Preview("u", Site.FACEBOOK, "t", null, null, null, EngineKind.YTDLP, videoOptions = listOf(
            VideoOption(1080, 344, "VP9", mp4 = "v+a"), VideoOption(720, 181, "VP9", mp4 = "w+a"), VideoOption(0, null, "MP4", mp4 = "hd")))
        assertEquals(listOf(189L, 181L, 84L), RealSizes.apply(p, mapOf("v" to 184L, "a" to 5L, "hd" to 84L)).videoOptions.map { it.sizeBytes })
        assertEquals("Song name", YtDlpJson.cleanTitle("6.5K views · 2.6K reactions | Song name"))
        assertEquals("100 views of Colombo", YtDlpJson.cleanTitle("100 views of Colombo"))
        assertEquals(mapOf("1" to "https://a"), YtDlpJson.addresses("WARNING: x\n{\"formats\":[{\"format_id\":\"1\",\"url\":\"https://a\"}]}"))
    }

    @Test fun newerVersion() {
        assertTrue(Updates.isNewer("1.10.0", "1.9.9")); assertFalse(Updates.isNewer("1.5.0", "1.5.0")); assertFalse(Updates.isNewer("", "1.5.0"))
    }
}
