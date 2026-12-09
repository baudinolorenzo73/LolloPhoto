package it.oltreilsentiero.lollophoto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Funzioni locali: nessuna API di rete, nessun accesso indiscriminato allo storage. */
class PhotoEngine(private val context: Context) {
    data class Source(val file: DocumentFile, val relative: String, val size: Long)
    data class Metadata(val width: Int, val height: Int, val orientation: Int, val geo: Geo?, val type: String)
    data class Geo(val cropW: Int, val cropH: Int, val fullW: Int, val fullH: Int, val left: Int, val top: Int) {
        val isFull: Boolean get() = cropW == fullW && cropH == fullH && left == 0 && top == 0
        val isHoriz360: Boolean get() = cropW == fullW && left == 0
        fun scaled(newWidth: Int, newHeight: Int): Geo {
            // Il ridimensionamento WebP può arrotondare i due assi in modo indipendente.
            val sx = newWidth.toDouble() / cropW
            val sy = newHeight.toDouble() / cropH
            return Geo(newWidth, newHeight, max(newWidth, (fullW * sx).roundToInt()),
                max(newHeight, (fullH * sy).roundToInt()), (left * sx).roundToInt(), (top * sy).roundToInt())
        }
        fun xmp(): String = """<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="LolloPhoto">
<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"
 GPano:UsePanoramaViewer="True" GPano:ProjectionType="equirectangular"
 GPano:CroppedAreaImageWidthPixels="$cropW" GPano:CroppedAreaImageHeightPixels="$cropH"
 GPano:FullPanoWidthPixels="$fullW" GPano:FullPanoHeightPixels="$fullH"
 GPano:CroppedAreaLeftPixels="$left" GPano:CroppedAreaTopPixels="$top" />
</rdf:RDF></x:xmpmeta>"""
    }
    data class Analyzed(val source: Source, val metadata: Metadata?, val error: String? = null)
    data class ExportInfo(val relative: String, val category: String, val before: Long, val after: Long,
        val output: String, val thumbnail: String?, val gpanoSaved: Boolean)
    data class SimilarMatch(val a: Source, val b: Source, val distance: Int)

