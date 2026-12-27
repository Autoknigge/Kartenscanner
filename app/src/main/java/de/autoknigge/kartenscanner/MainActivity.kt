package de.autoknigge.kartenscanner

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

/**
 * Karten-Scanner: Visitenkarte fotografieren, Text erkennen, Kontakt speichern;
 * QR-Codes (vCard/MeCard) lesen und den eigenen QR-Code erzeugen.
 * Alles läuft auf dem Handy, es werden keine Daten an einen Server geschickt.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private val GOLD = Color.parseColor("#D4AF37")
        private val INK = Color.parseColor("#F3EBCB")
        private val DIM = Color.parseColor("#A9B8AE")
        private val BAD = Color.parseColor("#FF8A7A")
        private val PANEL = Color.parseColor("#1A2C20")
        private val FIELD = Color.parseColor("#0F1B14")
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    private lateinit var content: FrameLayout
    private lateinit var adBox: FrameLayout
    private lateinit var adManager: AdManager
    private var adsOn = false
    private var onHome = true
    private var pendingInter = false
    private var photoUri: Uri? = null
    private var btnCount = 0
    private val adLink by lazy { linkText("Werbe-Einstellungen") { } }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = photoUri
        if (ok && u != null) readCard(u) else if (!ok) toast("Kein Foto aufgenommen.")
    }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) readCard(u)
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun prefs() = getSharedPreferences("karten", Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_screen)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        adBox = FrameLayout(this).apply { setBackgroundResource(R.drawable.bg_ad) }
        root.addView(adBox, LinearLayout.LayoutParams(MATCH, dp(56)))
        setContentView(root)
        adManager = AdManager(this, adBox, adLink)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (onHome) finish() else showHome()
            }
        })
        showHome()
        handleShared(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShared(intent)
    }

    /** Kontakt, der aus der Kontakte-App (oder einer anderen App) geteilt wurde: direkt als QR-Code zeigen. */
    private fun handleShared(i: Intent?) {
        if (i == null) return
        val uri: Uri? = when (i.action) {
            Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        if (uri == null) return
        i.action = null // nur einmal verarbeiten (z. B. nach Drehen oder Zurückkehren)
        val raw = try { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (e: Exception) { null }
        val head = raw?.substringBefore("END:VCARD", raw)?.let { if (raw.contains("END:VCARD")) it + "END:VCARD" else it }
        val c = head?.let { VCard.parse(it) }
        if (c == null) { toast("In dieser Datei wurde kein Kontakt gefunden."); return }
        val name = c.fullName.ifBlank { c.company }
        showQr(c, name, { showEdit(c, "Geteilter Kontakt", null) })
    }

    override fun onResume() {
        super.onResume()
        adManager.resume()
        if (!adsOn) { adsOn = true; adBox.post { adManager.start() } }
        if (pendingInter) { pendingInter = false; afterAction() }
    }

    override fun onPause() { adManager.pause(); super.onPause() }
    override fun onDestroy() { adManager.destroy(); super.onDestroy() }

    /** Nach jeder dritten erledigten Aktion eine Vollbild-Anzeige, nie beim ersten Mal. */
    private fun afterAction() {
        val n = prefs().getInt("aktionen", 0) + 1
        prefs().edit().putInt("aktionen", n).apply()
        if (n >= 3 && n % 3 == 0) adManager.showInterstitial()
    }

    // ---------- Bausteine ----------

    private fun tv(s: String, size: Float = 15f, color: Int = INK, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun lp(top: Int = 8, bottom: Int = 0) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top); bottomMargin = dp(bottom) }

    private fun button(label: String, primary: Boolean = false, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 17f; gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        if (primary) { setBackgroundResource(R.drawable.bg_tile_yellow); setTextColor(Color.parseColor("#2A1B08")) }
        else {
            val tiles = intArrayOf(R.drawable.bg_tile_ocker, R.drawable.bg_tile_olive, R.drawable.bg_tile_brown, R.drawable.bg_tile_gruen, R.drawable.bg_tile_red)
            val dark = booleanArrayOf(true, false, false, false, false)
            val k = btnCount++ % tiles.size
            setBackgroundResource(tiles[k]); setTextColor(if (dark[k]) Color.parseColor("#2A1B08") else Color.parseColor("#F8E7A4"))
        }
        setPadding(dp(16), dp(17), dp(18), dp(26))
        setOnClickListener { click() }
    }

    private fun linkText(s: String, click: () -> Unit) = tv(s, 13f, DIM).apply {
        paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        setPadding(dp(8), dp(8), dp(8), dp(8)); setOnClickListener { click() }
    }

    private fun page(): LinearLayout {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(18)) }
        content.removeAllViews()
        content.addView(ScrollView(this).apply { isFillViewport = true; addView(col) }, FrameLayout.LayoutParams(MATCH, MATCH))
        window.attributes = window.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        return col
    }

    private fun field(col: LinearLayout, label: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS): EditText {
        col.addView(tv(label, 12f, DIM), lp(10))
        val e = EditText(this).apply {
            setText(value); inputType = type; setTextColor(INK); textSize = 16f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply { setColor(FIELD); cornerRadius = dp(10).toFloat(); setStroke(dp(1), Color.parseColor("#2F4538")) }
        }
        col.addView(e, lp(3))
        return e
    }

    // ---------- Startseite ----------

    private fun showHome() {
        onHome = true
        val col = page()
        val logo = FrameLayout(this)
        logo.addView(ImageView(this).apply {
            setImageResource(R.drawable.querlogo); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Karten-Scanner"
        }, FrameLayout.LayoutParams(MATCH, WRAP))
        // Versionsnummer (3-stellig) unten links im Logo
        logo.addView(tv(BuildConfig.VERSION_NAME.substringAfterLast('.').takeLast(3), 12f, GOLD, true).apply { setShadowLayer(4f, 0f, 0f, Color.BLACK) },
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(12); leftMargin = dp(22) })
        col.addView(logo, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14) })
        col.addView(button("📷  Visitenkarte fotografieren", true) { takeCardPhoto() }, lp(10))
        col.addView(button("🖼  Foto aus der Galerie") { pickPhoto.launch("image/*") }, lp(10))
        col.addView(button("📲  QR-Code scannen") { scanQr() }, lp(10))
        col.addView(button("🪪  Mein QR-Code") { showMyQr() }, lp(10))
        col.addView(button("✍️  Kontakt von Hand eingeben") { showEdit(Contact(), "Neuer Kontakt", null) }, lp(10))
        val adSlot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(adSlot, lp(16))
        adManager.loadNative(adSlot, GOLD, INK, PANEL)
        col.addView(tv("Alles läuft auf deinem Handy. Fotos und Kontakte werden nicht an einen Server gesendet.", 12f, DIM), lp(18))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(linkText("Eine Idee von autoknigge.de") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://autoknigge.de"))) })
        row.addView(linkText("Datenschutz") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://autoknigge.de/kartenscanner/datenschutz.html"))) })
        row.addView(linkText("Impressum") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://autoknigge.de/impressum"))) })
        col.addView(row, lp(6))
        (adLink.parent as? ViewGroup)?.removeView(adLink)
        col.addView(adLink.apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    // ---------- Foto und Texterkennung ----------

    private fun takeCardPhoto() {
        try {
            val dir = File(cacheDir, "foto").apply { mkdirs() }
            val f = File(dir, "karte.jpg")
            val u = FileProvider.getUriForFile(this, "$packageName.files", f)
            photoUri = u
            takePhoto.launch(u)
        } catch (e: Exception) {
            toast("Die Kamera konnte nicht gestartet werden. Wähle ein Foto aus der Galerie.")
        }
    }

    private fun readCard(uri: Uri) {
        toast("Text wird gelesen …")
        CardScan.read(this, uri) { raw ->
            when {
                raw == null -> toast("Das Foto konnte nicht geöffnet werden.")
                raw.isBlank() -> toast("Auf dem Foto wurde kein Text erkannt. Versuche es mit mehr Licht und weniger Schatten.")
                else -> showEdit(CardParser.parse(raw), "Erkannte Visitenkarte", raw)
            }
        }
    }

    // ---------- Prüfen und speichern ----------

    private fun showEdit(c: Contact, title: String, raw: String?, mine: Boolean = false) {
        onHome = false
        val col = page()
        col.addView(tv(title, 22f, GOLD, true), lp(4))
        col.addView(tv(if (mine) "Diese Angaben stehen später in deinem QR-Code." else "Bitte prüfe die Angaben und ändere, was nicht stimmt.", 13f, DIM), lp(2, 6))
        val cap = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        val first = field(col, "Vorname (auch Titel wie Dr.)", c.first, cap)
        val last = field(col, "Nachname", c.last, cap)
        val company = field(col, "Firma", c.company, cap)
        val titleE = field(col, "Position", c.title, cap)
        val mobile = field(col, "Mobil", c.mobile, InputType.TYPE_CLASS_PHONE)
        val phone = field(col, "Telefon", c.phone, InputType.TYPE_CLASS_PHONE)
        val mail = field(col, "E-Mail", c.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val web = field(col, "Webseite", c.web, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val street = field(col, "Straße und Nr.", c.street, cap)
        val zip = field(col, "PLZ", c.zip, InputType.TYPE_CLASS_NUMBER)
        val city = field(col, "Ort", c.city, cap)
        val country = field(col, "Land (leer = Deutschland)", c.country, cap)
        val note = field(col, "Notiz", c.note, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)

        fun read() = Contact(niceCase(first.text.toString().trim()), niceCase(last.text.toString().trim()), niceCase(company.text.toString().trim()), niceCase(titleE.text.toString().trim()),
            cleanPhone(mobile.text.toString()), cleanPhone(phone.text.toString()), mail.text.toString().trim(), web.text.toString().trim(),
            niceCase(street.text.toString().trim()), zip.text.toString().trim(), niceCase(city.text.toString().trim()), country.text.toString().trim(), note.text.toString().trim())

        if (mine) {
            col.addView(button("Speichern und QR-Code zeigen", true) {
                val k = read()
                if (k.isEmpty) { toast("Bitte trage mindestens deinen Namen ein."); return@button }
                saveMine(k); showMyQr()
            }, lp(18))
        } else {
            col.addView(button("👤  In Kontakte speichern", true) {
                val k = read()
                if (k.isEmpty) { toast("Es sind keine Angaben eingetragen."); return@button }
                saveToContacts(k)
            }, lp(18))
            col.addView(button("QR-Code dieses Kontakts zeigen") { val k = read(); if (!k.isEmpty) showQr(k, k.fullName.ifBlank { k.company }, backToEdit = { showEdit(k, title, raw) }) }, lp(10))
            col.addView(button("Als Kontaktdatei teilen (.vcf)") { val k = read(); if (!k.isEmpty) shareVcf(k) }, lp(10))
            if (raw != null) col.addView(linkText("Erkannten Rohtext ansehen") {
                AlertDialog.Builder(this).setTitle("Erkannter Text").setMessage(raw).setPositiveButton("OK", null).show()
            }, lp(6))
        }
        col.addView(button("Zurück") { showHome() }, lp(10))
    }

    private fun saveToContacts(c: Contact) {
        val i = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.NAME, c.fullName.ifBlank { c.company })
            if (c.company.isNotBlank()) putExtra(ContactsContract.Intents.Insert.COMPANY, c.company)
            if (c.title.isNotBlank()) putExtra(ContactsContract.Intents.Insert.JOB_TITLE, c.title)
            val p1 = c.mobile.ifBlank { c.phone }
            if (p1.isNotBlank()) { putExtra(ContactsContract.Intents.Insert.PHONE, p1); putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, if (c.mobile.isNotBlank()) ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE else ContactsContract.CommonDataKinds.Phone.TYPE_WORK) }
            if (c.mobile.isNotBlank() && c.phone.isNotBlank()) { putExtra(ContactsContract.Intents.Insert.SECONDARY_PHONE, c.phone); putExtra(ContactsContract.Intents.Insert.SECONDARY_PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_WORK) }
            if (c.email.isNotBlank()) { putExtra(ContactsContract.Intents.Insert.EMAIL, c.email); putExtra(ContactsContract.Intents.Insert.EMAIL_TYPE, ContactsContract.CommonDataKinds.Email.TYPE_WORK) }
            val adr = listOf(c.street, listOf(c.zip, c.city).filter { it.isNotBlank() }.joinToString(" "), c.country).filter { it.isNotBlank() }.joinToString(", ")
            if (adr.isNotBlank()) { putExtra(ContactsContract.Intents.Insert.POSTAL, adr); putExtra(ContactsContract.Intents.Insert.POSTAL_TYPE, ContactsContract.CommonDataKinds.StructuredPostal.TYPE_WORK) }
            if (c.note.isNotBlank()) putExtra(ContactsContract.Intents.Insert.NOTES, c.note)
            if (c.web.isNotBlank()) {
                val cv = ContentValues().apply {
                    put(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
                    put(ContactsContract.CommonDataKinds.Website.URL, c.web)
                }
                putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, arrayListOf(cv))
            }
        }
        try {
            pendingInter = true
            startActivity(i)
        } catch (e: Exception) {
            pendingInter = false
            toast("Die Kontakte-App konnte nicht geöffnet werden. Teile den Kontakt stattdessen als Datei.")
        }
    }

    // ---------- QR-Code lesen ----------

    private fun scanQr() {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
        val scanner = GmsBarcodeScanning.getClient(this, opts)
        scanner.startScan()
            .addOnSuccessListener { b ->
                val raw = b.rawValue.orEmpty()
                val c = VCard.parse(raw)
                if (c != null) showEdit(c, "Kontakt aus QR-Code", null)
                else {
                    val isUrl = raw.startsWith("http://", true) || raw.startsWith("https://", true)
                    AlertDialog.Builder(this).setTitle("Kein Kontakt im QR-Code")
                        .setMessage("Der QR-Code enthält keine Kontaktkarte:\n\n" + raw.take(400))
                        .setPositiveButton("OK", null)
                        .apply { if (isUrl) setNeutralButton("Link öffnen") { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw))) } }
                        .show()
                }
            }
            .addOnCanceledListener { }
            .addOnFailureListener { e ->
                toast("Der QR-Scanner konnte nicht gestartet werden. Bitte prüfe die Internetverbindung (Google Play-Dienste laden ihn beim ersten Mal nach).")
            }
    }

    // ---------- QR-Code zeigen ----------

    private fun qrBitmap(text: String, size: Int = 900): Bitmap {
        val hints = mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val px = IntArray(size * size) { if (m.get(it % size, it / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun showQr(c: Contact, name: String, backToEdit: (() -> Unit)?, mine: Boolean = false) {
        onHome = false
        val col = page()
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        col.addView(tv(if (mine) "Mein QR-Code" else "QR-Code", 22f, GOLD, true), lp(4))
        col.addView(tv(name, 16f, INK, true), lp(2))
        val vcf = VCard.build(c)
        val bmp = try { qrBitmap(vcf) } catch (e: Exception) { null }
        if (bmp == null) { col.addView(tv("Die Angaben sind zu lang für einen QR-Code. Kürze die Notiz.", 14f, BAD), lp(14)); }
        else {
            val frame = FrameLayout(this).apply { background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat() }; setPadding(dp(10), dp(10), dp(10), dp(10)) }
            frame.addView(ImageView(this).apply { setImageBitmap(bmp); adjustViewBounds = true })
            col.addView(frame, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })
            col.addView(tv("Die andere Person scannt den Code mit der Kamera oder einer QR-App und kann den Kontakt speichern.", 12f, DIM), lp(10))
            col.addView(button("Als Bild teilen", true) { shareQrImage(bmp) }, lp(14))
        }
        col.addView(button("Als Kontaktdatei teilen (.vcf)") { shareVcf(c) }, lp(10))
        if (mine) col.addView(button("Meine Daten ändern") { showEdit(c, "Meine Daten", null, mine = true) }, lp(10))
        col.addView(button("Zurück") { if (backToEdit != null) backToEdit() else showHome() }, lp(10))
    }

    // ---------- Eigene Daten ----------

    private fun loadMine(): Contact {
        val p = prefs()
        return Contact(p.getString("ich_first", "")!!, p.getString("ich_last", "")!!, p.getString("ich_company", "")!!, p.getString("ich_title", "")!!,
            p.getString("ich_mobile", "")!!, p.getString("ich_phone", "")!!, p.getString("ich_email", "")!!, p.getString("ich_web", "")!!,
            p.getString("ich_street", "")!!, p.getString("ich_zip", "")!!, p.getString("ich_city", "")!!, p.getString("ich_country", "")!!, p.getString("ich_note", "")!!)
    }

    private fun saveMine(c: Contact) {
        prefs().edit().putString("ich_first", c.first).putString("ich_last", c.last).putString("ich_company", c.company).putString("ich_title", c.title)
            .putString("ich_mobile", c.mobile).putString("ich_phone", c.phone).putString("ich_email", c.email).putString("ich_web", c.web)
            .putString("ich_street", c.street).putString("ich_zip", c.zip).putString("ich_city", c.city).putString("ich_country", c.country).putString("ich_note", c.note).apply()
    }

    private fun showMyQr() {
        val c = loadMine()
        if (c.isEmpty) showEdit(c, "Meine Daten", null, mine = true)
        else showQr(c, c.fullName.ifBlank { c.company }, null, mine = true)
    }

    // ---------- Teilen ----------

    private fun shareFile(f: File, mime: String, title: String) {
        val u = FileProvider.getUriForFile(this, "$packageName.files", f)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        pendingInter = true
        startActivity(Intent.createChooser(i, title))
    }

    private fun shareVcf(c: Contact) {
        try {
            val dir = File(cacheDir, "teilen").apply { mkdirs() }
            val name = c.fullName.ifBlank { c.company }.replace(Regex("[^A-Za-z0-9ÄÖÜäöüß_-]+"), "_").ifBlank { "Kontakt" }
            val f = File(dir, "$name.vcf")
            f.writeText(VCard.build(c), Charsets.UTF_8)
            shareFile(f, "text/x-vcard", "Kontakt teilen")
        } catch (e: Exception) { toast("Die Datei konnte nicht erstellt werden.") }
    }

    private fun shareQrImage(b: Bitmap) {
        try {
            val dir = File(cacheDir, "teilen").apply { mkdirs() }
            val f = File(dir, "QR-Code.png")
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            shareFile(f, "image/png", "QR-Code teilen")
        } catch (e: Exception) { toast("Das Bild konnte nicht erstellt werden.") }
    }
}
