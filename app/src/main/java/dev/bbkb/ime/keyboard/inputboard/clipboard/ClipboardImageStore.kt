package dev.bbkb.ime.keyboard.inputboard.clipboard

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import dev.bbkb.ime.core.shared.Logger
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * The bytes of copied images, one file each in `filesDir/clipboard_images` (served by the FileProvider
 * through `file_paths.xml`). BBKB keeps its own copy because the read grant on a copied image ends with
 * the next copy. A file is named by the hash of its content, so copying an image again yields the same
 * name. Imports, sweeps and wipes share one serial executor, so they never overlap.
 */
class ClipboardImageStore internal constructor(
    private val dirProvider: () -> File,
    private val io: Executor,
    private val nowMs: () -> Long,
) {
    data class Stored(val name: String, val mime: String)

    /** Imported, but its row is not in the history yet: a sweep must not take it. */
    private val importing = Collections.synchronizedSet(HashSet<String>())

    /** When each file was last given to another app, which may open it some time later. */
    private val handedOut = Collections.synchronizedMap(HashMap<String, Long>())

    /** A sweep left an unlisted file because it was in use; a later one has to take it. */
    @Volatile
    private var leftovers = false

    fun fileFor(name: String): File = File(dirProvider(), name)

    fun exists(name: String): Boolean = try {
        isValidName(name) && fileFor(name).isFile
    } catch (e: RuntimeException) {
        false
    }

    /**
     * Copy the image [open] yields, then call [onDone] on the IO thread with the stored file, or null
     * if it is unreadable, over [MAX_BYTES] or not an image. Follow a non-null result with [importDone].
     */
    fun importImage(open: () -> InputStream?, onDone: Consumer<Stored?>) {
        io.execute {
            val stored = try {
                open()?.use(::store)
            } catch (e: Exception) {
                // The source is another app's provider: it can throw anything.
                Logger.debug(TAG, "Copied image not readable: ${e.message}")
                null
            }
            onDone.accept(stored)
        }
    }

    /** The import of [name] has been put in the history, or dropped. */
    fun importDone(name: String) {
        importing.remove(name)
        leftovers = true
    }

    fun markHandedOut(name: String) {
        handedOut[name] = nowMs()
    }

    fun hasLeftovers(): Boolean = leftovers

    /** Delete every file not in [keep], except those another app may still be about to read. */
    fun sweep(keep: Set<String>) {
        leftovers = false
        io.execute {
            for (file in files()) {
                if (file.name in keep) continue
                val lastUse = handedOut[file.name]
                if (file.name in importing || (lastUse != null && nowMs() - lastUse in 0 until IN_USE_MS)) {
                    leftovers = true
                } else {
                    handedOut.remove(file.name)
                    file.delete()
                }
            }
        }
    }

    /** Delete every file now, in use or not: the user turned the feature off or cleared the history. */
    fun wipe() {
        io.execute {
            for (file in files()) file.delete()
            handedOut.clear()
        }
    }

    private fun files(): List<File> = try {
        dirProvider().listFiles()?.toList().orEmpty()
    } catch (e: RuntimeException) {
        emptyList()
    }

    private fun store(input: InputStream): Stored? {
        val dir = dirProvider()
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        val temp = File(dir, "import.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            temp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_BYTES) return null
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
            }
            // The type comes from the content: a receiving app matches on it, and sources mislabel.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.path, bounds)
            val mime = bounds.outMimeType ?: return null
            val extension = EXTENSIONS[mime] ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val name = digest.digest().joinToString("") { "%02x".format(it) } + "." + extension
            importing.add(name)
            if (!temp.renameTo(File(dir, name))) {
                importing.remove(name)
                throw IOException("cannot store the image")
            }
            return Stored(name, mime)
        } finally {
            temp.delete()
        }
    }

    companion object {
        private const val TAG = "ClipboardImageStore"

        const val DIR_NAME = "clipboard_images"

        const val MAX_BYTES = 10L * 1024 * 1024

        /** How long a file outlives its row after being pasted or shared. */
        const val IN_USE_MS = 10L * 60 * 1000

        private val EXTENSIONS = mapOf(
            "image/png" to "png",
            "image/jpeg" to "jpg",
            "image/gif" to "gif",
            "image/webp" to "webp",
            "image/bmp" to "bmp",
            "image/x-ms-bmp" to "bmp",
            "image/heic" to "heic",
            "image/heif" to "heif",
            "image/avif" to "avif",
        )

        private val NAME = Regex("[0-9a-f]{64}\\.[a-z]{3,4}")

        /** Whether [name] is one this store makes; anything else in the history file is not trusted as a path. */
        @JvmStatic
        fun isValidName(name: String): Boolean = NAME.matches(name)

        private val SHARED_IO: Executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "clipboard-image-io").apply { isDaemon = true }
        }

        @JvmStatic
        fun forContext(context: Context): ClipboardImageStore {
            val app = context.applicationContext ?: context
            return ClipboardImageStore({ File(app.filesDir, DIR_NAME) }, SHARED_IO, System::currentTimeMillis)
        }

        /** Opens [uri] if the clip said it is an image ([declaredImage]) or its provider does. */
        @JvmStatic
        fun opener(context: Context, uri: Uri, declaredImage: Boolean): () -> InputStream? = {
            val resolver = context.contentResolver
            if (declaredImage || resolver.getType(uri)?.startsWith("image/") == true) {
                resolver.openInputStream(uri)
            } else {
                null
            }
        }
    }
}
