package com.swayamn72.velocity.posts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.RiderError
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.Theme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A photo from this phone, made small and ready to upload. */
class Photo(val jpeg: ByteArray, val picture: ImageBitmap)

/** The backend takes 1.5 MB at most. */
private const val MAX_BYTES = 1_400_000

@Serializable
private data class Uploaded(val id: String)

/** Returns the ID to use in a post or as profile photo. */
suspend fun ApiClient.upload(photo: Photo): String =
    decode<Uploaded>(upload("/photos", photo.jpeg)).id

/**
 * Makes a photo small. Saving it again also leaves out where and when it was taken. Returns
 * nothing if this isn't a picture.
 */
suspend fun Context.readPhoto(uri: Uri, longestSide: Int): Photo? = withContext(Dispatchers.IO) {
    try {
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
        bytes?.let { shrinkPhoto(it, longestSide) }
    } catch (_: IOException) {
        null
    }
}

fun shrinkPhoto(original: ByteArray, longestSide: Int): Photo? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(original, 0, original.size, options)
    val side = maxOf(options.outWidth, options.outHeight)
    if (side <= 0) return null
    // Reads only every second or fourth pixel of a large photo, which needs much less memory.
    options.inSampleSize = 1
    while (side / (options.inSampleSize * 2) >= longestSide) options.inSampleSize *= 2
    options.inJustDecodeBounds = false
    val large = BitmapFactory.decodeByteArray(original, 0, original.size, options) ?: return null

    // Many cameras save photos lying on their side, with a note to turn them.
    val turn = ExifInterface(ByteArrayInputStream(original)).rotationDegrees
    val scale = minOf(1f, longestSide.toFloat() / maxOf(large.width, large.height))
    val change = Matrix().apply {
        setScale(scale, scale)
        postRotate(turn.toFloat())
    }
    val small = Bitmap.createBitmap(large, 0, 0, large.width, large.height, change, true)
    for (quality in listOf(80, 60, 40)) {
        val file = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, quality, file)
        if (file.size() <= MAX_BYTES) return Photo(file.toByteArray(), small.asImageBitmap())
    }
    return null
}

/** Choosing one photo. The app only gets the photo the rider picks, not all of them. */
class PhotoPicker {
    var photo by mutableStateOf<Photo?>(null)
        internal set
    var isLoading by mutableStateOf(false)
        internal set
    var error by mutableStateOf<Throwable?>(null)
    var pick: () -> Unit = {}
        internal set

    fun clear() {
        photo = null
    }
}

@Composable
fun rememberPhotoPicker(longestSide: Int = 1600, onPicked: () -> Unit = {}): PhotoPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = remember { PhotoPicker() }
    val launcher = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) {
            picker.isLoading = true
            scope.launch {
                val new = context.readPhoto(uri, longestSide)
                picker.isLoading = false
                if (new == null) {
                    picker.error = RiderError("This photo can't be used. Please try another.")
                } else {
                    picker.photo = new
                    onPicked()
                }
            }
        }
    }
    picker.pick = { launcher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    return picker
}

/** Loads photos, and keeps the ones that were shown last. */
class Photos(private val api: ApiClient) {
    /** Up to 48 MB. */
    private val saved = object : LruCache<String, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    fun saved(id: String): ImageBitmap? = saved[id]

    /** Without signal there is nothing to show, which isn't worth an error message. */
    suspend fun load(id: String): ImageBitmap? {
        saved(id)?.let { return it }
        val bytes = try {
            api.data("/photos/$id")
        } catch (_: ApiError) {
            return null
        }
        val picture = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
        if (picture != null) saved.put(id, picture)
        return picture
    }
}

val LocalPhotos = staticCompositionLocalOf<Photos?> { null }

/** A photo from the backend. It fills the space it gets. */
@Composable
fun RemotePhoto(id: String, name: String?, modifier: Modifier = Modifier) {
    val photos = LocalPhotos.current
    val picture by produceState(photos?.saved(id), id) { value = photos?.load(id) }
    Box(modifier.background(Theme.colours.field)) {
        picture?.let {
            Image(it, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** The rider's own photo, or else their helmet. */
@Composable
fun RiderPicture(rider: String, photo: String?, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    if (photo == null) Helmet(rider, modifier, size)
    else RemotePhoto(photo, null, modifier.size(size).clip(CircleShape))
}
