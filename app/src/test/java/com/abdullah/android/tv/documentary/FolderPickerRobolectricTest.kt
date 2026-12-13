package com.abdullah.android.tv.documentary

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FolderPickerRobolectricTest {

    @Test
    fun appNameAndPackageMatchRequirements() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Files", context.getString(R.string.app_name))
        assertEquals("com.abdullah.android.tv.documentary", context.packageName)
    }

    @Test
    fun manifestHasNoLauncherActivityAndHandlesAllDocumentsIntents() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcherTargets = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        assertTrue(
            "App must not expose a launcher activity",
            launcherTargets.none { it.activityInfo.packageName == context.packageName }
        )

        val leanbackIntent = Intent(Intent.ACTION_MAIN)
            .addCategory("android.intent.category.LEANBACK_LAUNCHER")
        val leanbackTargets = pm.queryIntentActivities(leanbackIntent, PackageManager.MATCH_ALL)
        assertTrue(
            "App must not expose a Leanback launcher activity",
            leanbackTargets.none { it.activityInfo.packageName == context.packageName }
        )

        val actionsToVerify = listOf(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),
            Intent(FolderPickerActivity.ACTION_PICK_DIRECTORY_OI),
            Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),
            Intent(Intent.ACTION_GET_CONTENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE),
            Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
        )

        for (candidate in actionsToVerify) {
            val targets = pm.queryIntentActivities(candidate, PackageManager.MATCH_ALL)
            assertTrue(
                "Missing handler for ${candidate.action}",
                targets.any {
                    it.activityInfo.packageName == context.packageName &&
                        it.activityInfo.name == FolderPickerActivity::class.java.name
                }
            )
        }
    }

    @Test
    fun rootsFilterDynamicallyByIntentMimeTypes() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val audioRoots = StorageHelper.buildRoots(
            context,
            PickerMode.OPEN_DOCUMENT,
            listOf("audio/*"),
            showInternalStorage = true
        ).map { it.kind }
        assertTrue(RootKind.RECENT in audioRoots)
        assertTrue(RootKind.AUDIO in audioRoots)
        assertTrue(RootKind.DOWNLOADS in audioRoots)
        assertTrue(RootKind.INTERNAL_STORAGE in audioRoots)
        assertFalse(RootKind.IMAGES in audioRoots)
        assertFalse(RootKind.VIDEOS in audioRoots)

        val allRoots = StorageHelper.buildRoots(
            context,
            PickerMode.GET_CONTENT,
            listOf("*/*"),
            showInternalStorage = true
        ).map { it.kind }
        assertTrue(RootKind.RECENT in allRoots)
        assertTrue(RootKind.IMAGES in allRoots)
        assertTrue(RootKind.VIDEOS in allRoots)
        assertTrue(RootKind.AUDIO in allRoots)
        assertTrue(RootKind.DOCUMENTS in allRoots)
        assertTrue(RootKind.DOWNLOADS in allRoots)

        val treeRoots = StorageHelper.buildRoots(
            context,
            PickerMode.OPEN_DOCUMENT_TREE,
            listOf("*/*"),
            showInternalStorage = false
        ).map { it.kind }
        assertFalse(RootKind.RECENT in treeRoots)
        assertTrue(RootKind.DOWNLOADS in treeRoots)
        assertTrue(RootKind.INTERNAL_STORAGE in treeRoots)
    }

    @Test
    fun storageHelperBlocksPathTraversalAndMapsDocumentIds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = Environment.getExternalStorageDirectory()
        val downloadDir = File(root, "Download")
        downloadDir.mkdirs()

        val docId = StorageHelper.toDocumentId(context, downloadDir)
        assertEquals("primary:Download", docId)

        val resolved = StorageHelper.fromDocumentId(context, docId)
        assertEquals(StorageHelper.safeCanonical(downloadDir), resolved)

        val escaped = StorageHelper.fromDocumentId(context, "primary:../../etc")
        assertNull(escaped)
    }

    @Test
    fun openDocumentTreeReturnsPersistableTreeUri() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        val controller = Robolectric.buildActivity(FolderPickerActivity::class.java, intent)
            .create()
            .start()
            .resume()
        val activity = controller.get()

        val selectBtn = findButtonByText(activity.window.decorView, activity.getString(R.string.btn_use_folder))
        assertNotNull(selectBtn)
        selectBtn!!.performClick()

        val shadow = shadowOf(activity)
        assertEquals(Activity.RESULT_OK, shadow.resultCode)
        val resultIntent = shadow.resultIntent
        assertNotNull(resultIntent)
        val data = resultIntent!!.data
        assertNotNull(data)
        assertEquals(StorageDocumentsProvider.AUTHORITY, data!!.authority)
        assertTrue(DocumentsContract.isTreeUri(data))
        assertFalse((resultIntent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) == 0)
        assertFalse((resultIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0)
        assertFalse((resultIntent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0)
    }

    @Test
    fun manifestFeaturesRequireLeanbackAndDisableTouchscreenRequirement() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_CONFIGURATIONS
        )
        val features = pkgInfo.reqFeatures?.associateBy { it.name }.orEmpty()

        val touchscreen = features["android.hardware.touchscreen"]
        assertNotNull(touchscreen)
        assertEquals(0, touchscreen!!.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED)

        val leanback = features["android.software.leanback"]
        assertNotNull(leanback)
        assertTrue((leanback!!.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED) != 0)
    }

    @Test
    @Config(sdk = [36], qualifiers = "television")
    fun televisionQualifierUsesTelevisionLayoutAndOverscanDimens() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        val controller = Robolectric.buildActivity(FolderPickerActivity::class.java, intent)
            .create()
            .start()
            .resume()
        val activity = controller.get()

        val rootsPane = activity.findViewById<android.view.View>(R.id.roots_pane)
        assertNotNull(rootsPane)
        val expectedOverscanH = activity.resources.getDimensionPixelSize(R.dimen.overscan_horizontal)
        assertEquals(expectedOverscanH, rootsPane.paddingStart)
        assertEquals(48f, activity.resources.getDimension(R.dimen.overscan_horizontal) / activity.resources.displayMetrics.density, 0.1f)
    }

    private fun findButtonByText(view: android.view.View, text: String): android.widget.Button? {
        if (view is android.widget.Button && view.text.toString() == text) return view
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                findButtonByText(view.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }
}
