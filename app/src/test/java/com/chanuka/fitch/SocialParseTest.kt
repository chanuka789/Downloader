package com.chanuka.fitch

import com.chanuka.fitch.engine.social.FacebookParse
import com.chanuka.fitch.engine.variantFor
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


class YtDlpPhotosTest {
    @Test fun instagramCarouselFromYtDlp() {
        val json = """
          {"_type":"playlist","id":"DhH","uploader":"someone","description":"Garden day\nmore",
           "entries":[
             {"id":"1","formats":[],"thumbnails":[{"url":"https://cdn/p1-320.jpg","width":320,"height":400},{"url":"https://cdn/p1-1080.jpg","width":1080,"height":1350}]},
             {"id":"2","duration":9.5,"thumbnails":[{"url":"https://cdn/v-thumb.jpg","width":1080,"height":1920}],
              "formats":[{"format_id":"dash-v","url":"https://cdn/v-only.mp4","vcodec":"avc1","acodec":"none","height":1920,"protocol":"https"},
                         {"format_id":"0","url":"https://cdn/v-sound.mp4","height":1280,"width":720,"protocol":"https"}]}
           ]}
        """.trimIndent()
        val p = com.chanuka.fitch.engine.YtDlpJson.parse(json, "https://www.instagram.com/p/DhH/", com.chanuka.fitch.engine.Site.INSTAGRAM)
        assertEquals(com.chanuka.fitch.engine.EngineKind.DIRECT, p.engine)
        assertEquals(2, p.items.size)
        assertEquals("https://cdn/p1-1080.jpg", p.items[0].url)
        assertFalse(p.items[0].isVideo)
        assertEquals("https://cdn/v-sound.mp4", p.items[1].url)
        assertEquals("Garden day", p.title)
        assertEquals("@someone", p.author)
    }

    @Test fun singleInstagramPhoto() {
        val json = """{"id":"x","uploader":"a","formats":[],"thumbnails":[{"url":"https://cdn/only.jpg","width":1080,"height":1080}]}"""
        val p = com.chanuka.fitch.engine.YtDlpJson.parse(json, "u", com.chanuka.fitch.engine.Site.INSTAGRAM)
        assertEquals(1, p.items.size)
        assertEquals("Photo", p.kindLine)
    }

    @Test fun youtubeStaysVideo() {
        val json = """{"id":"y","title":"t","duration":10,"thumbnails":[{"url":"https://i/1.jpg"}],"formats":[{"url":"https://v","vcodec":"avc1","acodec":"none","height":720,"tbr":1000}]}"""
        val p = com.chanuka.fitch.engine.YtDlpJson.parse(json, "u", com.chanuka.fitch.engine.Site.YOUTUBE)
        assertEquals(com.chanuka.fitch.engine.EngineKind.YTDLP, p.engine)
    }
}

class StoryAccountTest {
    @Test fun numberNextToUsername() {
        val page = """<script>{"props":{"x":1},"pk":"5501234567","username":"waruniiiiii_","full_name":"W"}</script>"""
        assertEquals("5501234567", InstagramParse.userIdFromPage(page, "waruniiiiii_"))
    }

    @Test fun firstUserObjectLikeYtDlp() {
        val page = """<html>... "user":{"full_name":"A \"quoted\" name","pk":"778899","is_private":true} ...</html>"""
        assertEquals("778899", InstagramParse.userIdFromPage(page, "someone"))
    }

    @Test fun profilePageMarker() {
        assertEquals("42", InstagramParse.userIdFromPage("""..."profilePage_42"...""", "x"))
        assertEquals(null, InstagramParse.userIdFromPage("<html>nothing</html>", "x"))
    }

