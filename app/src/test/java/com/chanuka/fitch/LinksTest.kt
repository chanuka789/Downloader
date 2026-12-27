package com.chanuka.fitch

import com.chanuka.fitch.engine.FbKind
import com.chanuka.fitch.engine.IgLink
import com.chanuka.fitch.engine.Links
import com.chanuka.fitch.engine.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    @Test fun findsLinkInsideSharedText() {
        assertEquals("https://youtu.be/abc123", Links.firstUrl("Watch this! https://youtu.be/abc123 via the app"))
        assertEquals("https://www.instagram.com/reel/C9x/?igsh=1", Links.firstUrl("https://www.instagram.com/reel/C9x/?igsh=1."))
    }

    @Test fun upgradesHttpAndRejectsJunk() {
        assertEquals("https://example.com/v", Links.firstUrl("http://example.com/v"))
        assertNull(Links.firstUrl("no link here"))
        assertNull(Links.firstUrl(null))
        assertNull(Links.parse("http://example.com"))
        assertNull(Links.parse("javascript:alert(1)"))
    }

    @Test fun sites() {
        assertEquals(Site.YOUTUBE, Links.parse("https://m.youtube.com/watch?v=x")!!.site)
        assertEquals(Site.YOUTUBE, Links.parse("https://youtu.be/x")!!.site)
        assertEquals(Site.TIKTOK, Links.parse("https://vm.tiktok.com/abc/")!!.site)
        assertEquals(Site.X, Links.parse("https://x.com/a/status/1")!!.site)
        assertEquals(Site.OTHER, Links.parse("https://vimeo.com/1")!!.site)
    }

    @Test fun instagramKinds() {
        assertEquals(IgLink.Post("C9xAbc"), Links.parse("https://www.instagram.com/p/C9xAbc/?img_index=2")!!.ig)
        assertEquals(IgLink.Post("C9xAbc"), Links.parse("https://www.instagram.com/reel/C9xAbc/")!!.ig)
        assertEquals(IgLink.Post("C9xAbc"), Links.parse("https://www.instagram.com/someone/p/C9xAbc/")!!.ig)
        assertEquals(IgLink.Story("someone", "3456"), Links.parse("https://www.instagram.com/stories/someone/3456/")!!.ig)
        assertEquals(IgLink.Story("someone", null), Links.parse("https://instagram.com/stories/someone/")!!.ig)
        assertEquals(IgLink.Highlight("1789"), Links.parse("https://www.instagram.com/stories/highlights/1789/")!!.ig)
        // "highlight:17890" in URL-safe base64
        assertEquals(IgLink.Highlight("17890"), Links.parse("https://www.instagram.com/s/aGlnaGxpZ2h0OjE3ODkw?story_media_id=1")!!.ig)
        assertEquals(IgLink.Profile("nimasha.travels"), Links.parse("https://www.instagram.com/nimasha.travels/")!!.ig)
        assertNull(Links.parse("https://www.instagram.com/explore/")!!.ig)
    }

    @Test fun facebookShortLinks() {
        listOf("https://www.facebook.com/share/1AUvLjZt2w/", "https://www.facebook.com/share/p/abc/", "https://www.facebook.com/share/v/1Z2MX1HGLn/",
            "https://www.facebook.com/share/r/abc/?mibextid=x", "https://m.facebook.com/share/abc", "https://fb.watch/abc/", "https://fb.me/abc",
            "https://www.instagram.com/share/reel/BAabc/", "https://www.instagram.com/share/BAabc").forEach { assertTrue(it, Links.isShort(it)) }
        listOf("https://www.facebook.com/reel/1153360677466692/", "https://www.facebook.com/watch/?v=1", "https://www.instagram.com/reel/Cx/", "https://notfacebook.com.evil.com/share/v/1").forEach { assertFalse(it, Links.isShort(it)) }
        assertEquals("https://www.facebook.com/reel/1153360677466692/", Links.cleanFacebook("https://www.facebook.com/reel/1153360677466692/?rdid=m3&share_url=https%3A%2F%2Fx"))
        assertEquals("https://youtu.be/abc", Links.firstUrl("https://l.facebook.com/l.php?u=https%3A%2F%2Fyoutu.be%2Fabc&h=AT0"))
        assertNull(Links.instagram(listOf("share")))
        val story = Links.cleanFacebook("https://www.facebook.com/stories/105/UzpfSQ==/?view_single=1&rdid=x")
        assertEquals("https://www.facebook.com/stories/105/UzpfSQ==/", story)
        assertEquals(FbKind.STORY, Links.parse(story)!!.fb)
        assertEquals("105" to "UzpfSQ==", Links.facebookStory(story))
        assertEquals("https://www.facebook.com/photo/?fbid=1", Links.cleanFacebook("https://www.facebook.com/photo/?fbid=1&rdid=x&share_url=y"))
    }

    @Test fun facebookKinds() {
        assertEquals(FbKind.VIDEO, Links.parse("https://fb.watch/abc/")!!.fb)
        assertEquals(FbKind.VIDEO, Links.parse("https://www.facebook.com/reel/123")!!.fb)
        assertEquals(FbKind.VIDEO, Links.parse("https://www.facebook.com/share/r/abc/")!!.fb)
        assertEquals(FbKind.VIDEO, Links.parse("https://www.facebook.com/page/videos/123/")!!.fb)
        assertEquals(FbKind.PHOTO, Links.parse("https://www.facebook.com/photo/?fbid=1&set=a.2")!!.fb)
        assertEquals(FbKind.PHOTO, Links.parse("https://m.facebook.com/photo.php?fbid=1")!!.fb)
        assertEquals(FbKind.ALBUM, Links.parse("https://www.facebook.com/media/set/?set=a.123")!!.fb)
        assertEquals(FbKind.STORY, Links.parse("https://www.facebook.com/stories/123/abc/")!!.fb)
        assertEquals(FbKind.POST, Links.parse("https://www.facebook.com/share/p/xyz/")!!.fb)
    }
}

class SignInUaTest {
    @Test fun looksLikeNormalBrowser() {
        val wv = "Mozilla/5.0 (Linux; Android 12; NOH-AN00 Build/HUAWEINOH-AN00; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/114.0.5735.196 Mobile Safari/537.36"
        assertEquals("Mozilla/5.0 (Linux; Android 12; NOH-AN00 Build/HUAWEINOH-AN00) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.5735.196 Mobile Safari/537.36",
            com.chanuka.fitch.auth.SignInUa.browserLike(wv))
    }
}

class SignInLogTest {
    @Test fun addressesLoseTheirCodes() {
        assertEquals("https://www.instagram.com/accounts/login/two_factor", com.chanuka.fitch.auth.SignInUa.safeUrl("https://www.instagram.com/accounts/login/two_factor?code=123456&token=abc#x"))
    }
}

class PasskeyStepTest {
    @Test fun detectsInstagramPasskeyWindow() {
        assertTrue(com.chanuka.fitch.auth.SignInUa.isPasskeyStep("https://accounts.meta.com/passkey/iframe/assert/?x=1"))
        assertFalse(com.chanuka.fitch.auth.SignInUa.isPasskeyStep("https://www.instagram.com/accounts/login/"))
    }
}
