package de.autoknigge.kartenscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.max

/**
 * Liest den Text einer Visitenkarte aus einem Foto (Vorgehen wie beim Briefbogen-Scan der E-Rechnung):
 * Das Bild wird verkleinert geladen, bei Bedarf in allen vier Ausrichtungen gelesen und die lesbarste genommen.
 * Die Texterkennung (Google ML Kit) läuft vollständig auf dem Gerät.
 */
object CardScan {
    private const val MAX_SIDE = 2400
    private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val PHONE = Regex("""(?:\+|00)?\d[\d\s/().\-]{6,}\d""")
    private val ZIPCITY = Regex("""\b\d{5}\s+[A-ZÄÖÜ][\p{L}\-]{2,}""")
    private val WEB = Regex("""(?i)\bwww\.[a-z0-9\-]+\.[a-z]{2,}|\b[a-z0-9\-]+\.(de|com|net|org|eu|at|ch)\b""")

    private fun photo(ctx: Context, uri: Uri): Bitmap? = try {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes == null) null else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1
            while (max(o.outWidth, o.outHeight) / (s * 2) >= MAX_SIDE) s *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
        }
    } catch (e: Throwable) { null }

    /** Je höher, desto eher ist es der Text einer Visitenkarte in lesbarer Ausrichtung. */
    private fun score(text: String): Int {
        var s = text.count { it.isLetterOrDigit() } / 8
        if (EMAIL.containsMatchIn(text)) s += 150
        s += minOf(3, PHONE.findAll(text).count { c -> c.value.count { it.isDigit() } in 7..15 }) * 50
        if (ZIPCITY.containsMatchIn(text)) s += 60
        if (WEB.containsMatchIn(text)) s += 40
        return s
    }

    /** Liefert den erkannten Text (null, wenn das Foto nicht geöffnet werden konnte; leer, wenn kein Text da ist). */
    fun read(ctx: Context, uri: Uri, done: (String?) -> Unit) {
        val bmp = photo(ctx, uri)
        if (bmp == null) { done(null); return }
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        bestOrientation(bmp, rec) { txt -> rec.close(); done(txt) }
    }

    private fun bestOrientation(b: Bitmap, rec: TextRecognizer, cb: (String) -> Unit) {
        val rots = intArrayOf(0, 90, 270, 180)
        var bestText = ""; var bestScore = -1
        fun step(k: Int) {
            // Gut lesbar (E-Mail und Telefon gefunden): die weiteren Drehungen sparen wir uns.
            if (k == rots.size || bestScore >= 260) { cb(bestText); return }
            val rb = try {
                if (rots[k] == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rots[k].toFloat()) }, true)
            } catch (e: Throwable) { null }
            if (rb == null) { step(k + 1); return }
            rec.process(InputImage.fromBitmap(rb, 0))
                .addOnSuccessListener { t ->
                    val sc = score(t.text)
                    if (sc > bestScore) { bestScore = sc; bestText = t.text }
                    step(k + 1)
                }
                .addOnFailureListener { step(k + 1) }
        }
        step(0)
    }
}
