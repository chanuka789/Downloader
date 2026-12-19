package com.chanuka.fitch

import com.chanuka.fitch.engine.social.FacebookParse
import com.chanuka.fitch.engine.social.InstagramParse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialParseTest {
    @Test fun shortcodeToId() {
        assertEquals("0", InstagramParse.mediaId("A"))
        assertEquals("1", InstagramParse.mediaId("B"))
        assertEquals("64", InstagramParse.mediaId("BA"))
        assertEquals("4095", InstagramParse.mediaId("__"))
        // Private post codes carry 28 extra characters at the end.
        assertEquals("64", InstagramParse.mediaId("BA" + "x".repeat(28)))
    }

    private val carousel = """
      {"items":[{"pk":"1","media_type":8,"code":"C9x","user":{"username":"nimasha.travels","is_private":true},
        "caption":{"text":"Ella\nmore"},
        "carousel_media":[
          {"pk":"11","media_type":1,"image_versions2":{"candidates":[{"url":"https://cdn/small.jpg","width":320,"height":400},{"url":"https://cdn/big.jpg","width":1080,"height":1350}]}},
          {"pk":"12","media_type":2,"video_duration":24.5,
           "image_versions2":{"candidates":[{"url":"https://cdn/thumb.jpg","width":1080,"height":1920}]},
           "video_versions":[{"url":"https://cdn/v480.mp4","width":480,"height":854},{"url":"https://cdn/v1080.mp4","width":1080,"height":1920}]}
        ]}]}
    """.trimIndent()

    @Test fun carouselItems() {
        val item = Json.parseToJsonElement(carousel).jsonObject["items"]!!.let { (it as kotlinx.serialization.json.JsonArray)[0].jsonObject }
        val media = InstagramParse.items(item)
        assertEquals(2, media.size)
        assertEquals("https://cdn/big.jpg", media[0].url)
        assertFalse(media[0].isVideo)
        assertEquals("https://cdn/v1080.mp4", media[1].url)
        assertTrue(media[1].isVideo)
        assertEquals("https://cdn/thumb.jpg", media[1].thumb)
        assertEquals(24.5, media[1].durationSec!!, 0.01)
        assertEquals("12", media[1].id)
    }

    @Test fun storiesReel() {
        val body = Json.parseToJsonElement("""{"reels":{"99":{"user":{"username":"a"},"items":[
            {"pk":"5","media_type":1,"taken_at":1700000000,"image_versions2":{"candidates":[{"url":"https://cdn/s1.jpg","width":1080,"height":1920}]}}]}}}""").jsonObject
        val reel = InstagramParse.findReel(body, "99")!!
        val items = InstagramParse.reelItems(reel)
        assertEquals(1, items.size)
        assertEquals(1700000000L, items[0].takenAt)
        val alt = Json.parseToJsonElement("""{"reels_media":[{"items":[]}]}""").jsonObject
        assertTrue(InstagramParse.findReel(alt, "x") != null)
    }

    @Test fun facebookPage() {
        val page = """
            <html><head><meta property="og:title" content="Kandy weekend &amp; more" /></head>
            <script>{"viewer_image":{"height":1536,"width":2048,"uri":"https:\/\/scontent.fcmb1-1.fna.fbcdn.net\/v\/t39\/big_n.jpg?x=1"},
            "image":{"uri":"https:\/\/scontent.fbcdn.net\/v\/small_n.jpg","width":40,"height":40},
            "browser_native_hd_url":"https:\/\/video.fbcdn.net\/v\/t42\/123_456_789_n.mp4?a=1","browser_native_sd_url":"https:\/\/video.fbcdn.net\/v\/t42\/123_456_789_n.mp4?a=2",
            "owner":{"__typename":"User","name":"Kamal Perera"}}</script></html>
        """.trimIndent()
        val media = FacebookParse.media(page, stories = false)
        assertEquals(2, media.size)
        assertTrue(media.any { it.isVideo && it.url.endsWith("a=1") })
        assertTrue(media.any { !it.isVideo && it.url.contains("big_n.jpg") })
        assertEquals("Kandy weekend & more", FacebookParse.title(page))
        assertEquals("Kamal Perera", FacebookParse.owner(page))
    }

    @Test fun facebookFallsBackToOgImage() {
        val page = """<meta property="og:image" content="https://scontent.fbcdn.net/x.jpg?a=1&amp;b=2" />"""
        val media = FacebookParse.media(page, stories = false)
        assertEquals("https://scontent.fbcdn.net/x.jpg?a=1&b=2", media.single().url)
    }
}

class InstagramQueryTest {
    @Test fun postQueryCarousel() {
        val node = kotlinx.serialization.json.Json.parseToJsonElement("""
          {"__typename":"XDTGraphSidecar","id":"1","owner":{"username":"a","is_private":false},
           "edge_sidecar_to_children":{"edges":[
             {"node":{"id":"11","is_video":false,"display_url":"https://cdn/d1.jpg","dimensions":{"width":1080,"height":1350},
                      "display_resources":[{"src":"https://cdn/r640.jpg","config_width":640},{"src":"https://cdn/r1080.jpg","config_width":1080}]}},
             {"node":{"id":"12","is_video":true,"display_url":"https://cdn/t.jpg","video_url":"https://cdn/v.mp4","video_duration":12.0}}]}}
        """.trimIndent()) as kotlinx.serialization.json.JsonObject
        val items = InstagramParse.graphItems(node)
        assertEquals(2, items.size)
        assertEquals("https://cdn/r1080.jpg", items[0].url)
        assertTrue(items[1].isVideo)
        assertEquals("https://cdn/v.mp4", items[1].url)
        assertEquals("https://cdn/t.jpg", items[1].thumb)
    }
}
