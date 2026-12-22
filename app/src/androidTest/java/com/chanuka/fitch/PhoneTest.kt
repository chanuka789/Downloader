package com.chanuka.fitch

import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chanuka.fitch.data.DownloadJob
import com.chanuka.fitch.data.Status
import com.chanuka.fitch.engine.EngineState
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.storage.DirectDownload
import com.chanuka.fitch.storage.Merger
import com.chanuka.fitch.storage.Thumbs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What only a real Android can show: joining video and sound, the engine starting, saving, the queue. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app = ins.targetContext
    private val dir = File(app.cacheDir, "phone-test").apply { mkdirs() }

    private fun asset(name: String) = File(dir, name).apply { ins.context.assets.open(name).use { i -> outputStream().use { i.copyTo(it) } } }
    private fun lengthMs(f: File) = MediaMetadataRetriever().run { setDataSource(f.absolutePath); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }

    private fun check(video: String, ext: String, videoMime: String, audioMime: String) {
        val out = Merger.joinAny(asset(video), asset("aac.m4a"), File(dir, "out-$video"))
        assertEquals(ext, out.extension)
        val t = Merger.tracks(out)
        assertEquals(videoMime, t.video); assertEquals(audioMime, t.audio)
        assertTrue("length ${lengthMs(out)}", lengthMs(out) in 2700..3400)
    }

    @Test fun facebookVp9WithAacBecomesWebm() { assumeTrue(Build.VERSION.SDK_INT >= 31); check("vp9.mp4", "webm", "video/x-vnd.on2.vp9", "audio/opus") }
    @Test fun h264WithAacBecomesMp4() = check("h264.mp4", "mp4", "video/avc", "audio/mp4a-latm")
    @Test fun av1WithAacBecomesMp4() { assumeTrue(Build.VERSION.SDK_INT >= 34); check("av1.mp4", "mp4", "video/av01", "audio/mp4a-latm") }

    @Test fun rawStreamBecomesMp4() {
        val f = asset("stream.ts")
        assertTrue(Merger.isRawStream(f))
        val t = Merger.tracks(Merger.join(listOf(f), File(dir, "ts-out")))
        assertEquals("video/avc", t.video); assertEquals("audio/mp4a-latm", t.audio)
    }

    @Test fun engineStarts() = runBlocking {
        val repo = Repo.get(app)
        repo.engines.ensureStarted()
        // A fresh install also updates the engine right away: wait for that to end.
        kotlinx.coroutines.withTimeout(120_000) { repo.engines.state.first { it is EngineState.Ready } }
        Unit
    }

    @Test fun saveShowDelete() {
        val repo = Repo.get(app)
        val saved = repo.saver.save(asset("h264.mp4"), Site.OTHER, "Phone test")
        assertTrue(saved.size > 0)
        assertNotNull(Thumbs.of(app, saved, 200))
        repo.saver.delete(saved)
        assertTrue(runCatching { app.contentResolver.openInputStream(android.net.Uri.parse(saved.uri))!!.close() }.isFailure)
    }

    @Test fun halfFileIsContinued() = runBlocking {
        val url = "https://raw.githubusercontent.com/chanuka789/Downloader/54d708f/LICENSE"
        val whole = File(dir, "whole").apply { delete() }
        DirectDownload.fetch(url, whole, "test") { _, _ -> }
        val half = File(dir, "half").apply { writeBytes(whole.readBytes().copyOf(10_000)) }
        DirectDownload.fetch(url, half, "test") { _, _ -> }
        assertArrayEquals(whole.readBytes(), half.readBytes())
    }

    @Test fun queueOrderPauseAndClear() = runBlocking {
        val dao = Repo.get(app).db.downloads()
        dao.deleteAll()
        fun job(t: String) = DownloadJob(title = t, site = "OTHER", thumbnail = null, summary = "", request = "{}")
        val a = dao.insert(job("a")); val b = dao.insert(job("b"))
        assertEquals(a, dao.next()!!.id)
        dao.stop(a, Status.PAUSED.name)
        assertEquals("pausing one leaves the next", b, dao.next()!!.id)
        dao.requeue(a)
        assertEquals(a, dao.next()!!.id)
        dao.setStatus(a, "DONE", null); dao.setStatus(b, "FAILED", "x")
        dao.clear(listOf("FAILED", "CANCELED"))
        assertNotNull("clearing Failed keeps Done", dao.get(a))
        assertEquals(null, dao.get(b))
        dao.deleteAll()
    }
}
