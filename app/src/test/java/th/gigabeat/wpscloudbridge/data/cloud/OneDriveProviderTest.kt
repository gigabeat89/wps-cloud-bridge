package th.gigabeat.wpscloudbridge.data.cloud

import kotlinx.coroutines.test.runTest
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
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import java.io.File
import java.time.Instant

class OneDriveProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var provider: OneDriveProvider

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        provider = OneDriveProvider(
            httpClient = OkHttpClient(),
            accessTokenProvider = { "test-access-token" },
            baseUrl = server.url("/v1.0").toString()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun getAccountProfile_fetchesUserAndDriveQuota() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "user-123",
                      "displayName": "Somchai Test",
                      "mail": "somchai@example.com",
                      "userPrincipalName": "somchai@tenant.onmicrosoft.com"
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "drive-abc",
                      "quota": {
                        "used": 102400,
                        "total": 5368709120
                      }
                    }
                    """.trimIndent()
                )
        )

        val profile = provider.getAccountProfile("acc-1")

        assertEquals("user-123", profile.remoteAccountId)
        assertEquals("somchai@example.com", profile.email)
        assertEquals("Somchai Test", profile.displayName)
        assertEquals(102400L, profile.quotaUsedBytes)
        assertEquals(5368709120L, profile.quotaTotalBytes)

        val req1 = server.takeRequest()
        assertEquals("GET", req1.method)
        assertEquals("/v1.0/me", req1.path)
        assertEquals("Bearer test-access-token", req1.getHeader("Authorization"))

        val req2 = server.takeRequest()
        assertEquals("GET", req2.method)
        assertEquals("/v1.0/me/drive", req2.path)
        assertEquals("Bearer test-access-token", req2.getHeader("Authorization"))
    }

    @Test
    fun listChildren_followsNextLinkAndSortsFoldersFirst() = runTest {
        val nextPageUrl = server.url("/v1.0/me/drive/root/children?\$skiptoken=page2").toString()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "value": [
                        {
                          "id": "file-1",
                          "name": "zeta.docx",
                          "size": 2048,
                          "eTag": "\"etag-file-1\"",
                          "lastModifiedDateTime": "2026-12-20T12:00:00Z",
                          "webUrl": "https://onedrive.live.com/zeta",
                          "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" },
                          "parentReference": { "id": "root-id", "path": "/drive/root:" }
                        },
                        {
                          "id": "folder-b",
                          "name": "Budget",
                          "size": 0,
                          "folder": { "childCount": 3 },
                          "parentReference": { "id": "root-id", "path": "/drive/root:" }
                        }
                      ],
                      "@odata.nextLink": "$nextPageUrl"
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "value": [
                        {
                          "id": "file-2",
                          "name": "Alpha.xlsx",
                          "size": 4096,
                          "eTag": "\"etag-file-2\"",
                          "lastModifiedDateTime": "2026-12-20T12:30:00.500Z",
                          "file": { "mimeType": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" },
                          "parentReference": { "id": "root-id", "path": "/drive/root:/Work" },
                          "deleted": { "state": "deleted" }
                        },
                        {
                          "id": "folder-a",
                          "name": "archive",
                          "size": 0,
                          "folder": { "childCount": 1 },
                          "parentReference": { "id": "root-id", "path": "/drive/root:" }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val items = provider.listChildren("acc-1", null)

        assertEquals(4, items.size)
        // Sorted: folders first (archive, Budget), then files (Alpha.xlsx, zeta.docx)
        assertEquals("archive", items[0].name)
        assertTrue(items[0].isFolder)
        assertEquals("Budget", items[1].name)
        assertTrue(items[1].isFolder)
        assertEquals("Alpha.xlsx", items[2].name)
        assertFalse(items[2].isFolder)
        assertEquals("/Work/Alpha.xlsx", items[2].pathDisplay)
        assertTrue(items[2].isTrashed)
        assertEquals(Instant.parse("2026-12-20T12:30:00.500Z").toEpochMilli(), items[2].modifiedTimeMillis)
        assertEquals("zeta.docx", items[3].name)
        assertEquals("\"etag-file-1\"", items[3].eTag)
        assertEquals("/zeta.docx", items[3].pathDisplay)
        assertEquals("https://onedrive.live.com/zeta", items[3].webViewLink)
        assertEquals(Instant.parse("2026-12-20T12:00:00Z").toEpochMilli(), items[3].modifiedTimeMillis)

        assertEquals("/v1.0/me/drive/root/children", server.takeRequest().path)
        assertEquals("/v1.0/me/drive/root/children?\$skiptoken=page2", server.takeRequest().path)
    }

    @Test
    fun searchFiles_escapesSingleQuoteAndEncodesThaiUtf8() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{ "value": [] }""")
        )

        provider.searchFiles("acc-1", "รายงาน O'Brien")

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertTrue(
            "Expected escaped single quote and UTF-8 Thai encoding, got: ${req.path}",
            req.path!!.startsWith("/v1.0/me/drive/root/search(q='")
        )
        assertTrue(
            "Expected O''Brien encoded in query, got: ${req.path}",
            req.path!!.contains("O%27%27Brien")
        )
        assertTrue(
            "Expected UTF-8 percent-encoded Thai text, got: ${req.path}",
            req.path!!.contains("%E0%B8%A3%E0%B8%B2%E0%B8%A2%E0%B8%87%E0%B8%B2%E0%B8%99")
        )
        assertEquals("Bearer test-access-token", req.getHeader("Authorization"))
    }

    @Test
    fun downloadFile_streamsContentWithProgressAndReturnsMetadata() = runTest {
        val payload = ByteArray(16 * 1024) { (it % 127).toByte() }
        val redirectTarget = server.url("/download/actual-content").toString()
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", redirectTarget)
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(okio.Buffer().write(payload))
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "item-dl",
                      "name": "report.docx",
                      "size": ${payload.size},
                      "eTag": "\"etag-dl\"",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )

        val destFile = File(tempFolder.root, "sub/report.docx")
        val progressCalls = mutableListOf<Pair<Long, Long>>()

        val metadata = provider.downloadFile("acc-1", "item-dl", destFile) { read, total ->
            progressCalls.add(read to total)
        }

        assertTrue(destFile.exists())
        assertEquals(payload.size, destFile.readBytes().size)
        assertTrue(progressCalls.isNotEmpty())
        assertEquals(payload.size.toLong(), progressCalls.last().first)
        assertEquals(payload.size.toLong(), progressCalls.last().second)
        assertEquals("item-dl", metadata.id)
        assertEquals("\"etag-dl\"", metadata.eTag)
    }

    @Test
    fun uploadUpdate_simplePut_sendsIfMatchAndReturnsSuccess() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "item-1",
                      "name": "doc.docx",
                      "size": 11,
                      "eTag": "\"etag-v2\"",
                      "lastModifiedDateTime": "2026-12-20T14:00:00Z",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )

        val sourceFile = tempFolder.newFile("doc.docx").apply { writeText("hello world") }
        val tracked = trackedFile(remoteFileId = "item-1", remoteEtag = "\"etag-v1\"", localPath = sourceFile.absolutePath)

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = false)

        assertTrue(result is UploadResult.Success)
        assertEquals("\"etag-v2\"", (result as UploadResult.Success).updatedItem.eTag)

        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/v1.0/me/drive/items/item-1/content", req.path)
        assertEquals("\"etag-v1\"", req.getHeader("If-Match"))
        assertEquals("Bearer test-access-token", req.getHeader("Authorization"))
        assertEquals("hello world", req.body.readUtf8())
    }

    @Test
    fun uploadUpdate_onHttp412_returnsConflictWithRemoteMetadata() = runTest {
        server.enqueue(MockResponse().setResponseCode(412).setBody("""{"error":{"code":"preconditionFailed"}}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "item-1",
                      "name": "doc.docx",
                      "size": 999,
                      "eTag": "\"etag-remote-newer\"",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )

        val sourceFile = tempFolder.newFile("doc.docx").apply { writeText("local edit") }
        val tracked = trackedFile(remoteFileId = "item-1", remoteEtag = "\"etag-v1\"", localPath = sourceFile.absolutePath)

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = false)

        assertTrue(result is UploadResult.Conflict)
        val conflict = result as UploadResult.Conflict
        assertEquals("\"etag-remote-newer\"", conflict.remoteItem.eTag)
        assertEquals(999L, conflict.remoteItem.sizeBytes)
    }

    @Test
    fun uploadUpdate_forceOverwrite_omitsIfMatchHeader() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "item-1",
                      "name": "doc.docx",
                      "size": 9,
                      "eTag": "\"etag-forced\"",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )

        val sourceFile = tempFolder.newFile("doc.docx").apply { writeText("overwrite") }
        val tracked = trackedFile(remoteFileId = "item-1", remoteEtag = "\"etag-v1\"", localPath = sourceFile.absolutePath)

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = true)

        assertTrue(result is UploadResult.Success)
        val req = server.takeRequest()
        assertNull(req.getHeader("If-Match"))
    }

    @Test
    fun uploadUpdate_largeFile_usesResumableUploadSessionWithoutAuthHeaderOnUploadUrl() = runTest {
        val totalSize = (4 * 1024 * 1024) + 100
        val largeFile = tempFolder.newFile("large.docx").apply {
            writeBytes(ByteArray(totalSize) { (it % 251).toByte() })
        }
        val uploadSessionUrl = server.url("/upload-session/abc123").toString()

        // Pre-check metadata
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "large-1",
                      "name": "large.docx",
                      "size": $totalSize,
                      "eTag": "\"etag-v1\"",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )
        // Create upload session
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{ "uploadUrl": "$uploadSessionUrl" }""")
        )
        // Chunk 1 (3,276,800 bytes)
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{ "nextExpectedRanges": ["3276800-"] }"""))
        // Chunk 2 (remaining bytes)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "large-1",
                      "name": "large.docx",
                      "size": $totalSize,
                      "eTag": "\"etag-v2-large\"",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )

        val tracked = trackedFile(remoteFileId = "large-1", remoteEtag = "\"etag-v1\"", localPath = largeFile.absolutePath)
        val result = provider.uploadUpdate("acc-1", tracked, largeFile, forceOverwrite = false)

        assertTrue(result is UploadResult.Success)
        assertEquals("\"etag-v2-large\"", (result as UploadResult.Success).updatedItem.eTag)

        val metaReq = server.takeRequest()
        assertEquals("GET", metaReq.method)
        assertEquals("Bearer test-access-token", metaReq.getHeader("Authorization"))

        val sessionReq = server.takeRequest()
        assertEquals("POST", sessionReq.method)
        assertEquals("/v1.0/me/drive/items/large-1/createUploadSession", sessionReq.path)
        assertEquals("Bearer test-access-token", sessionReq.getHeader("Authorization"))
        assertTrue(sessionReq.body.readUtf8().contains("\"@microsoft.graph.conflictBehavior\":\"replace\""))

        val chunk1 = server.takeRequest()
        assertEquals("PUT", chunk1.method)
        assertEquals("/upload-session/abc123", chunk1.path)
        assertNull("Pre-authenticated uploadUrl must NOT receive Authorization header", chunk1.getHeader("Authorization"))
        assertEquals("bytes 0-3276799/$totalSize", chunk1.getHeader("Content-Range"))
        assertEquals(3276800L, chunk1.bodySize)

        val chunk2 = server.takeRequest()
        assertEquals("PUT", chunk2.method)
        assertEquals("/upload-session/abc123", chunk2.path)
        assertNull("Pre-authenticated uploadUrl must NOT receive Authorization header", chunk2.getHeader("Authorization"))
        assertEquals("bytes 3276800-${totalSize - 1}/$totalSize", chunk2.getHeader("Content-Range"))
        assertEquals((totalSize - 3276800).toLong(), chunk2.bodySize)
    }

    @Test
    fun createFolder_postsExpectedPayload() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """
                    {
                      "id": "new-folder-id",
                      "name": "Reports",
                      "folder": { "childCount": 0 }
                    }
                    """.trimIndent()
                )
        )

        val created = provider.createFolder("acc-1", "parent-1", "Reports")

        assertEquals("new-folder-id", created.id)
        assertEquals("Reports", created.name)
        assertTrue(created.isFolder)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1.0/me/drive/items/parent-1/children", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"name\":\"Reports\""))
        assertTrue(body.contains("\"folder\":{}"))
        assertTrue(body.contains("\"@microsoft.graph.conflictBehavior\":\"rename\""))
    }

    @Test
    fun renameItem_patchesName() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "item-9",
                      "name": "Renamed.docx",
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" }
                    }
                    """.trimIndent()
                )
        )

        val renamed = provider.renameItem("acc-1", "item-9", "Renamed.docx")

        assertEquals("Renamed.docx", renamed.name)
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/v1.0/me/drive/items/item-9", req.path)
        assertTrue(req.body.readUtf8().contains("\"name\":\"Renamed.docx\""))
    }

    @Test
    fun moveToTrash_deletesItemAndAccepts204() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        provider.moveToTrash("acc-1", "item-trash")

        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/v1.0/me/drive/items/item-trash", req.path)
    }

    @Test
    fun createShareLink_postsCreateLinkAndReturnsWebUrl() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "link-1",
                      "link": {
                        "type": "view",
                        "scope": "anonymous",
                        "webUrl": "https://1drv.ms/w/s!exampleLink"
                      }
                    }
                    """.trimIndent()
                )
        )

        val url = provider.createShareLink("acc-1", "item-share")

        assertEquals("https://1drv.ms/w/s!exampleLink", url)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1.0/me/drive/items/item-share/createLink", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"type\":\"view\""))
        assertTrue(body.contains("\"scope\":\"anonymous\""))
    }

    @Test
    fun moveItem_patchesParentReferenceAndOptionalName() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "item-1",
                      "name": "Moved.docx",
                      "size": 123,
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" },
                      "parentReference": { "id": "dest-folder", "path": "/drive/root:/Archive" }
                    }
                    """.trimIndent()
                )
        )

        val moved = provider.moveItem("acc-1", "item-1", "dest-folder", "src-folder", "Moved.docx")

        assertEquals("Moved.docx", moved.name)
        assertEquals("dest-folder", moved.parentId)
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/v1.0/me/drive/items/item-1", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"id\":\"dest-folder\""))
        assertTrue(body.contains("\"name\":\"Moved.docx\""))
    }

    @Test
    fun copyFile_pollsMonitorLocationAndReturnsCopiedItem() = runTest {
        val monitorUrl = server.url("/copy-monitor/123").toString()
        server.enqueue(MockResponse().setResponseCode(202).addHeader("Location", monitorUrl))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"status":"completed","resourceId":"copied-99"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "copied-99",
                      "name": "Report (1).docx",
                      "size": 512,
                      "file": { "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document" },
                      "parentReference": { "id": "dest-folder" }
                    }
                    """.trimIndent()
                )
        )

        val copied = provider.copyFile("acc-1", "item-1", "dest-folder", "Report (1).docx")

        assertEquals("copied-99", copied.id)
        assertEquals("Report (1).docx", copied.name)
        val copyReq = server.takeRequest()
        assertEquals("POST", copyReq.method)
        assertEquals("/v1.0/me/drive/items/item-1/copy", copyReq.path)
        val monitorReq = server.takeRequest()
        assertEquals("GET", monitorReq.method)
        assertEquals("/copy-monitor/123", monitorReq.path)
        val metaReq = server.takeRequest()
        assertEquals("GET", metaReq.method)
        assertEquals("/v1.0/me/drive/items/copied-99", metaReq.path)
    }

    private fun trackedFile(
        remoteFileId: String,
        remoteEtag: String?,
        localPath: String
    ) = TrackedFileEntity(
        localKey = TrackedFileEntity.keyOf("acc-1", remoteFileId),
        accountId = "acc-1",
        provider = CloudProviderType.ONEDRIVE,
        remoteFileId = remoteFileId,
        fileName = File(localPath).name,
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        localPath = localPath,
        remoteEtag = remoteEtag
    )
}