    @Test fun searchResults() {
        val body = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"users":[{"user":{"username":"other","pk":"1"}},{"user":{"username":"Waruniiiiii_","pk":"5501234567"}}]}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals("5501234567", InstagramParse.userIdFromSearch(body, "waruniiiiii_"))
    }

    private val dashManifest = """<?xml version="1.0"?><MPD xmlns="urn:mpeg:dash:schema:mpd:2011"><Period><AdaptationSet contentType="video">
        <Representation id="1v" mimeType="video/mp4" codecs="avc1.4D401E" width="540" height="960" bandwidth="600000"><BaseURL>https://cdn/v540.mp4?a=1&amp;b=2</BaseURL><SegmentBase indexRange="0-100"/></Representation>
        <Representation id="2v" mimeType="video/mp4" codecs="avc1.64001F" width="1080" height="1920" bandwidth="3000000"><BaseURL>https://cdn/v1080.mp4?a=1&amp;b=2</BaseURL></Representation>
        <Representation id="3v" mimeType="video/mp4" codecs="vp09.00.40.08" width="1440" height="2560" bandwidth="4000000"><BaseURL>https://cdn/vp9.mp4</BaseURL></Representation>
      </AdaptationSet><AdaptationSet contentType="audio">
        <Representation id="4a" mimeType="audio/mp4" codecs="mp4a.40.5" bandwidth="64000"><BaseURL>https://cdn/a.m4a?x=1&amp;y=2</BaseURL></Representation>
      </AdaptationSet></Period></MPD>"""

    @Test fun instagramDashIsSharperThanVideoVersions() {
        val m = Json.parseToJsonElement(
            """{"pk":"9","media_type":2,"has_audio":true,"image_versions2":{"candidates":[{"url":"https://cdn/t.jpg","width":720,"height":1280}]},
               "video_versions":[{"url":"https://cdn/p480.mp4","width":480,"height":854},{"url":"https://cdn/p720.mp4","width":720,"height":1280}],
               "video_dash_manifest":${kotlinx.serialization.json.JsonPrimitive(dashManifest).toString()}}""",
        ).jsonObject
        val item = InstagramParse.items(m).single()
        // The sharpest is VP9 (joined with the sound converted to Opus), then 1080p H.264 plus its sound.
        assertEquals(listOf(1440, 1080, 720, 540, 480), item.variants.map { it.height })
        assertEquals("https://cdn/vp9.mp4", item.variants[0].url)
        assertEquals("https://cdn/v1080.mp4?a=1&b=2", item.variants[1].url)
        assertEquals("https://cdn/a.m4a?x=1&y=2", item.variants[1].audioUrl)
        // 720p only exists as one file with sound: no joining needed.
        assertEquals(null, item.variants[2].audioUrl)
        assertEquals(item.variants[0].url, item.url)
        assertEquals(1440, item.variantFor(0)?.height)
        assertEquals(1080, item.variantFor(1080)?.height)
        assertEquals(720, item.variantFor(720)?.height)
        assertEquals(480, item.variantFor(144)?.height)
    }

    @Test fun silentDashIsNotUsedForAVideoWithSound() {
        val noAudio = dashManifest.replace(Regex("<AdaptationSet contentType=\"audio\">.*?</AdaptationSet>", RegexOption.DOT_MATCHES_ALL), "")
        val m = Json.parseToJsonElement(
            """{"pk":"9","media_type":2,"video_versions":[{"url":"https://cdn/p720.mp4","width":720,"height":1280}],
               "video_dash_manifest":${kotlinx.serialization.json.JsonPrimitive(noAudio).toString()}}""",
        ).jsonObject
        assertEquals(listOf("https://cdn/p720.mp4"), InstagramParse.items(m).single().variants.map { it.url })
    }

    @Test fun facebookSkipsSdCopyOfHdVideo() {
        val page = """{"video":{"id":"77","browser_native_hd_url":"https:\/\/video.fbcdn.net\/v\/111_222_333_n.mp4?x=1","browser_native_sd_url":"https:\/\/video.fbcdn.net\/v\/444_555_666_n.mp4?x=1"}}"""
        val media = FacebookParse.media(page, stories = false)
        assertEquals(1, media.size)
        assertTrue(media[0].url.contains("111_222_333"))
    }

    @Test fun instagramDataRequestsLookLikeItsOwnPages() {
        val http = com.chanuka.fitch.engine.social.SocialHttp(com.chanuka.fitch.engine.Site.INSTAGRAM, null, "UA")
        assertEquals("same-origin", com.chanuka.fitch.engine.social.Instagram(http).igHeaders()["Sec-Fetch-Site"])
    }

    @Test fun allStoriesFromTheStoryPageQuery() {
        fun item(n: Int) = """{"pk":"$n","media_type":1,"taken_at":1,"video_versions":null,"image_versions2":{"candidates":[{"url":"https://cdn/$n.jpg","width":1080,"height":1920}]}}"""
        val body = Json.parseToJsonElement("""{"data":{"xdt_api__v1__feed__reels_media__connection":{"edges":[
          {"node":{"id":"999","items":[${item(9)}]}},{"node":{"id":"4786035474","items":[${item(1)},${item(2)},${item(3)},${item(4)}]}}]}}}""").jsonObject
        val c = InstagramParse.connection(body)!!
        assertEquals(listOf("1", "2", "3", "4"), InstagramParse.reelItems(InstagramParse.reelFromConnection(c, "4786035474")!!).map { it.id })
        assertEquals(null, InstagramParse.reelFromConnection(c, "5"))
        val refused = Json.parseToJsonElement("""{"errors":[{"message":"Unauthorized logged out query."}]}""").jsonObject
        assertEquals(null, InstagramParse.connection(refused))
        assertEquals("Unauthorized logged out query.", InstagramParse.queryError(refused))
    }

    @Test fun pageCodesAndStoryForm() {
        assertEquals("L1" to "D:1", InstagramParse.pageCodes("""["LSD",[],{"token":"L1"},323],["DTSGInitialData",[],{"token":"D:1"},258]"""))
        assertEquals("L2" to "D2", InstagramParse.pageCodes("""<script type="application/json" id="__eqmc" nonce="x">{"u":"/a","f":"D2","l":"L2"}</script>"""))
        assertEquals(null to null, InstagramParse.pageCodes("<html>"))
        val v = Json.parseToJsonElement(InstagramParse.storyForm("highlight:5", "7", "L", "D")["variables"]!!).jsonObject
        assertEquals("\"highlight:5\"", v["initial_reel_id"].toString())
    }

    @Test fun facebookStoriesOfTheSharedAccount() {
        fun photo(id: String, n: Int) = """{"node":{"id":"$id","creation_time":5,"attachments":[{"media":{"__typename":"Photo","previewImage":{"uri":"https://scontent.fbcdn.net/s$n.jpg","width":40,"height":70},"image":{"uri":"https://scontent.fbcdn.net/p$n.jpg","width":1080,"height":1920}}}],"stickers":[{"uri":"https://scontent.fbcdn.net/sticker.png","width":4000,"height":4000}]}}"""
        val video = """{"node":{"id":"S2=","attachments":[{"media":{"__typename":"Video","playable_duration_in_ms":15000,"browser_native_sd_url":"https://video.fbcdn.net/sd.mp4","browser_native_hd_url":"https://video.fbcdn.net/hd.mp4","image":{"uri":"https://scontent.fbcdn.net/v.jpg"}}}]}}"""
        val page = """<script type="application/json" data-sjs>{"a":[{"id":"1","unified_stories":{"edges":[${photo("X", 9)}]}},
          {"id":"105","story_bucket_owner":{"name":"Sachini"},"unified_stories":{"edges":[${photo("S1", 1)},$video]}}]}</script>"""
        val s = FacebookParse.stories(page, "105", "S2")
        assertEquals("Sachini", s.owner)
        assertEquals(listOf("https://scontent.fbcdn.net/p1.jpg", "https://video.fbcdn.net/hd.mp4"), s.items.map { it.url })
        assertEquals(15.0, s.items[1].durationSec!!, 0.0)
        // Another account number in the address: the shared story still tells whose list it is. Never someone else's.
        assertEquals(2, FacebookParse.stories(page, "777", "S2").items.size)
        assertEquals(0, FacebookParse.stories(page, "777", "no").items.size)
    }

    @Test fun facebookVideoPageGivesOnlyThatVideo() {
        val page = """<script type="application/json">{"x":[{"id":"999999999","browser_native_hd_url":"https://video.fbcdn.net/other.mp4"},
          {"id":"1153360677466692","browser_native_sd_url":"https://video.fbcdn.net/sd.mp4","browser_native_hd_url":"https://video.fbcdn.net/hd.mp4"}]}</script>"""
        assertEquals("https://video.fbcdn.net/hd.mp4", FacebookParse.videoOf(page, "1153360677466692")!!.url)
        assertEquals(null, FacebookParse.videoOf(page, "5"))
    }

    @Test fun facebookIsAlwaysReadAsAComputer() {
        val phone = "Mozilla/5.0 (Linux; Android 17; SM-S938B; wv) Mobile"
        val S = com.chanuka.fitch.engine.social.SocialHttp
        assertFalse(S.agentFor(com.chanuka.fitch.engine.Site.FACEBOOK, phone)!!.contains("Mobile"))
        assertEquals(phone, S.agentFor(com.chanuka.fitch.engine.Site.INSTAGRAM, phone))
    }
}
