package th.gigabeat.wpscloudbridge.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import th.gigabeat.wpscloudbridge.domain.model.CloudItem
import java.io.File

class OneDriveTrashStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recordsListsPrunesExpiredAndRemovesItemsPerAccount() {
        val storeFile = File(tempFolder.root, "trash.json")
        val store = OneDriveTrashStore(storeFile)
        val dayMs = 24L * 60L * 60L * 1000L
        val t0 = 100L * dayMs

        val item1 = CloudItem(id = "id-1", name = "Old.docx", mimeType = "application/octet-stream", isFolder = false, sizeBytes = 100)
        val item2 = CloudItem(id = "id-2", name = "Recent.xlsx", mimeType = "application/octet-stream", isFolder = false, sizeBytes = 200)
        val otherAccItem = CloudItem(id = "id-3", name = "Other.pdf", mimeType = "application/pdf", isFolder = false, sizeBytes = 300)

        store.recordTrashed("acc-1", item1, nowMillis = t0 - 31L * dayMs)
        store.recordTrashed("acc-1", item2, nowMillis = t0 - 2L * dayMs)
        store.recordTrashed("acc-2", otherAccItem, nowMillis = t0 - 1L * dayMs)

        val listed = store.listTrashed("acc-1", nowMillis = t0)
        assertEquals(listOf("id-2"), listed.map { it.id })
        assertTrue(listed.single().isTrashed)

        store.removeEntry("acc-1", "id-2")
        assertTrue(store.listTrashed("acc-1", nowMillis = t0).isEmpty())
        assertEquals(listOf("id-3"), store.listTrashed("acc-2", nowMillis = t0).map { it.id })
    }
}
