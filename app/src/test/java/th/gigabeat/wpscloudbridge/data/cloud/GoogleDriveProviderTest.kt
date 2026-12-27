package th.gigabeat.wpscloudbridge.data.cloud

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.data.local.db.CloudProviderType
import th.gigabeat.wpscloudbridge.data.local.db.TrackedFileEntity
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import th.gigabeat.wpscloudbridge.domain.model.UploadResult
import th.gigabeat.wpscloudbridge.sync.trashUnchangedSource
import th.gigabeat.wpscloudbridge.sync.FakeTrackedFileDao
import th.gigabeat.wpscloudbridge.sync.requireCleanTransfer
import th.gigabeat.wpscloudbridge.data.local.db.SyncStatus
import java.io.File

class GoogleDriveProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var provider: GoogleDriveProvider

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/drive/v3").toString().trimEnd('/')
        val uploadBase = server.url("/upload/drive/v3").toString().trimEnd('/')
        provider = GoogleDriveProvider(
            httpClient = OkHttpClient(),
            accessTokenProvider = { "test-access-token" },
            baseUrl = base,
            uploadBaseUrl = uploadBase
        )
    }

    @Test fun revisionChangeBlocksTrashEvenWhenTimestampIsMissing() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":"1","name":"a.docx","mimeType":"application/octet-stream","headRevisionId":"a"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"1","name":"a.docx","mimeType":"application/octet-stream","headRevisionId":"b"}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        val before = provider.getMetadata("account", "1")
        assertEquals("a", before.headRevisionId)
        val result = runCatching { provider.trashUnchangedSource("account", before) }
        assertTrue(result.exceptionOrNull()?.message?.startsWith("Source changed") == true)
        assertEquals(2, server.requestCount)
    }

    @Test fun pendingChildBlocksFileAndAncestorMutations() = runTest {
        val dao = FakeTrackedFileDao()
        val file = CloudItem("1", "a.docx", "", false)
        dao.upsert(TrackedFileEntity("a_1", "a", CloudProviderType.GOOGLE_DRIVE, "1",
            parentRemoteId = "sub", fileName = file.name, mimeType = "", localPath = "",
            syncStatus = SyncStatus.PENDING_UPLOAD))
        server.enqueue(MockResponse().setBody("""{"id":"sub","name":"sub","mimeType":"application/vnd.google-apps.folder","parents":["dir"]}"""))
        for (item in listOf(file, CloudItem("dir", "folder", "", true))) {
            val result = runCatching { dao.requireCleanTransfer(provider, "a", item) }
            assertEquals("Pending sync: a.docx", result.exceptionOrNull()?.message)
        }
        assertEquals(1, server.requestCount)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun getAccountProfile_mapsUserAndQuota() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "user": {
                    "displayName": "Somchai Test",
                    "emailAddress": "somchai@example.com",
                    "photoLink": "https://example.com/avatar.png",
                    "permissionId": "perm-123"
                  },
                  "storageQuota": {
                    "usage": "1048576",
                    "limit": "16106127360"
                  }
                }
                """.trimIndent()
            )
        )

        val profile = provider.getAccountProfile("acc-1")
        assertEquals("somchai@example.com", profile.remoteAccountId)
        assertEquals("somchai@example.com", profile.email)
        assertEquals("Somchai Test", profile.displayName)
        assertEquals("https://example.com/avatar.png", profile.avatarUrl)
        assertEquals(1048576L, profile.quotaUsedBytes)
        assertEquals(16106127360L, profile.quotaTotalBytes)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("Bearer test-access-token", req.getHeader("Authorization"))
        assertEquals("/drive/v3/about", req.requestUrl?.encodedPath)
        assertEquals("user,storageQuota", req.requestUrl?.queryParameter("fields"))
    }

    @Test
    fun listChildren_followsNextPageTokenAndSortsFoldersFirst() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "nextPageToken": "page-2",
                  "files": [
                    {
                      "id": "f-b",
                      "name": "zeta.docx",
                      "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                      "size": "2048",
                      "modifiedTime": "2025-01-10T10:00:00Z",
                      "parents": ["root"]
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    {
                      "id": "dir-1",
                      "name": "Reports",
                      "mimeType": "application/vnd.google-apps.folder",
                      "parents": ["root"]
                    },
                    {
                      "id": "f-a",
                      "name": "Alpha.docx",
                      "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                      "size": "1024",
                      "modifiedTime": "2025-01-11T10:00:00Z",
                      "parents": ["root"]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val items = provider.listChildren("acc-1", null)
        assertEquals(3, items.size)
        assertEquals("Reports", items[0].name)
        assertTrue(items[0].isFolder)
        assertEquals("Alpha.docx", items[1].name)
        assertFalse(items[1].isFolder)
        assertEquals(1024L, items[1].sizeBytes)
        assertEquals("zeta.docx", items[2].name)

        val req1 = server.takeRequest()
        assertEquals("'root' in parents and trashed = false", req1.requestUrl?.queryParameter("q"))
        assertEquals("200", req1.requestUrl?.queryParameter("pageSize"))
        assertEquals("true", req1.requestUrl?.queryParameter("supportsAllDrives"))
        assertEquals("true", req1.requestUrl?.queryParameter("includeItemsFromAllDrives"))
        assertEquals(
            "nextPageToken,files(${GoogleDriveProvider.FILE_FIELDS})",
            req1.requestUrl?.queryParameter("fields")
        )

        val req2 = server.takeRequest()
        assertEquals("page-2", req2.requestUrl?.queryParameter("pageToken"))
    }

    @Test
    fun searchFiles_escapesThaiQuotesAndBackslashes() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    {
                      "id": "th-1",
                      "name": "รายงาน'ประจำปี\\2025.docx",
                      "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                      "size": "512"
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val query = "รายงาน'ประจำปี\\2025"
        val results = provider.searchFiles("acc-1", query)
        assertEquals(1, results.size)
        assertEquals("th-1", results[0].id)

        val req = server.takeRequest()
        assertEquals(
            "name contains 'รายงาน\\'ประจำปี\\\\2025' and trashed = false",
            req.requestUrl?.queryParameter("q")
        )
    }

    @Test
    fun downloadFile_streamsContentWithProgressAndReturnsMetadata() = runTest {
        val payload = "Hello WPS Cloud Bridge!".toByteArray()
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "doc-1",
                  "name": "notes.docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                  "size": "${payload.size}",
                  "headRevisionId": "rev-1",
                  "md5Checksum": "abc123"
                }
                """.trimIndent()
            )
        )

        val destFile = File(tempFolder.root, "sub/notes.docx")
        val progressUpdates = mutableListOf<Pair<Long, Long>>()
        val meta = provider.downloadFile("acc-1", "doc-1", destFile) { read, total ->
            progressUpdates.add(read to total)
        }

        assertEquals(payload.toList(), destFile.readBytes().toList())
        assertTrue(progressUpdates.isNotEmpty())
        assertEquals(payload.size.toLong(), progressUpdates.last().first)
        assertEquals(payload.size.toLong(), progressUpdates.last().second)
        assertEquals("rev-1", meta.headRevisionId)
        assertEquals("abc123", meta.md5Checksum)

        val dlReq = server.takeRequest()
        assertEquals("media", dlReq.requestUrl?.queryParameter("alt"))
        assertEquals("/drive/v3/files/doc-1", dlReq.requestUrl?.encodedPath)
    }

    @Test
    fun uploadUpdate_resumablePatchThenPutLocationSucceeds() = runTest {
        val sourceFile = tempFolder.newFile("report.docx").apply { writeText("updated content") }
        val tracked = sampleTrackedFile(
            remoteRevisionId = "rev-1",
            remoteMd5 = "md5-old",
            localPath = sourceFile.absolutePath
        )

        // Pre-check metadata matches local
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "report.docx",
                  "mimeType": "${tracked.mimeType}",
                  "headRevisionId": "rev-1",
                  "md5Checksum": "md5-old"
                }
                """.trimIndent()
            )
        )
        // Resumable initiation
        val uploadSessionUrl = server.url("/upload/session/123").toString()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Location", uploadSessionUrl)
        )
        // PUT content response
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "report.docx",
                  "mimeType": "${tracked.mimeType}",
                  "size": "${sourceFile.length()}",
                  "headRevisionId": "rev-2",
                  "md5Checksum": "md5-new"
                }
                """.trimIndent()
            )
        )

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = false)
        assertTrue(result is UploadResult.Success)
        val updated = (result as UploadResult.Success).updatedItem
        assertEquals("rev-2", updated.headRevisionId)
        assertEquals("md5-new", updated.md5Checksum)

        val metaReq = server.takeRequest()
        assertEquals("GET", metaReq.method)

        val initReq = server.takeRequest()
        assertEquals("PATCH", initReq.method)
        assertEquals("resumable", initReq.requestUrl?.queryParameter("uploadType"))
        assertEquals(tracked.mimeType, initReq.getHeader("X-Upload-Content-Type"))
        assertEquals(sourceFile.length().toString(), initReq.getHeader("X-Upload-Content-Length"))

        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/upload/session/123", putReq.requestUrl?.encodedPath)
        assertEquals("updated content", putReq.body.readUtf8())
    }

    @Test
    fun uploadUpdate_detectsHeadRevisionIdConflict() = runTest {
        val sourceFile = tempFolder.newFile("conflict-rev.docx").apply { writeText("local") }
        val tracked = sampleTrackedFile(
            remoteRevisionId = "rev-1",
            remoteMd5 = "md5-same",
            localPath = sourceFile.absolutePath
        )

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "report.docx",
                  "mimeType": "${tracked.mimeType}",
                  "headRevisionId": "rev-999",
                  "md5Checksum": "md5-same"
                }
                """.trimIndent()
            )
        )

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = false)
        assertTrue(result is UploadResult.Conflict)
        assertEquals("rev-999", (result as UploadResult.Conflict).remoteItem.headRevisionId)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun uploadUpdate_detectsMd5ChecksumConflict() = runTest {
        val sourceFile = tempFolder.newFile("conflict-md5.docx").apply { writeText("local") }
        val tracked = sampleTrackedFile(
            remoteRevisionId = "rev-1",
            remoteMd5 = "md5-old",
            localPath = sourceFile.absolutePath
        )

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "report.docx",
                  "mimeType": "${tracked.mimeType}",
                  "headRevisionId": "rev-1",
                  "md5Checksum": "md5-changed"
                }
                """.trimIndent()
            )
        )

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = false)
        assertTrue(result is UploadResult.Conflict)
        assertEquals("md5-changed", (result as UploadResult.Conflict).remoteItem.md5Checksum)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun uploadUpdate_forceOverwriteSkipsPreCheck() = runTest {
        val sourceFile = tempFolder.newFile("force.docx").apply { writeText("forced") }
        val tracked = sampleTrackedFile(
            remoteRevisionId = "rev-1",
            remoteMd5 = "md5-old",
            localPath = sourceFile.absolutePath
        )

        val uploadSessionUrl = server.url("/upload/session/force").toString()
        server.enqueue(MockResponse().setHeader("Location", uploadSessionUrl))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "report.docx",
                  "mimeType": "${tracked.mimeType}",
                  "headRevisionId": "rev-3"
                }
                """.trimIndent()
            )
        )

        val result = provider.uploadUpdate("acc-1", tracked, sourceFile, forceOverwrite = true)
        assertTrue(result is UploadResult.Success)
        assertEquals(2, server.requestCount)

        val firstReq = server.takeRequest()
        assertEquals("PATCH", firstReq.method)
        assertEquals("/upload/drive/v3/files/file-1", firstReq.requestUrl?.encodedPath)
    }

    @Test
    fun uploadNewFile_resumablePostAndOmitsParentsWhenEmpty() = runTest {
        val sourceFile = tempFolder.newFile("new.docx").apply { writeText("new doc") }
        val uploadSessionUrl = server.url("/upload/session/new").toString()
        server.enqueue(MockResponse().setHeader("Location", uploadSessionUrl))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "new-1",
                  "name": "new.docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                  "size": "7"
                }
                """.trimIndent()
            )
        )

        val created = provider.uploadNewFile(
            accountId = "acc-1",
            parentFolderId = "",
            fileName = "new.docx",
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            sourceFile = sourceFile
        )
        assertEquals("new-1", created.id)

        val initReq = server.takeRequest()
        assertEquals("POST", initReq.method)
        val initBody = initReq.body.readUtf8()
        assertTrue(initBody.contains("\"name\":\"new.docx\""))
        assertFalse(initBody.contains("parents"))

        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("new doc", putReq.body.readUtf8())
    }

    @Test
    fun createFolder_postsFolderMimeTypeWithRootDefault() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "folder-1",
                  "name": "Projects",
                  "mimeType": "${CloudItem.GOOGLE_FOLDER_MIME}",
                  "parents": ["root"]
                }
                """.trimIndent()
            )
        )

        val folder = provider.createFolder("acc-1", null, "Projects")
        assertTrue(folder.isFolder)
        assertEquals("folder-1", folder.id)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"name\":\"Projects\""))
        assertTrue(body.contains("\"mimeType\":\"${CloudItem.GOOGLE_FOLDER_MIME}\""))
        assertTrue(body.contains("\"parents\":[\"root\"]"))
    }

    @Test
    fun renameItem_patchesName() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "renamed.docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                }
                """.trimIndent()
            )
        )

        val renamed = provider.renameItem("acc-1", "file-1", "renamed.docx")
        assertEquals("renamed.docx", renamed.name)

        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/drive/v3/files/file-1", req.requestUrl?.encodedPath)
        assertEquals("{\"name\":\"renamed.docx\"}", req.body.readUtf8())
    }

    @Test
    fun moveToTrash_patchesTrashedTrue() = runTest {
        server.enqueue(MockResponse().setBody("{}"))

        provider.moveToTrash("acc-1", "file-1")

        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/drive/v3/files/file-1", req.requestUrl?.encodedPath)
        assertEquals("{\"trashed\":true}", req.body.readUtf8())
    }

    @Test
    fun createShareLink_createsPermissionAndReturnsWebViewLink() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":"anyoneWithLink"}"""))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "shared.docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                  "webViewLink": "https://drive.google.com/file/d/file-1/view?usp=sharing"
                }
                """.trimIndent()
            )
        )

        val link = provider.createShareLink("acc-1", "file-1")
        assertEquals("https://drive.google.com/file/d/file-1/view?usp=sharing", link)

        val permReq = server.takeRequest()
        assertEquals("POST", permReq.method)
        assertEquals("/drive/v3/files/file-1/permissions", permReq.requestUrl?.encodedPath)
        val permBody = permReq.body.readUtf8()
        assertTrue(permBody.contains("\"type\":\"anyone\""))
        assertTrue(permBody.contains("\"role\":\"reader\""))
    }

    @Test
    fun exportGoogleDocToOffice_exportsDocxAndReturnsBytesWritten() = runTest {
        val docxBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x11, 0x22, 0x33)
        server.enqueue(MockResponse().setBody(Buffer().write(docxBytes)))

        val destFile = File(tempFolder.root, "exported.docx")
        val targetMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val written = provider.exportGoogleDocToOffice("acc-1", "gdoc-1", targetMime, destFile)

        assertEquals(docxBytes.size.toLong(), written)
        assertEquals(docxBytes.toList(), destFile.readBytes().toList())

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/drive/v3/files/gdoc-1/export", req.requestUrl?.encodedPath)
        assertEquals(targetMime, req.requestUrl?.queryParameter("mimeType"))
    }

    @Test
    fun moveItem_patchesAddAndRemoveParents() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-1",
                  "name": "Moved.docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                  "parents": ["dest-1"]
                }
                """.trimIndent()
            )
        )

        val moved = provider.moveItem("acc-1", "file-1", "dest-1", "src-1", "Moved.docx")

        assertEquals("dest-1", moved.parentId)
        assertEquals("Moved.docx", moved.name)
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/drive/v3/files/file-1", req.requestUrl?.encodedPath)
        assertEquals("dest-1", req.requestUrl?.queryParameter("addParents"))
        assertEquals("src-1", req.requestUrl?.queryParameter("removeParents"))
        assertTrue(req.body.readUtf8().contains("\"name\":\"Moved.docx\""))
    }

    @Test
    fun copyFile_postsCopyToDestinationParent() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-copy-2",
                  "name": "Report (1).docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                  "parents": ["dest-1"]
                }
                """.trimIndent()
            )
        )

        val copied = provider.copyFile("acc-1", "file-1", "dest-1", "Report (1).docx")

        assertEquals("file-copy-2", copied.id)
        assertEquals("Report (1).docx", copied.name)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/drive/v3/files/file-1/copy", req.requestUrl?.encodedPath)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"parents\":[\"dest-1\"]"))
        assertTrue(body.contains("\"name\":\"Report (1).docx\""))
    }

    @Test
    fun listSharedWithMe_queriesSharedItemsAndResolvesShortcuts() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    {
                      "id": "shortcut-1",
                      "name": "Shared Project",
                      "mimeType": "application/vnd.google-apps.shortcut",
                      "owners": [{ "displayName": "Narin Ops", "emailAddress": "narin@example.com" }],
                      "shortcutDetails": {
                        "targetId": "real-folder-42",
                        "targetMimeType": "application/vnd.google-apps.folder"
                      }
                    },
                    {
                      "id": "shared-sheet-9",
                      "name": "Budget.xlsx",
                      "mimeType": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                      "size": "5120",
                      "owners": [{ "emailAddress": "finance@example.com" }]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val items = provider.listSharedWithMe("acc-1")
        assertEquals(2, items.size)
        val folder = items[0]
        val file = items[1]

        assertTrue(folder.isFolder)
        assertEquals("real-folder-42", folder.id)
        assertEquals("Shared Project", folder.name)
        assertEquals("Narin Ops", folder.sharedBy)
        assertTrue(folder.isSharedWithMe)

        assertFalse(file.isFolder)
        assertEquals("shared-sheet-9", file.id)
        assertEquals("finance@example.com", file.sharedBy)
        assertTrue(file.isSharedWithMe)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("sharedWithMe = true and trashed = false", req.requestUrl?.queryParameter("q"))
        assertEquals("true", req.requestUrl?.queryParameter("supportsAllDrives"))
        assertEquals("true", req.requestUrl?.queryParameter("includeItemsFromAllDrives"))
    }

    @Test
    fun getMetadataAndComputeFolderStats_parsesDatesPeopleAndSumsNestedFiles() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "id": "file-meta-1",
                  "name": "Contract.docx",
                  "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                  "size": "8192",
                  "createdTime": "2025-02-03T04:05:06Z",
                  "modifiedTime": "2026-03-04T05:06:07Z",
                  "md5Checksum": "deadbeef",
                  "headRevisionId": "rev-7",
                  "owners": [{ "displayName": "Mod", "emailAddress": "mod@example.com" }],
                  "lastModifyingUser": { "displayName": "Narin" }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    { "id": "sub-1", "name": "Sub", "mimeType": "application/vnd.google-apps.folder" },
                    { "id": "f-1", "name": "one.pdf", "mimeType": "application/pdf", "size": "1000" }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    { "id": "f-2", "name": "two.xlsx", "mimeType": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "size": "2500" }
                  ]
                }
                """.trimIndent()
            )
        )

        val meta = provider.getMetadata("acc-1", "file-meta-1")
        assertEquals(java.time.Instant.parse("2025-02-03T04:05:06Z").toEpochMilli(), meta.createdTimeMillis)
        assertEquals("Mod (mod@example.com)", meta.owner)
        assertEquals("Narin", meta.lastModifiedBy)
        assertEquals("deadbeef", meta.md5Checksum)
        assertEquals("rev-7", meta.headRevisionId)

        val stats = provider.computeFolderStats("acc-1", "root-folder")
        assertEquals(2, stats.fileCount)
        assertEquals(1, stats.folderCount)
        assertEquals(3500L, stats.totalBytes)
        assertFalse(stats.isPartial)
    }

    @Test
    fun trashListRestoreAndPermanentDeleteCallCorrectDriveEndpoints() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "files": [
                    { "id": "t-1", "name": "Deleted.docx", "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "trashed": true }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                { "id": "t-1", "name": "Deleted.docx", "mimeType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "trashed": false }
                """.trimIndent()
            )
        )
        server.enqueue(MockResponse().setResponseCode(204))

        val trashed = provider.listTrash("acc-1")
        assertEquals(1, trashed.size)
        assertTrue(trashed.single().isTrashed)

        val restored = provider.restoreFromTrash("acc-1", "t-1")
        assertFalse(restored.isTrashed)

        provider.deletePermanently("acc-1", "t-1")

        val reqList = server.takeRequest()
        assertEquals("trashed = true", reqList.requestUrl?.queryParameter("q"))
        val reqRestore = server.takeRequest()
        assertEquals("PATCH", reqRestore.method)
        assertTrue(reqRestore.body.readUtf8().contains("\"trashed\":false"))
        val reqDelete = server.takeRequest()
        assertEquals("DELETE", reqDelete.method)
        assertEquals("/drive/v3/files/t-1", reqDelete.requestUrl?.encodedPath)
    }

    private fun sampleTrackedFile(
        remoteRevisionId: String?,
        remoteMd5: String?,
        localPath: String
    ) = TrackedFileEntity(
        localKey = TrackedFileEntity.keyOf("acc-1", "file-1"),
        accountId = "acc-1",
        provider = CloudProviderType.GOOGLE_DRIVE,
        remoteFileId = "file-1",
        fileName = "report.docx",
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        localPath = localPath,
        remoteRevisionId = remoteRevisionId,
        remoteMd5 = remoteMd5,
        remoteModifiedAt = 1_700_000_000_000L
    )

    @Test
    fun folderSearchReadsIdOnlyPagesAndStopsWhenAllParentsFound() = runTest {
        server.enqueue(MockResponse().setBody("""{"files":[{"id":"a","name":"a.pdf","mimeType":"application/pdf","parents":["child"]}]}"""))
        server.enqueue(MockResponse().setBody("""{"files":[{"id":"other"}],"nextPageToken":"p2"}"""))
        server.enqueue(MockResponse().setBody("""{"files":[{"id":"child"}]}"""))
        val result = provider.searchWithStatus("account", "a", "parent")
        assertEquals(listOf("a"), result.items.map { it.id })
        assertFalse(result.truncated)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun folderSearchSkipsTraversalWhenAllMatchesAreDirectChildren() = runTest {
        server.enqueue(MockResponse().setBody("""{"files":[{"id":"a","name":"a.pdf","mimeType":"application/pdf","parents":["parent"]}]}"""))
        assertEquals("a", provider.searchFiles("account", "a", "parent").single().id)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun folderSearchReportsPartialResultsAtLimit() = runTest {
        server.enqueue(MockResponse().setBody("""{"files":[
            {"id":"a","name":"a.pdf","mimeType":"application/pdf","parents":["f1"]},
            {"id":"b","name":"b.pdf","mimeType":"application/pdf","parents":["outside"]}
        ]}"""))
        val ids = (1..1000).joinToString(",") { """{"id":"f$it"}""" }
        val moreIds = (1001..2000).joinToString(",") { """{"id":"f$it"}""" }
        server.enqueue(MockResponse().setBody("""{"files":[$ids],"nextPageToken":"more"}"""))
        server.enqueue(MockResponse().setBody("""{"files":[$moreIds]}"""))
        val page = provider.searchWithStatus("account", "pdf", "parent")
        assertTrue(page.truncated)
        assertEquals(listOf("a"), page.items.map { it.id })
    }
}
