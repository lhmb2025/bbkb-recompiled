package dev.bbkb.ime.keyboard.inputboard.clipboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Small bitmaps for image rows, keyed by file name and decoded off the main thread. Each file is decoded
 * once (a failure is remembered). Main thread only; the owner must call [release] with the board view.
 */
class ClipboardThumbnails internal constructor(
    private val decode: (name: String) -> Bitmap?,
    main: CoroutineDispatcher,
    private val background: CoroutineDispatcher,
) {
    fun interface Listener {
        fun onThumbnailReady(name: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + main)

    /** A null value is a decode in flight or failed. */
    private val results = HashMap<String, Bitmap?>()

    var listener: Listener? = null

    /** The thumbnail of [name], or null after asking for it; [Listener] says when it is ready. */
    fun get(name: String): Bitmap? {
        if (results.containsKey(name)) return results[name]
        results[name] = null
        scope.launch {
            val bitmap = withContext(background) { decode(name) }
            if (bitmap != null && results.containsKey(name)) {
                results[name] = bitmap
                listener?.onThumbnailReady(name)
            }
        }
        return null
    }

    fun retainOnly(names: Set<String>) {
        results.keys.retainAll(names)
    }

    fun release() {
        listener = null
        results.clear()
        scope.cancel()
    }

    companion object {
        /** [sizePx] is the side of the square the thumbnail fills. */
        @JvmStatic
        fun create(images: ClipboardImageStore, sizePx: Int): ClipboardThumbnails = ClipboardThumbnails(
            { name -> decodeFile(images.fileFor(name), sizePx) },
            Dispatchers.Main.immediate,
            Dispatchers.IO,
        )

        private fun decodeFile(file: File, sizePx: Int): Bitmap? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // Applies a photo's rotation, which BitmapFactory ignores.
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height, sizePx))
                }
            } else {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                options.inSampleSize = sampleSize(options.outWidth, options.outHeight, sizePx)
                options.inJustDecodeBounds = false
                BitmapFactory.decodeFile(file.path, options)
            }
        } catch (e: IOException) {
            null
        }

        /**
         * The largest power of two that keeps the short side at [sizePx], raised where needed so a very
         * long image (a scrolling screenshot) stays within eight times that.
         */
        internal fun sampleSize(width: Int, height: Int, sizePx: Int): Int {
            var sample = 1
            while (minOf(width, height) / (sample * 2) >= sizePx || maxOf(width, height) / sample > sizePx * 8) {
                sample *= 2
            }
            return sample
        }
    }
}