    companion object {
        fun isImage(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in
            setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp")
        fun isJunk(name: String): Boolean = name.startsWith(".") || name.startsWith(".trashed-", true)
        private fun xmpNumber(x: String, key: String): Int? {
            val rx = Regex("(?:GPano:)?${Regex.escape(key)}\\s*=\\s*[\\\"'](\\d+)[\\\"']|<(?:GPano:)?${Regex.escape(key)}>(\\d+)</(?:GPano:)?${Regex.escape(key)}>", RegexOption.IGNORE_CASE)
            val m = rx.find(x) ?: return null
            return (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
        }
        fun parseGpano(xmp: String?): Geo? {
            if (xmp.isNullOrBlank() || !xmp.contains("equirectangular", ignoreCase = true)) return null
            val a = listOf("CroppedAreaImageWidthPixels", "CroppedAreaImageHeightPixels", "FullPanoWidthPixels",
                "FullPanoHeightPixels", "CroppedAreaLeftPixels", "CroppedAreaTopPixels").map { xmpNumber(xmp, it) ?: return null }
            val g = Geo(a[0], a[1], a[2], a[3], a[4], a[5])
            if (g.cropW < 1 || g.cropH < 1 || g.fullW < 1 || g.fullH < 1 || g.left < 0 || g.top < 0 ||
                g.left.toLong() + g.cropW > g.fullW || g.top.toLong() + g.cropH > g.fullH) return null
            return g
        }
        fun isInside(input: Uri, output: Uri): Boolean {
            if (input.authority != output.authority) return false
            return try {
                val source = DocumentsContract.getTreeDocumentId(input)
                val dest = DocumentsContract.getTreeDocumentId(output)
                dest == source || dest.startsWith("$source/") || dest.startsWith("$source%2F")
            } catch (_: Exception) { input == output }
        }
        fun distance(x: Long, y: Long) = java.lang.Long.bitCount(x xor y)
    }

    private val cr get() = context.contentResolver
    fun walk(root: DocumentFile, stop: AtomicBoolean, log: (String) -> Unit): List<Source> {
        val result = mutableListOf<Source>()
        fun recur(dir: DocumentFile, prefix: String) {
            if (stop.get()) return
            val children = try { dir.listFiles().sortedBy { it.name?.lowercase() ?: "" } }
                catch (ex: Exception) { log("Cartella non accessibile: $prefix — ${ex.message}"); return }
            for (child in children) {
                if (stop.get()) break
                val name = child.name ?: continue
                if (isJunk(name)) continue
                if (child.isDirectory) recur(child, "$prefix$name/")
                else if (child.isFile && isImage(name)) result.add(Source(child, "$prefix$name", child.length()))
            }
        }
        recur(root, "")
        return result
    }

    fun info(source: Source): Metadata {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(source.file.uri).use { input -> requireNotNull(input); BitmapFactory.decodeStream(input, null, options) }
        val width = options.outWidth
        val height = options.outHeight
        require(width > 0 && height > 0) { "Formato immagine non decodificabile" }
        require(width.toLong() * height <= 400_000_000L) { "File oltre il limite di sicurezza (400 MP)" }
        var orient = ExifInterface.ORIENTATION_NORMAL
        var xmp: String? = null
        try {
            cr.openInputStream(source.file.uri).use { input ->
                requireNotNull(input)
                val exif = ExifInterface(input)
                orient = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                xmp = exif.getAttributeBytes(ExifInterface.TAG_XMP)?.toString(Charsets.UTF_8)
                    ?: exif.getAttribute(ExifInterface.TAG_XMP)
            }
        } catch (_: Exception) { /* I dati EXIF possono mancare: la foto rimane elaborabile. */ }
        val geo = parseGpano(xmp)
        val type = when {
            geo != null && geo.isFull -> "Sfera 360° completa"
            geo != null && geo.isHoriz360 -> "360° con ritaglio verticale"
            geo != null -> "Panorama GPano parziale"
            width.toDouble() / height in 1.95..2.05 -> "Possibile 360° (da verificare)"
            width >= height * 2.4 -> "Panorama orizzontale"
            else -> "Fotografia"
        }
        return Metadata(width, height, orient, geo, type)
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP

    private fun decode(source: Source, m: Metadata, maxEdge: Int): Bitmap {
        val ratio = max(m.width.toDouble() / maxEdge, m.height.toDouble() / maxEdge)
        var sample = 1
        while (sample * 2.0 < ratio) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = cr.openInputStream(source.file.uri).use { input ->
            requireNotNull(input) { "Impossibile leggere l'immagine" }
            BitmapFactory.decodeStream(input, null, opts) ?: error("Immagine non decodificabile")
        }
        var bitmap = decoded
        val scale = min(1.0, maxEdge.toDouble() / max(bitmap.width, bitmap.height))
        if (scale < 1.0) {
            bitmap = Bitmap.createScaledBitmap(bitmap,
                max(1, (bitmap.width * scale).roundToInt()), max(1, (bitmap.height * scale).roundToInt()), true)
            decoded.recycle()
        }
        // Le sferiche ruotate sono già escluse dall'esportazione GPano.
        if (m.geo == null && m.orientation in setOf(3, 6, 8)) {
            val degrees = when (m.orientation) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
            if (rotated !== bitmap) bitmap.recycle()
            bitmap = rotated
        }
        return bitmap
    }

    private fun ensureFolder(root: DocumentFile, path: String): DocumentFile {
        var folder = root
        for (p in path.split('/').filter { it.isNotBlank() }) {
            val existing = folder.findFile(p)
            folder = when {
                existing == null -> folder.createDirectory(p) ?: error("Impossibile creare $p")
                existing.isDirectory -> existing
                else -> error("Il nome $p è già occupato da un file")
            }
        }
        return folder
    }
    private fun fileName(src: Source): String {
        val raw = src.file.name ?: "foto.jpg"
        // Non confliggono foto.jpg e foto.png.
        val stem = raw.substringBeforeLast('.', raw)
        val ext = raw.substringAfterLast('.', "img").lowercase(Locale.ROOT)
        return "${stem}_${ext}.webp"
    }
    private fun writeFile(folder: DocumentFile, name: String, tmp: File, skipExisting: Boolean = true): Pair<Boolean, Long> {
        if (skipExisting && folder.findFile(name) != null) return Pair(false, 0L)
        val target = folder.createFile("image/webp", name) ?: error("Impossibile creare $name")
        try {
            cr.openOutputStream(target.uri, "wt").use { output ->
                requireNotNull(output)
                FileInputStream(tmp).use { it.copyTo(output, bufferSize = 128 * 1024) }
            }
        } catch (e: Exception) {
            target.delete() // Solo il file di output appena creato, mai un originale.
            throw e
        }
        return Pair(true, target.length())
    }

    fun export(sources: List<Source>, outputRoot: DocumentFile, quality: Int, photosMax: Int,
        panoMax: Int, thumbMax: Int, thumbnails: Boolean, stop: AtomicBoolean, log: (String) -> Unit): List<ExportInfo> {
        require(quality in 1..100)
        val web = ensureFolder(outputRoot, "web")
        val mini = if (thumbnails) ensureFolder(outputRoot, "miniature") else null
        val entries = mutableListOf<ExportInfo>()
        for ((i, src) in sources.withIndex()) {
            if (stop.get()) break
            val tmp = File.createTempFile("lollophoto_", ".webp", context.cacheDir)
            val thumb = File.createTempFile("lollophoto_thumb_", ".webp", context.cacheDir)
            try {
                val m = info(src)
                // Un orientamento incompatibile rompe la proiezione GPano: salta anziché pubblicare dati errati.
                if (m.geo != null && m.orientation !in listOf(0, 1)) {
                    log("SKIP GPano ruotato: ${src.relative}")
                    continue
                }
                val limit = if (m.geo != null || m.type.contains("Panorama") || m.type.contains("360")) panoMax else photosMax
                val target = ensureFolder(web, src.relative.substringBeforeLast('/', ""))
                val name = fileName(src)
                val already = target.findFile(name)
                if (already != null) {
                    val subdir = src.relative.substringBeforeLast('/', "")
                    val newPath = "web/${if (subdir.isEmpty()) "" else "$subdir/"}$name"
                    val thumbnailPath = if (mini != null) {
                        val existingThumb = ensureFolder(mini, subdir).findFile(name)
                        if (existingThumb == null) null else "miniature/${if (subdir.isEmpty()) "" else "$subdir/"}$name"
                    } else null
                    val existingGpano = try {
                        cr.openInputStream(already.uri).use { input ->
                            requireNotNull(input)
                            val exif = ExifInterface(input)
                            val attr = exif.getAttributeBytes(ExifInterface.TAG_XMP)?.toString(Charsets.UTF_8)
                                ?: exif.getAttribute(ExifInterface.TAG_XMP)
                            parseGpano(attr) != null
                        }
                    } catch (_: Exception) { false }
                    entries.add(ExportInfo(src.relative, m.type, src.size, already.length(),
                        newPath, thumbnailPath, existingGpano))
                    log("Già presente, non sovrascritto: ${src.relative}")
                    continue
                }
                val bitmap = decode(src, m, limit)
                val gpano = m.geo?.scaled(bitmap.width, bitmap.height)
                var saved = false
                try {
                    FileOutputStream(tmp).use { require(bitmap.compress(webpFormat(), quality, it)) }
                    if (gpano != null) {
                        try {
                            val edited = ExifInterface(tmp.absolutePath)
                            edited.setAttribute(ExifInterface.TAG_XMP, gpano.xmp())
                            edited.saveAttributes()
                            val verify = ExifInterface(tmp.absolutePath)
                            val written = verify.getAttributeBytes(ExifInterface.TAG_XMP)?.toString(Charsets.UTF_8)
                                ?: verify.getAttribute(ExifInterface.TAG_XMP)
                            saved = parseGpano(written) == gpano
                            if (!saved) log("ATTENZIONE: GPano non verificato per ${src.relative}; geometria disponibile in catalogo")
                        } catch (e: Exception) {
                            // Il visualizzatore web può usare il catalogo; segnaliamo il metadato mancante.
                            log("GPano non incorporato in ${src.relative}: ${e.message}")
                        }
                    }
                    val write = writeFile(target, name, tmp)
                    var tn: String? = null
                    if (mini != null) {
                        val tiny = ensureFolder(mini, src.relative.substringBeforeLast('/', ""))
                        val miniName = name
                        if (tiny.findFile(miniName) == null) {
                            val scale = min(1.0, thumbMax.toDouble() / max(bitmap.width, bitmap.height))
                            val preview = if (scale < 1) Bitmap.createScaledBitmap(bitmap,
                                max(1, (bitmap.width * scale).roundToInt()), max(1, (bitmap.height * scale).roundToInt()), true) else bitmap
                            FileOutputStream(thumb).use { require(preview.compress(webpFormat(), quality, it)) }
                            writeFile(tiny, miniName, thumb)
                            if (preview !== bitmap) preview.recycle()
                        }
                        tn = "miniature/${src.relative.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }}$miniName"
                    }
                    val subdir = src.relative.substringBeforeLast('/', "")
                    val newPath = "web/${if (subdir.isEmpty()) "" else "$subdir/"}$name"
                    entries.add(ExportInfo(src.relative, m.type, src.size, if (write.second > 0) write.second else tmp.length(),
                        newPath, tn, saved))
                    log("${i + 1}/${sources.size} ${src.relative} → ${tmp.length() / 1024} KB")
                } finally { bitmap.recycle() }
            } catch (e: OutOfMemoryError) { log("MEMORIA INSUFFICIENTE ${src.relative} (saltata)") }
              catch (e: Exception) { log("ERRORE ${src.relative}: ${e.message}") }
              finally { tmp.delete(); thumb.delete() }
        }
        saveCatalog(outputRoot, entries, log)
        return entries
    }

    private fun saveCatalog(root: DocumentFile, entries: List<ExportInfo>, log: (String)->Unit) {
        val out = JSONObject().put("version", "android-0.1.0").put("items", JSONArray().also { arr ->
            entries.forEach { e -> arr.put(JSONObject().put("origine", e.relative).put("tipo", e.category)
                .put("bytes_originali", e.before).put("bytes_web", e.after).put("web", e.output)
                .put("miniatura", e.thumbnail ?: JSONObject.NULL).put("gpano_verificato", e.gpanoSaved)) }
        })
        val file = root.findFile("catalogo-foto.json") ?: root.createFile("application/json", "catalogo-foto.json")
        if (file != null) cr.openOutputStream(file.uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(out.toString(2)) }
        else log("Catalogo JSON non salvato")
    }

    private fun digest(doc: DocumentFile): String {
        val md = MessageDigest.getInstance("SHA-256")
        cr.openInputStream(doc.uri).use { stream ->
            requireNotNull(stream)
            val buffer = ByteArray(128 * 1024)
            while (true) { val n = stream.read(buffer); if (n < 0) break; md.update(buffer, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    fun exactGroups(sources: List<Source>, stop: AtomicBoolean, log: (String)->Unit): List<List<Source>> {
        val sized = sources.groupBy { it.size }.filterKeys { it > 0 }.values.filter { it.size > 1 }
        val output = mutableListOf<List<Source>>()
        for (list in sized) {
            if (stop.get()) break
            val byHash = mutableMapOf<String, MutableList<Source>>()
            for (s in list) {
                if (stop.get()) break
                try { byHash.getOrPut(digest(s.file)) { mutableListOf() }.add(s) }
                catch (e: Exception) { log("Hash non riuscito: ${s.relative}: ${e.message}") }
            }
            output.addAll(byHash.values.filter { it.size > 1 })
        }
        return output.sortedByDescending { it.sumOf { s -> s.size } }
    }
    private fun dHash(s: Source): Long {
        val m = info(s)
        val bitmap = decode(s, m, 128)
        try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            try {
                var result = 0L
                for (y in 0 until 8) for (x in 0 until 8) {
                    val a = scaled.getPixel(x, y); val b = scaled.getPixel(x + 1, y)
                    fun lum(c: Int): Int = 299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)
                    result = (result shl 1) or if (lum(a) > lum(b)) 1L else 0L
                }
                return result
            } finally { scaled.recycle() }
        } finally { bitmap.recycle() }
    }
    fun similarPairs(sources: List<Source>, stop: AtomicBoolean, log: (String)->Unit, maxDist: Int = 8): List<SimilarMatch> {
        val fp = mutableListOf<Triple<Source, Long, Double>>()
        for (s in sources) {
            if (stop.get()) break
            try {
                val m = info(s)
                fp.add(Triple(s, dHash(s), m.width.toDouble() / m.height))
            } catch (e: Exception) { log("Saltata in ricerca simili: ${s.relative}: ${e.message}") }
        }
        val pairs = mutableListOf<SimilarMatch>()
        for (i in fp.indices) {
            if (stop.get()) break
            for (j in i + 1 until fp.size) {
                val x = fp[i]; val y = fp[j]
                if (abs(x.third - y.third) > .25) continue
                val d = distance(x.second, y.second)
                if (d <= maxDist) pairs.add(SimilarMatch(x.first, y.first, d))
                if (pairs.size >= 300) return pairs.sortedBy { it.distance }
            }
        }
        return pairs.sortedBy { it.distance }
    }

    // Solo duplicati identici, su consenso; destinazione separata obbligatoria.
    fun quarantine(files: List<kotlin.Pair<Source, Source>>, destRoot: DocumentFile, stop: AtomicBoolean,
                   log: (String)->Unit): Int {
        val folder = ensureFolder(destRoot, "LolloDuplicati_${System.currentTimeMillis()}")
        val logItems = JSONArray()
        var count = 0
        for ((src, keeper) in files) {
            if (stop.get()) break
            try {
                // Il gruppo può essere cambiato dopo la scansione: confrontiamo SEMPRE
                // la copia da spostare con quella che resterà in origine prima di procedere.
                val currentHash = digest(src.file)
                val retainedHash = digest(keeper.file)
                if (currentHash != retainedHash) {
                    log("Hash mutato dopo la scansione, salto: ${src.relative}")
                    continue
                }
                val subdir = ensureFolder(folder, src.relative.substringBeforeLast('/', ""))
                val name = src.file.name ?: continue
                if (subdir.findFile(name) != null) { log("Conflitto: $name (saltato)"); continue }
                val originalHash = currentHash
                val newDoc = subdir.createFile(src.file.type ?: "application/octet-stream", name)
                    ?: error("Impossibile creare copia")
                try {
                    cr.openInputStream(src.file.uri).use { input ->
                        requireNotNull(input)
                        cr.openOutputStream(newDoc.uri, "wt").use { output -> requireNotNull(output); input.copyTo(output, 128 * 1024) }
                    }
                    if (digest(newDoc) != originalHash) error("SHA-256 differente dopo la copia")
                    // Registro scritto prima della rimozione; se fallisce non rimuoviamo l'origine.
                    val item = JSONObject().put("origine_uri", src.file.uri.toString()).put("origine",src.relative)
                        .put("quarantena_uri",newDoc.uri.toString()).put("sha256",originalHash)
                    logItems.put(item)
                    saveQuarantineJournal(folder, logItems)
                    if (stop.get()) { log("Operazione interrotta prima della rimozione: ${src.relative}"); break }
                    if (!src.file.delete()) error("Origine non spostata; copia verificata rimasta in quarantena")
                    count++
                    log("Spostato: ${src.relative}")
                } catch (e: Exception) {
                    log("Trasferimento incompleto ${src.relative}: ${e.message}")
                    // Per sicurezza NON si cancellano copie verificate in caso di incertezza.
                }
            } catch (e: Exception) { log("Quarantena: ${src.relative}: ${e.message}") }
        }
        return count
    }
    private fun saveQuarantineJournal(folder: DocumentFile, items: JSONArray) {
        val name = "registro-ripristino.json"
        val doc = folder.findFile(name) ?: folder.createFile("application/json", name) ?: error("Registro non creabile")
        cr.openOutputStream(doc.uri, "wt").use { output ->
            requireNotNull(output)
            output.write(JSONObject().put("version",1).put("items",items).toString(2).toByteArray(Charsets.UTF_8))
        }
    }
}
