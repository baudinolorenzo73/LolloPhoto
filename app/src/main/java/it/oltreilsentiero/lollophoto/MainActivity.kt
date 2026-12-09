package it.oltreilsentiero.lollophoto

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    private val midnight = Color.rgb(13, 23, 33)
    private val darkPanel = Color.rgb(25, 39, 54)
    private val teal = Color.rgb(51, 211, 221)
    private val orange = Color.rgb(250, 163, 71)
    private val white = Color.rgb(231, 236, 244)
    private val secondary = Color.rgb(173, 194, 214)
    private val work = Executors.newSingleThreadExecutor()
    private val cancel = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var engine: PhotoEngine
    private lateinit var labelSource: TextView
    private lateinit var labelTarget: TextView
    private lateinit var status: TextView
    private lateinit var logText: TextView
    private val fullLog = StringBuilder()
    private lateinit var progress: ProgressBar
    private lateinit var qualityEdit: EditText
    private lateinit var qualitySeek: SeekBar
    private lateinit var thumbnails: CheckBox
    private var running = false
    private var sourceUri: Uri? = null
    private var outputUri: Uri? = null
    private var sources = listOf<PhotoEngine.Source>()
    private var groups = listOf<List<PhotoEngine.Source>>()
    private var pendingMove = listOf<kotlin.Pair<PhotoEngine.Source, PhotoEngine.Source>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = PhotoEngine(this)
        window.statusBarColor = midnight
        window.navigationBarColor = midnight
        window.decorView.systemUiVisibility = 0
        val prefs = getSharedPreferences("lollophoto", MODE_PRIVATE)
        sourceUri = prefs.getString("source", null)?.let(Uri::parse)
        outputUri = prefs.getString("output", null)?.let(Uri::parse)
        buildUi()
        refreshFolderLabels()
    }

    private fun ui(action: () -> Unit) = handler.post(action)
    private fun text(s: String, size: Float, color: Int = white, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, 7, 0, 7)
        }
    }
    private fun button(title: String, color: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 14f
            setTextColor(midnight)
            setBackgroundColor(color)
            setOnClickListener { onClick() }
            val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            p.topMargin = 6
            layoutParams = p
        }
    }
    private fun label(t: String, parent: LinearLayout) {
        parent.addView(text(t, 12f, secondary, true))
    }
    private fun buildUi() {
        val root = ScrollView(this).apply { setBackgroundColor(midnight); setFillViewport(true) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 25, 20, 35)
        }
        root.addView(content)
        setContentView(root)
        content.addView(text("LolloPhoto OPTIMIZER", 27f, teal, true))
        content.addView(text("Oltre il Sentiero · Android 0.1.1", 12f, secondary))
        content.addView(text("Camminare. Osservare. Meravigliarsi.", 12f, orange))
        content.addView(text("ORIGINE — Foto originali", 12f, secondary, true))
        labelSource = text("Nessuna cartella selezionata", 13f)
        content.addView(labelSource)
        content.addView(button("Scegli cartella delle fotografie", teal) { chooseFolder(1) })
        content.addView(text("DESTINAZIONE — Copie WebP", 12f, secondary, true))
        labelTarget = text("Nessuna cartella selezionata", 13f)
        content.addView(labelTarget)
        content.addView(button("Scegli cartella di destinazione", teal) { chooseFolder(2) })
        content.addView(text("QUALITÀ WEBP", 12f, secondary, true))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        qualitySeek = SeekBar(this).apply {
            max = 99; progress = 81
            layoutParams = LinearLayout.LayoutParams(0, 55, 1f)
        }
        qualityEdit = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            setText("82")
            setTextColor(white)
            textSize = 16f
            width = 72
        }
        controls.addView(qualitySeek)
        controls.addView(qualityEdit)
        controls.addView(text("%", 15f, orange))
        qualitySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) qualityEdit.setText("${p + 1}")
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        content.addView(controls)
        thumbnails = CheckBox(this).apply {
            text = "Crea miniature (640 px) — modalità sito leggero"
            setTextColor(white)
            isChecked = true
            buttonTintList = android.content.res.ColorStateList.valueOf(teal)
        }
        content.addView(thumbnails)
        content.addView(text("RISULTATI WEB · Foto 1920 px · Panorami 4096 px", 12f, secondary))
        content.addView(button("1 · Analizza cartella", teal) { analyze() })
        content.addView(button("2 · Esporta WebP + miniature", orange) { confirmExport() })
        content.addView(button("3 · Cerca duplicati IDENTICI (SHA-256)", teal) { findIdentical() })
        content.addView(button("4 · Cerca fotografie SIMILI (dHash)", teal) { findSimilar() })
        content.addView(button("5 · Sposta duplicati (quarantena)", orange) { reviewQuarantine() })
        content.addView(button("6 · Ripristina dalla quarantena", teal) { chooseFolder(4) })
        content.addView(button("INTERROMPI", Color.rgb(205, 95, 98)) { cancel.set(true); showStatus("Interruzione richiesta…") })
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
        }
        content.addView(progress)
        status = text("Pronto. Le fotografie originali non vengono modificate dall'esportazione.", 13f, white)
        content.addView(status)
        content.addView(text("REGISTRO", 12f, teal, true))
        content.addView(button("COPIA LOG", teal) { copyLog() })
        logText = text("", 12f, secondary)
        logText.setBackgroundColor(darkPanel)
        logText.setPadding(12, 12, 12, 12)
        content.addView(logText)
        content.addView(text("Funziona offline · Nessun account · Nessuna cancellazione automatica", 11f, secondary))
    }
    private fun refreshFolderLabels() {
        labelSource.text = sourceUri?.lastPathSegment ?: "Nessuna cartella selezionata"
        labelTarget.text = outputUri?.lastPathSegment ?: "Nessuna cartella selezionata"
    }
    private fun chooseFolder(request: Int) {
        if (running) { showStatus("Attendi la conclusione dell'operazione"); return }
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }, request)
    }
    @Deprecated("Storage Access Framework returns an activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        try {
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            when (requestCode) {
                1 -> { sourceUri = uri; sources = emptyList(); groups = emptyList(); getSharedPreferences("lollophoto",MODE_PRIVATE).edit().putString("source", uri.toString()).apply() }
                2 -> { outputUri = uri; getSharedPreferences("lollophoto",MODE_PRIVATE).edit().putString("output", uri.toString()).apply() }
                3 -> launchQuarantine(uri)
                4 -> restoreQuarantine(uri)
            }
            refreshFolderLabels()
        } catch (e: Exception) { showStatus("Accesso cartella non consentito: ${e.message}") }
    }
    private fun showStatus(s: String) = ui { status.text = s }
    private fun log(s: String) = ui {
        if (fullLog.isNotEmpty()) fullLog.append('\n')
        fullLog.append(s)
        val old = logText.text.toString()
        logText.text = (old + "\n" + s).takeLast(9000)
    }
    private fun copyLog() {
        val entries = fullLog.toString()
        if (entries.isBlank()) {
            Toast.makeText(this, "Il registro è vuoto", Toast.LENGTH_SHORT).show()
            return
        }
        val payload = "LolloPhoto Optimizer Android v0.1.1\nStato: ${status.text}\n\n$entries"
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Registro LolloPhoto", payload))
        Toast.makeText(this, "Registro copiato negli appunti", Toast.LENGTH_SHORT).show()
    }
    private fun runTask(name: String, action: () -> Unit) {
        if (running) { showStatus("Operazione già in corso"); return }
        running = true; cancel.set(false)
        progress.isIndeterminate = true
        showStatus(name)
        work.execute {
            try { action() }
            catch (e: Throwable) { log("ERRORE: ${e.message}"); showStatus("Errore: ${e.message}") }
            finally { ui { running = false; progress.isIndeterminate = false; progress.progress = 0 } }
        }
    }
    private fun rootUri(uri: Uri?): DocumentFile? = uri?.let { DocumentFile.fromTreeUri(this, it) }
    private fun ensureSource(): DocumentFile? {
        val root = rootUri(sourceUri)
        if (root == null) showStatus("Seleziona prima la cartella ORIGINE")
        return root
    }
    private fun ensureDest(): DocumentFile? {
        val root = rootUri(outputUri)
        if (root == null) showStatus("Seleziona prima la cartella DESTINAZIONE")
        return root
    }
    private fun analyze() {
        val root = ensureSource() ?: return
        runTask("Scansione fotografie…") {
            sources = engine.walk(root, cancel, ::log)
            var full = 0; var partial = 0; var panoramic = 0; var errors = 0
            for ((i, s) in sources.withIndex()) {
                if (cancel.get()) break
                try {
                    val m = engine.info(s)
                    when {
                        m.type == "Sfera 360° completa" -> full++
                        m.geo != null -> partial++
                        m.type.contains("Panorama") || m.type.contains("360") -> panoramic++
                    }
                } catch (e: Exception) { errors++; log("Non analizzabile: ${s.relative}: ${e.message}") }
                if (i % 25 == 0) showStatus("Analisi ${i + 1}/${sources.size}")
            }
            showStatus("Foto ${sources.size} · Sfere $full · GPano parziali $partial · Panorami/possibili $panoramic · Errori $errors")
        }
    }
    private fun requirePhotos(): Boolean {
        if (sources.isEmpty()) { showStatus("Premi prima 1 · Analizza cartella"); return false }
        return true
    }
    private fun confirmExport() {
        if (!requirePhotos()) return
        val target = ensureDest() ?: return
        if (sourceUri == null || outputUri == null || PhotoEngine.isInside(sourceUri!!, outputUri!!)) {
            showStatus("Destinazione non consentita: scegli una cartella ESTERNA all'origine")
            return
        }
        val quality = qualityEdit.text.toString().toIntOrNull()
        if (quality == null || quality !in 1..100) { showStatus("Qualità consentita: 1–100"); return }
        val makeThumbs = thumbnails.isChecked
        AlertDialog.Builder(this).setTitle("Esportare le fotografie?")
            .setMessage("${sources.size} file, WebP qualità $quality%. Verranno create le cartelle 'web' e 'miniature' (se attiva). I file già esportati saranno saltati; nessun originale sarà modificato.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Esporta") { _, _ ->
                runTask("Esportazione in corso…") {
                    val result = engine.export(sources, target, quality, 1920, 4096, 640, makeThumbs, cancel, ::log)
                    val saved = result.sumOf { it.before - it.after }
                    showStatus("Esportate ${result.size} foto · Risparmio ${(saved / 1e6).toInt()} MB · Catalogo JSON creato")
                }
            }.show()
    }
    private fun findIdentical() {
        if (!requirePhotos()) return
        runTask("SHA-256 in corso…") {
            groups = engine.exactGroups(sources, cancel, ::log)
            val redundant = groups.sumOf { it.size - 1 }
            showStatus("Duplicati identici: ${groups.size} gruppi, $redundant copie in eccesso")
            log("Ricerca identici completata: $redundant copie, 0 spostamenti effettuati")
        }
    }
    private fun findSimilar() {
        if (!requirePhotos()) return
        runTask("Confronto fotografico in corso…") {
            val result = engine.similarPairs(sources, cancel, ::log)
            showStatus("${result.size} coppie visivamente simili — nessuna copia spostata")
            if (result.isNotEmpty()) {
                val lines = result.take(35).joinToString("\n\n") { p ->
                    "dHash=${p.distance}\n${p.a.relative}\n${p.b.relative}"
                }
                ui { AlertDialog.Builder(this).setTitle("Possibili foto simili")
                    .setMessage("Controlla personalmente gli originali. Due scatti diversi possono sembrare identici.\n\n$lines")
                    .setPositiveButton("Chiudi", null).show() }
            }
        }
    }
    private fun reviewQuarantine() {
        if (groups.isEmpty()) { showStatus("Prima esegui 3 · Cerca duplicati identici"); return }
        val choices = mutableListOf<kotlin.Pair<PhotoEngine.Source, PhotoEngine.Source>>()
        fun reviewGroup(index: Int) {
            if (index >= groups.size) {
                pendingMove = choices.toList()
                if (pendingMove.isEmpty()) return
                val bytes = pendingMove.sumOf { it.first.size }
                AlertDialog.Builder(this).setTitle("Conferma quarantena")
                    .setMessage("Spostare ${pendingMove.size} copie identiche (${bytes / 1e6} MB)? Un file per gruppo resterà in origine. Scegli una cartella di quarantena ESTERNA alla sorgente. Viene prodotto un registro di ripristino.")
                    .setNegativeButton("Annulla", null)
                    .setPositiveButton("Scegli quarantena") { _, _ -> chooseFolder(3) }.show()
                return
            }
            val group = groups[index]
            val labels = group.map { it.relative }.toTypedArray()
            var kept = 0
            AlertDialog.Builder(this).setTitle("Gruppo ${index + 1}/${groups.size} — conserva una copia")
                .setSingleChoiceItems(labels, 0) { _, selected -> kept = selected }
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Continua") { _, _ ->
                    choices.addAll(group.filterIndexed { pos, _ -> pos != kept }.map { it to group[kept] })
                    reviewGroup(index + 1)
                }.show()
        }
        reviewGroup(0)
    }
    private fun launchQuarantine(uri: Uri) {
        val source = sourceUri
        if (source == null || PhotoEngine.isInside(source, uri) || PhotoEngine.isInside(uri, source)) {
            showStatus("Cartella quarantena non consentita: deve essere separata dall'origine")
            return
        }
        val root = rootUri(uri) ?: return
        if (pendingMove.isEmpty()) return
        runTask("Copia, verifica SHA-256 e spostamento…") {
            val moved = engine.quarantine(pendingMove, root, cancel, ::log)
            showStatus("Spostate $moved/${pendingMove.size} copie. Registro nella quarantena; verifica i risultati.")
            groups = emptyList(); sources = emptyList()
        }
    }
    private fun restoreQuarantine(uri: Uri) {
        val source = ensureSource() ?: return
        val directory = rootUri(uri) ?: return
        AlertDialog.Builder(this).setTitle("Ripristino copie")
            .setMessage("Seleziona la sottocartella LolloDuplicati_... che contiene registro-ripristino.json. Nessuna foto già presente nell'origine sarà sovrascritta. La copia in quarantena rimarrà anche dopo il ripristino per sicurezza.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Ripristina") { _, _ ->
                runTask("Ripristino in corso…") {
                    val journal = directory.findFile("registro-ripristino.json") ?: error("Registro non trovato in questa cartella")
                    val json = contentResolver.openInputStream(journal.uri)?.bufferedReader()?.use { it.readText() } ?: error("Registro non leggibile")
                    val items = JSONObject(json).getJSONArray("items")
                    var restored = 0
                    for (i in 0 until items.length()) {
                        if (cancel.get()) break
                        val item = items.getJSONObject(i)
                        val rel = item.getString("origine")
                        val hash = item.getString("sha256")
                        val quarantined = Uri.parse(item.getString("quarantena_uri"))
                        val name = rel.substringAfterLast('/')
                        var destDir = source
                        for (part in rel.substringBeforeLast('/', "").split('/').filter { it.isNotBlank() }) {
                            destDir = destDir.findFile(part) ?: destDir.createDirectory(part) ?: error("Impossibile creare $part")
                        }
                        if (destDir.findFile(name) != null) { log("Esiste già, salto: $rel"); continue }
                        // Documento nella quarantena deve essere ancora accessibile.
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val mime = when (ext) { "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png";
                            "webp" -> "image/webp"; "heic", "heif" -> "image/heic"; else -> "application/octet-stream" }
                        val copy = destDir.createFile(mime, name) ?: error("Non posso creare $rel")
                        try {
                            contentResolver.openInputStream(quarantined).use { inp ->
                                requireNotNull(inp)
                                contentResolver.openOutputStream(copy.uri, "wt").use { out -> requireNotNull(out); inp.copyTo(out, 128 * 1024) }
                            }
                            val check = MessageDigest.getInstance("SHA-256")
                            contentResolver.openInputStream(copy.uri).use { input ->
                                requireNotNull(input)
                                val buf=ByteArray(128*1024)
                                while (true) { val n=input.read(buf); if (n<0) break; check.update(buf,0,n) }
                            }
                            val actual = check.digest().joinToString("") { "%02x".format(it) }
                            if (actual != hash) error("Ripristino non verificato: $rel")
                            restored++
                            log("Ripristinato: $rel")
                        } catch (e: Exception) {
                            copy.delete() // Solo file appena creato, non gli originali.
                            log("ERRORE ripristino $rel: ${e.message}")
                        }
                    }
                    showStatus("Ripristinati $restored file. Nessuna sovrascrittura.")
                }
            }.show()
    }
    override fun onDestroy() {
        cancel.set(true)
        work.shutdown()
        super.onDestroy()
    }
}
