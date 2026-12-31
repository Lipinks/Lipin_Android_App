package com.example.helloworld

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Keeps the clothes photos and their list in the app's own storage, so they don't depend on your
 * gallery. Photos are shrunk to at most [MAX_SIDE] pixels and saved as WebP, which keeps
 * transparent backgrounds (cut-outs from Canva) and stays small for the Drive backup.
 */
class OutfitStore(private val context: Context) {
    private val folder = File(context.filesDir, "wardrobe")
    private val photos = File(folder, "photos")
    private val listFile = File(folder, "outfits.json")

    suspend fun load(): WardrobeJson.Saved = withContext(Dispatchers.IO) {
        if (listFile.exists()) WardrobeJson.decode(listFile.readText()) else WardrobeJson.Saved()
    }

    /** Saves the list, writing a new file first so a crash can't leave half a list. */
    suspend fun save(saved: WardrobeJson.Saved) = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val temp = File(folder, "outfits.json.tmp")
        temp.writeText(WardrobeJson.encode(saved))
        if (!temp.renameTo(listFile)) {
            listFile.delete()
            if (!temp.renameTo(listFile)) throw IOException("Couldn't save the clothes list.")
        }
    }

    /** A photo's file. [name] can come from the sheet, so only its last part counts: nothing outside the photos folder. */
    fun photoFile(name: String): File = File(photos, safeName(name))

    /** Copies a picked photo into the app, shrunk. Returns its new file name. */
    suspend fun importPhoto(uri: Uri): String = withContext(Dispatchers.IO) {
        val bitmap = decode(uri)
        val name = "${UUID.randomUUID()}.webp"
        photos.mkdirs()
        photoFile(name).outputStream().use { out ->
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            if (!bitmap.compress(format, 85, out)) throw IOException("Couldn't save the photo.")
        }
        bitmap.recycle()
        name
    }

    suspend fun readPhoto(name: String): ByteArray = withContext(Dispatchers.IO) { photoFile(name).readBytes() }

    suspend fun writePhoto(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        photos.mkdirs()
        photoFile(name).writeBytes(bytes)
        OutfitPhotos.forget(photoFile(name))
    }

    suspend fun deletePhoto(name: String) = withContext(Dispatchers.IO) {
        if (name.isNotEmpty()) {
            OutfitPhotos.forget(photoFile(name))
            photoFile(name).delete()
        }
    }

    private fun decode(uri: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Also turns phone photos the right way up.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val scale = MAX_SIDE / max(info.size.width, info.size.height).toFloat()
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Couldn't read that photo.")
    }

    companion object {
        private const val MAX_SIDE = 1200

        /** [name] without any folders in it, so "../../settings.xml" is just "settings.xml". */
        fun safeName(name: String): String =
            name.substringAfterLast('/').substringAfterLast('\\').takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "_"
    }
}

/** Small copies of the clothes photos for the screen, decoded once and kept in memory (up to 32 MB). */
object OutfitPhotos {
    private val cache = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.asAndroidBitmap().byteCount
    }

    fun forget(file: File) {
        cache.snapshot().keys.filter { it.startsWith(file.path + "@") }.forEach { cache.remove(it) }
    }

    /** [file] decoded to roughly [sizePx] on its longer side, or null while loading (or if it's missing). */
    @Composable
    fun remember(file: File, sizePx: Int): ImageBitmap? {
        val name = "${file.path}@$sizePx"
        // Another file starts afresh. Otherwise the place would keep the picture it had before.
        return key(name) {
            val image by produceState(initialValue = cache.get(name)) {
                if (value == null) value = withContext(Dispatchers.IO) { decode(file, sizePx) }?.also { cache.put(name, it) }
            }
            image
        }
    }

    private fun decode(file: File, sizePx: Int): ImageBitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }
}
