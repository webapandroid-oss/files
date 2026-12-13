package com.abdullah.android.tv.documentary

import android.content.Context
import android.content.pm.ProviderInfo
import android.os.Environment
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StorageDocumentsProviderTest {

    private lateinit var context: Context
    private lateinit var provider: StorageDocumentsProvider
    private lateinit var testRoot: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val info = ProviderInfo().apply {
            authority = StorageDocumentsProvider.AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
            writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        }
        provider = Robolectric.buildContentProvider(StorageDocumentsProvider::class.java)
            .create(info)
            .get()

        testRoot = File(Environment.getExternalStorageDirectory(), "TestFolder_${System.nanoTime()}")
        testRoot.mkdirs()
    }

    @Test
    fun createRenameChildCheckAndDeleteWork() {
        val parentDocId = StorageHelper.toDocumentId(context, testRoot)
        val createdDirId = provider.createDocument(parentDocId, Document.MIME_TYPE_DIR, "Movies")
        assertTrue(provider.isChildDocument(parentDocId, createdDirId))

        val createdFileId = provider.createDocument(createdDirId, "text/plain", "notes.txt")
        assertTrue(provider.isChildDocument(parentDocId, createdFileId))
        assertTrue(provider.isChildDocument(createdDirId, createdFileId))
        assertFalse(provider.isChildDocument(createdFileId, parentDocId))

        val renamedFileId = provider.renameDocument(createdFileId, "renamed.txt")
        provider.queryDocument(renamedFileId, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val nameIdx = cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            assertEquals("renamed.txt", cursor.getString(nameIdx))
        }

        provider.queryChildDocuments(createdDirId, null, null as String?).use { cursor ->
            assertEquals(1, cursor.count)
        }

        provider.deleteDocument(parentDocId)
        assertFalse(testRoot.exists())
    }
}
