package io.github.dain98.hearth.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** A photo ready to send. */
class Photo(val bitmap: Bitmap, val base64: String)

fun Bitmap.jpeg(quality: Int): String = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, quality, it) }.let { Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP) }

fun decode(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

/** Opens a photo the right way up, no longer than `longest`. */
suspend fun openPhoto(context: Context, uri: Uri, longest: Int = 1600): Photo = withContext(Dispatchers.IO) {
    val bytes = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null } ?: throw Problem("That photo can't be opened. Try choosing it again.")
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
    // Read at a reduced size first, so a huge photo doesn't need all its memory at once.
    var sample = 1
    while (max(size.outWidth, size.outHeight) / (sample * 2) >= longest) sample *= 2
    val rough = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw Problem("That file can't be opened as a photo. Try a JPEG or PNG.")
    val turn = runCatching { ExifInterface(bytes.inputStream()).rotationDegrees }.getOrDefault(0)
    val upright = if (turn == 0) rough else Bitmap.createBitmap(rough, 0, 0, rough.width, rough.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
    val by = minOf(1f, longest.toFloat() / max(upright.width, upright.height))
    val final = if (by == 1f) upright else upright.scale(max(1, (upright.width * by).toInt()), max(1, (upright.height * by).toInt()))
    Photo(final, final.jpeg(75))
}

/** The largest square from the middle. */
fun square(from: Bitmap, size: Int): Bitmap {
    val side = minOf(from.width, from.height)
    return Bitmap.createBitmap(from, (from.width - side) / 2, (from.height - side) / 2, side, side).scale(size, size)
}

/** Reads a receipt on the phone itself, putting words from the same printed line back together. */
suspend fun readText(bitmap: Bitmap, korean: Boolean): String {
    val reader = TextRecognition.getClient(if (korean) KoreanTextRecognizerOptions.Builder().build() else TextRecognizerOptions.DEFAULT_OPTIONS)
    val found = try {
        suspendCancellableCoroutine<Text?> { waiting ->
            reader.process(InputImage.fromBitmap(bitmap, 0)).addOnSuccessListener { waiting.resume(it) }.addOnFailureListener { waiting.resume(null) }.addOnCanceledListener { waiting.cancel() }
        }
    } finally {
        reader.close()
    }
    return joinRows(found?.textBlocks.orEmpty().flatMap { it.lines }.mapNotNull { l ->
        l.cornerPoints?.takeIf { it.size == 4 }?.let { (a, b, c, d) -> Line(l.text, (a.x + d.x) / 2f, (a.y + d.y) / 2f, (b.x + c.x) / 2f, (b.y + c.y) / 2f, hypot((d.x - a.x).toFloat(), (d.y - a.y).toFloat())) }
    })
}

/** Printed text, by the middles of its left and right ends and its height. */
class Line(val text: String, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val height: Float) {
    val angle get() = atan2(y2 - y1, x2 - x1)
    val length get() = hypot(x2 - x1, y2 - y1)
}

/**
 * Prices sit in their own column, so the reader returns them apart from what they belong to. This puts each back on
 * its row, first undoing the tilt of the photo: at a few degrees, a price is already level with the wrong line.
 */
fun joinRows(lines: List<Line>): String {
    if (lines.isEmpty()) return ""
    // The longest lines give the best angle, and the middle one of those ignores any that were misread.
    val tilt = lines.sortedByDescending { it.length }.take(maxOf(1, lines.size / 2)).map { it.angle }.sorted().let { it[it.size / 2] }
    fun level(l: Line) = l.y1 * cos(tilt) - l.x1 * sin(tilt)
    fun along(l: Line) = l.x1 * cos(tilt) + l.y1 * sin(tilt)
    val rows = mutableListOf<MutableList<Line>>()
    for (line in lines.sortedBy(::level)) {
        val row = rows.lastOrNull()
        val near = row != null && level(line) - row.map(::level).average() < minOf(line.height, row.minOf { it.height }) * .6
        if (near) row.add(line) else rows.add(mutableListOf(line))
    }
    return rows.joinToString("\n") { row -> row.sortedBy(::along).joinToString(" ") { it.text } }
}

class PhotoSource(val camera: () -> Unit, val gallery: () -> Unit)

/** The camera and the phone's photos. Neither needs a permission. */
@Composable
fun rememberPhotoSource(onPick: (Uri) -> Unit): PhotoSource {
    val context = LocalContext.current
    var taking by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(onPick) }
    val take = rememberLauncherForActivityResult(TakePicture()) { ok -> taking?.takeIf { ok }?.let { onPick(it.toUri()) } }
    return PhotoSource({
        val folder = File(context.cacheDir, "photos").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", File(folder, "${System.currentTimeMillis()}.jpg"))
        taking = uri.toString()
        try { take.launch(uri) } catch (_: ActivityNotFoundException) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    }, { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) })
}

@Composable
fun PhotoButtons(label: String, enabled: Boolean = true, onPick: (Uri) -> Unit) {
    val source = rememberPhotoSource(onPick)
    var asking by rememberSaveable { mutableStateOf(false) }
    if (!asking || !enabled) return TextAction(label, { asking = true }, enabled = enabled)
    QuietButton("Take photo", { asking = false; source.camera() })
    QuietButton("Choose photo", { asking = false; source.gallery() })
}
