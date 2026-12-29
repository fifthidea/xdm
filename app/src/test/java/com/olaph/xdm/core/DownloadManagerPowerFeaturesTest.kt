package com.olaph.xdm.core

import com.olaph.xdm.data.AppSettings
import com.olaph.xdm.data.DownloadEntity
import com.olaph.xdm.data.DownloadStatus
import com.olaph.xdm.data.SettingsSource
import com.olaph.xdm.engine.DownloadEngine
import com.olaph.xdm.remux.RemuxException
import com.olaph.xdm.remux.RemuxResult
import com.olaph.xdm.remux.Remuxer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.time.LocalTime

class DownloadManagerPowerFeaturesTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var dao: DownloadManagerTest.FakeDao
    private lateinit var storeDir: File
    private lateinit var tempDir: File

    private val settingsFlow = MutableStateFlow(AppSettings(maxParallel = 1))
    private val fakeSettings = object : SettingsSource {
        override val flow: Flow<AppSettings> = settingsFlow
        override suspend fun current(): AppSettings = settingsFlow.value
    }
    private val fakeNetwork = object : NetworkState {
        override val metered: StateFlow<Boolean> = MutableStateFlow(false)
        override val online: StateFlow<Boolean> = MutableStateFlow(true)
        override val switches: Flow<Unit> = MutableSharedFlow()
    }
    private val fakeNotifier = object : DownloadNotifier {
        override fun onCompleted(download: DownloadEntity) = Unit
        override fun onFailed(download: DownloadEntity) = Unit
    }

    private fun fakeStore(): FileStore = object : FileStore {
        override fun save(temp: File, desiredName: String, mimeType: String?): Saved {
            val out = File(storeDir, desiredName)
            temp.copyTo(out, overwrite = true)
            return Saved(out.absolutePath, "Download/XDM/$desiredName", desiredName)
        }

        override fun delete(location: String): DeleteStatus =
            if (File(location).delete()) DeleteStatus.DELETED else DeleteStatus.MISSING

        override fun open(location: String): InputStream = File(location).inputStream()

        override fun rename(location: String, newName: String, currentDisplayPath: String?): Saved? {
            val src = File(location)
            if (!src.isFile) return null
            val dst = File(src.parentFile, newName)
            if (!src.renameTo(dst)) return null
            return Saved(dst.absolutePath, "Download/XDM/$newName", newName)
        }
    }

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        dao = DownloadManagerTest.FakeDao()
        storeDir = tmp.newFolder("saved")
        tempDir = tmp.newFolder("temp")
    }

    @After fun tearDown() {
        scope.cancel()
        runCatching { server.shutdown() }
    }

    @Test fun startNowBypassesClosedScheduleWindow() = runBlocking {
        // Schedule is 23:00-07:00 while current clock is 12:00 (held by schedule).
        settingsFlow.value = AppSettings(
            scheduleEnabled = true,
            scheduleStartMinute = 23 * 60,
            scheduleEndMinute = 7 * 60,
        )
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                val body = "hello world"
                return if (request.method == "HEAD") {
                    MockResponse().setResponseCode(200).setHeader("Content-Length", body.length)
                } else {
                    MockResponse().setResponseCode(200).setBody(body)
                }
            }
        }

        val manager = DownloadManager(
            scope = scope,
            dao = dao,
            settings = fakeSettings,
            engine = DownloadEngine(OkHttpClient()),
            fileSaver = fakeStore(),
            tempDir = tempDir,
            network = fakeNetwork,
            notifier = fakeNotifier,
            timeOfDay = { LocalTime.of(12, 0) },
        )

        val id = manager.add(server.url("/a.txt").toString(), "a.txt", 1, startNow = false)
        delay(150)
        assertEquals(DownloadStatus.QUEUED, dao.find(id)?.status)

        manager.startNow(id)
        withTimeout(5_000) {
            while (dao.find(id)?.status != DownloadStatus.COMPLETED) delay(50)
        }
        assertEquals(DownloadStatus.COMPLETED, dao.find(id)?.status)
    }

    @Test fun retryAllFailedRequeuesOnlyPublicFailedItems() = runBlocking {
        val manager = DownloadManager(
            scope = scope,
            dao = dao,
            settings = fakeSettings,
            engine = DownloadEngine(OkHttpClient()),
            fileSaver = fakeStore(),
            tempDir = tempDir,
            network = fakeNetwork,
            notifier = fakeNotifier,
            holdQueue = true,
        )
        val pubFailed = dao.insert(DownloadEntity(url = "https://x.test/1", fileName = "1.bin", status = DownloadStatus.FAILED, error = "net"))
        val privFailed = dao.insert(DownloadEntity(url = "https://x.test/2", fileName = "2.bin", status = DownloadStatus.FAILED, isPrivate = true))
        val pubPaused = dao.insert(DownloadEntity(url = "https://x.test/3", fileName = "3.bin", status = DownloadStatus.PAUSED))

        manager.retryAllFailed().join()
        assertEquals(DownloadStatus.QUEUED, dao.find(pubFailed)?.status)
        assertEquals(DownloadStatus.FAILED, dao.find(privFailed)?.status)
        assertEquals(DownloadStatus.PAUSED, dao.find(pubPaused)?.status)
    }

    @Test fun renamePublicRenamesCompletedFileAndRejectsPrivateOrIncomplete() = runBlocking {
        val file = File(storeDir, "old.zip").apply { writeText("zipbytes") }
        val completedId = dao.insert(
            DownloadEntity(
                url = "https://x.test/old.zip",
                fileName = "old.zip",
                status = DownloadStatus.COMPLETED,
                savedLocation = file.absolutePath,
                savedPath = "Download/XDM/old.zip",
                totalBytes = file.length(),
            ),
        )
        val pausedId = dao.insert(DownloadEntity(url = "https://x.test/p.zip", fileName = "p.zip", status = DownloadStatus.PAUSED))
        val privId = dao.insert(
            DownloadEntity(
                url = "https://x.test/sec.zip",
                fileName = "sec.zip",
                status = DownloadStatus.COMPLETED,
                savedLocation = file.absolutePath,
                isPrivate = true,
            ),
        )

        val manager = DownloadManager(
            scope = scope, dao = dao, settings = fakeSettings, engine = DownloadEngine(OkHttpClient()),
            fileSaver = fakeStore(), tempDir = tempDir, network = fakeNetwork, notifier = fakeNotifier, holdQueue = true,
        )

        assertNull(manager.renamePublic(pausedId, "x.zip"))
        assertNull(manager.renamePublic(privId, "x.zip"))

        val renamed = manager.renamePublic(completedId, "new_name.zip")
        assertEquals("new_name.zip", renamed)
        assertFalse(file.exists())
        assertTrue(File(storeDir, "new_name.zip").isFile)
        assertEquals("new_name.zip", dao.find(completedId)?.fileName)
        assertEquals("Download/XDM/new_name.zip", dao.find(completedId)?.savedPath)
    }

    @Test fun convertTsToMp4ReplacesFileOnSuccessAndKeepsOriginalOnFailure() = runBlocking {
        val tsGood = File(storeDir, "clip.ts").apply { writeBytes(ByteArray(1024) { 7 }) }
        val goodId = dao.insert(
            DownloadEntity(
                url = "https://x.test/clip.m3u8",
                fileName = "clip.ts",
                status = DownloadStatus.COMPLETED,
                savedLocation = tsGood.absolutePath,
                savedPath = "Download/XDM/clip.ts",
                totalBytes = tsGood.length(),
            ),
        )
        val okRemuxer = object : Remuxer {
            override suspend fun remux(input: File, output: File, onProgress: (Long, Long) -> Unit): RemuxResult {
                output.writeBytes(ByteArray(512) { 9 })
                onProgress(512, 512)
                return RemuxResult("mp4", "video/mp4", 10_000_000, 10, 10, 10, 10, 0)
            }
        }
        val managerOk = DownloadManager(
            scope = scope, dao = dao, settings = fakeSettings, engine = DownloadEngine(OkHttpClient()),
            fileSaver = fakeStore(), tempDir = tempDir, network = fakeNetwork, notifier = fakeNotifier,
            remuxer = okRemuxer, holdQueue = true,
        )

        val resOk = managerOk.convertTsToMp4(goodId)
        assertTrue(resOk is ConvertResult.Converted)
        assertEquals("clip.mp4", (resOk as ConvertResult.Converted).fileName)
        assertFalse("old .ts should be deleted after successful save", tsGood.exists())
        assertTrue(File(storeDir, "clip.mp4").isFile)
        assertEquals("clip.mp4", dao.find(goodId)?.fileName)

        // Failure case: original .ts stays untouched.
        val tsBad = File(storeDir, "bad.ts").apply { writeBytes(ByteArray(256) { 3 }) }
        val badId = dao.insert(
            DownloadEntity(
                url = "https://x.test/bad.m3u8",
                fileName = "bad.ts",
                status = DownloadStatus.COMPLETED,
                savedLocation = tsBad.absolutePath,
                savedPath = "Download/XDM/bad.ts",
                totalBytes = tsBad.length(),
            ),
        )
        val failRemuxer = object : Remuxer {
            override suspend fun remux(input: File, output: File, onProgress: (Long, Long) -> Unit): RemuxResult {
                throw RemuxException("unsupported codec")
            }
        }
        val managerFail = DownloadManager(
            scope = scope, dao = dao, settings = fakeSettings, engine = DownloadEngine(OkHttpClient()),
            fileSaver = fakeStore(), tempDir = tempDir, network = fakeNetwork, notifier = fakeNotifier,
            remuxer = failRemuxer, holdQueue = true,
        )
        val resFail = managerFail.convertTsToMp4(badId)
        assertTrue(resFail is ConvertResult.Failed)
        assertTrue("original .ts must stay intact on failure", tsBad.isFile)
        assertEquals("bad.ts", dao.find(badId)?.fileName)
    }
}
