package dev.bbkb.ime.keyboard.inputboard.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.PersistableBundle
import android.view.inputmethod.EditorInfo
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import dev.bbkb.ime.core.settings.PrefsManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Modifier
import java.util.concurrent.Executor

/**
 * Copied images in [ClipboardHistoryManager]: real PNG bytes behind a registered content URI, the real
 * decoder, and a queue in place of the image thread where a test needs something to happen mid-import.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipboardImagesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var system: ClipboardManager
    private lateinit var historyFile: File
    private lateinit var history: ClipboardHistoryManager

    private val imageDir get() = File(context.filesDir, ClipboardImageStore.DIR_NAME)

    private var now = 1_000_000_000L
    private val direct = Executor { it.run() }

    /** Image work waiting to run while [holdImageWork] is set. */
    private val held = ArrayDeque<Runnable>()
    private var holdImageWork = false
    private val imageIo = Executor { if (holdImageWork) held.add(it) else it.run() }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        forgetCachedFileProviderRoots()
        PrefsManager.getPrefs(context).edit().clear().commit()
        setImages(true)
        system = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        historyFile = File(tmp.root, ClipboardHistoryStore.FILE_NAME)
        history = newManager()
    }

    @After
    fun tearDown() {
        history.release()
        imageDir.deleteRecursively()
        PrefsManager.getPrefs(context).edit().clear().commit()
    }

    /** `FileProvider` caches its roots statically, but Robolectric gives each test new directories. */
    private fun forgetCachedFileProviderRoots() {
        for (field in FileProvider::class.java.declaredFields) {
            if (Modifier.isStatic(field.modifiers) && Map::class.java.isAssignableFrom(field.type)) {
                field.isAccessible = true
                (field.get(null) as MutableMap<*, *>).clear()
            }
        }
    }

    private fun newManager() = ClipboardHistoryManager(
        context,
        ClipboardHistoryStore.forFile(historyFile, direct),
        ClipboardImageStore({ imageDir }, imageIo, { now }),
        { now },
        { true },
        null,
        null,
    ).also { it.prune() }

    private fun setImages(on: Boolean) {
        PrefsManager.getPrefs(context).edit().putBoolean(ClipboardPrefs.KEY_IMAGES, on).commit()
    }

    private fun runHeld() {
        holdImageWork = false
        while (held.isNotEmpty()) held.removeFirst().run()
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun imageClip(bytes: ByteArray, id: Int, mime: String = "image/png"): ClipData {
        val uri = Uri.parse("content://gallery/$id")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        return ClipData(ClipDescription("photo", arrayOf(mime)), ClipData.Item(uri))
    }

    private fun copyImage(id: Int) = system.setPrimaryClip(imageClip(png(0xFF000000.toInt() + id), id))

    private fun copyText(text: String) = system.setPrimaryClip(ClipData.newPlainText("", text))

    private fun files(): Set<String> = imageDir.list().orEmpty().toSet()

    private fun rows(): List<String> = history.history.map { if (it.isImage) "image" else it.text }

    @Test
    fun imagesAreOffByDefault() {
        PrefsManager.getPrefs(context).edit().clear().commit()

        copyImage(1)

        assertFalse(ClipboardPrefs.isImagesEnabled(context))
        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun aCopiedImageIsKeptAsItsOwnCopy() {
        copyImage(1)

        val row = history.history.single()
        assertTrue(row.isImage)
        assertEquals("image/png", row.mime)
        assertEquals(setOf(row.imageFile), files())
        assertTrue(png(0xFF000001.toInt()).contentEquals(File(imageDir, row.imageFile!!).readBytes()))
    }

    @Test
    fun theSameImageCopiedAgainRefreshesItsRow() {
        copyImage(1)
        copyText("text")
        now += 10
        copyImage(1)

        assertEquals(listOf("image", "text"), rows())
        assertEquals(1, files().size)
    }

    @Test
    fun somethingThatIsNotAnImageIsIgnored() {
        system.setPrimaryClip(imageClip("not a picture".toByteArray(), 1))

        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun anImageOverTheSizeLimitIsIgnored() {
        val tooBig = png(1) + ByteArray(ClipboardImageStore.MAX_BYTES.toInt())
        system.setPrimaryClip(imageClip(tooBig, 1))

        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun sensitiveAndIncognitoImagesAreNotKept() {
        system.setPrimaryClip(imageClip(png(1), 1).apply {
            description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        })
        history.setNoPersonalizedLearning(true)
        copyImage(2)

        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun textCopiedDuringAnImportStaysInFront() {
        holdImageWork = true
        copyImage(1)
        now += 10
        copyText("later")
        runHeld()

        assertEquals(listOf("later", "image"), rows())
        assertEquals(1, files().size)
    }

    @Test
    fun clearingDuringAnImportDropsIt() {
        holdImageWork = true
        copyImage(1)
        history.clearHistory()
        runHeld()

        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun onlyTheNewestUnpinnedImagesAreKept() {
        copyText("text")
        for (id in 0..ClipboardHistoryManager.MAX_UNPINNED_IMAGES) {
            now += 10
            copyImage(id)
        }

        assertEquals(ClipboardHistoryManager.MAX_UNPINNED_IMAGES, history.history.count { it.isImage })
        assertEquals(ClipboardHistoryManager.MAX_UNPINNED_IMAGES, files().size)
        assertTrue("text is not pushed out by images", "text" in rows())
    }

    @Test
    fun anExpiredImageLosesItsFile() {
        copyImage(1)
        now += 2 * 60 * 60 * 1000L
        history.prune()

        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun aPastedImageOutlivesItsRowUntilTheAppHasHadTimeToReadIt() {
        copyImage(1)
        val row = history.history.single()
        history.handOutImage(row)
        history.removeEntry(row.id)

        assertEquals(setOf(row.imageFile), files())

        now += ClipboardImageStore.IN_USE_MS
        history.prune()

        assertTrue(files().isEmpty())
    }

    @Test
    fun deletingTheCopiedImageTakesItOffTheSystemClipboard() {
        copyText("before")
        now += 10
        copyImage(1)
        history.removeEntry(history.history.first { it.isImage }.id)

        assertEquals("before", ClipboardItem.getTextFromClipData(system.primaryClip))
        assertEquals(listOf("before"), rows())
        assertTrue(files().isEmpty())
    }

    @Test
    fun deletingAnOlderImageLeavesTheSystemClipboardAlone() {
        copyImage(1)
        now += 10
        copyText("newer")
        history.removeEntry(history.history.first { it.isImage }.id)

        assertEquals("newer", ClipboardItem.getTextFromClipData(system.primaryClip))
    }

    @Test
    fun copyingARowPutsOurOwnUriOnTheClipboardAndKeepsItsFile() {
        copyImage(1)
        val row = history.history.single()
        history.copyToSystemClipboard(row)

        val clip = system.primaryClip!!
        assertEquals("${context.packageName}.fileprovider", clip.getItemAt(0).uri.authority)
        assertTrue(clip.description.hasMimeType("image/png"))
        assertEquals("our own write is not captured again", 1, history.history.size)

        now += 2 * 60 * 60 * 1000L
        history.prune()
        assertEquals("still on the clipboard", setOf(row.imageFile), files())

        copyText("next")
        assertTrue(files().isEmpty())
    }

    @Test
    fun turningImagesOffDropsPinnedOnesToo() {
        copyImage(1)
        history.setPinned(history.history.single().id, true)
        copyText("text")

        setImages(false)
        ClipboardHistoryManager.clearImages(context)

        assertEquals(listOf("text"), rows())
        assertTrue(files().isEmpty())
        assertFalse("image" in historyFile.readText())
    }

    @Test
    fun imagesTurnedOffWithoutTheSwitchAreDroppedOnTheNextPrune() {
        copyImage(1)
        setImages(false)
        history.prune()

        assertTrue(history.history.isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun imagesSurviveARestartAndStrayFilesDoNot() {
        copyImage(1)
        val name = history.history.single().imageFile!!
        File(imageDir, "import.tmp").writeText("left by a crash")
        history.release()

        history = newManager()

        assertEquals(name, history.history.single().imageFile)
        assertEquals(setOf(name), files())
    }

    @Test
    fun aStoredRowWhoseFileIsGoneIsDropped() {
        copyImage(1)
        history.release()
        imageDir.deleteRecursively()

        history = newManager()

        assertTrue(history.history.isEmpty())
    }

    @Test
    fun imageRowsRoundTripAndAnUnsafeNameIsRejected() {
        val name = "a".repeat(64) + ".png"
        val row = ClipEntry(1, "", null, "image/png", 5, imageFile = name)
        val json = ClipboardHistoryStore.encode(listOf(row))

        assertEquals(listOf(row), ClipboardHistoryStore.decode(json))
        assertFalse("older versions drop a row without text", "\"text\"" in json)
        assertTrue(ClipboardHistoryStore.decode(json.replace(name, "../secret.png")).isEmpty())
    }

    @Test
    fun aFieldAcceptsOnlyTheTypesItLists() {
        val field = EditorInfo()
        assertFalse(ClipboardController.acceptsImage(null, "image/png"))
        assertFalse(ClipboardController.acceptsImage(field, "image/png"))
        field.contentMimeTypes = arrayOf("image/gif")
        assertFalse(ClipboardController.acceptsImage(field, "image/png"))
        field.contentMimeTypes = arrayOf("image/*")
        assertTrue(ClipboardController.acceptsImage(field, "image/png"))
    }

    @Test
    fun thumbnailsAreSampledDownButStayLargeEnough() {
        assertEquals(1, ClipboardThumbnails.sampleSize(100, 100, 168))
        assertEquals(4, ClipboardThumbnails.sampleSize(1080, 1620, 168))
        assertNotEquals("a very long image is bounded", 1, ClipboardThumbnails.sampleSize(200, 9000, 168))
    }

    @Test
    fun anImageRowOffersNoFullText() {
        val row = ClipEntry(1, "", null, "image/png", 5, imageFile = "x")
        assertEquals(
            listOf(ClipboardEntryMenu.ACTION_PIN, ClipboardEntryMenu.ACTION_COPY,
                ClipboardEntryMenu.ACTION_SHARE, ClipboardEntryMenu.ACTION_DELETE),
            ClipboardEntryMenu.actionsFor(row, false, false),
        )
        assertNull(ClipEntry.fromClipData(1, imageClip(png(1), 1), 0))
    }
}
