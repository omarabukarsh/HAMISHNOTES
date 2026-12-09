package com.hamishnotes.app

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * نسخة الآيباد من EditablePdf (نفس الصيغة v2 المشتركة مع أندرويد):
 * الملف النظيف وبيانات التعليقات وصورها مرفقة داخل الـPDF.
 */
object EditablePdf {
    private const val DATA = "hamish-data.json"
    private const val META = "hamish-meta.json"
    private const val IMG = "hamish-img-"
    const val ORIG = "hamish-orig.pdf"
    const val IOS = "hamish-ios-"

    fun contentCount(page: PDPage): Int = 1

    fun embed(doc: PDDocument, dataJson: String, counts: List<Int>, images: List<File>, orig: File? = null, extras: List<File> = emptyList()) {
        val hasOrig = orig != null && orig.exists() && orig.length() > 0
        val map = doc.attachments
        map[DATA] = dataJson.encodeToByteArray()
        map[META] = JSONObject().put("v", if (hasOrig) 2 else 1).put("counts", JSONArray(counts)).toString().encodeToByteArray()
        images.filter { it.exists() }.forEach { map[IMG + it.name] = it.readBytes() }
        if (hasOrig) map[ORIG] = orig!!.readBytes()
        extras.filter { it.exists() && it.name.startsWith(IOS) }.forEach { map[it.name] = it.readBytes() }
    }

    fun restore(file: File, writeData: (String) -> Unit, imgDir: File, extrasDir: File? = null): Boolean {
        val tmp = File(file.parentFile, file.name + ".tmp")
        return try {
            val names = PdfAttach.read(file) ?: return false
            val data = names[DATA]?.decodeToString() ?: return false
            if (names[META] == null) return false
            JSONObject(data)
            // الصيغة القديمة v1 (بلا أصل نظيف) تبقى نسخة نهائية على الآيباد
            val orig = names[ORIG] ?: return false
            tmp.writeBytes(orig)
            if (!isPdf(tmp)) {
                tmp.delete()
                return false
            }
            imgDir.mkdirs()
            names.forEach { (n, bytes) ->
                if (n.startsWith(IMG)) safeChild(imgDir, n.removePrefix(IMG))?.writeBytes(bytes)
                else if (extrasDir != null && n.startsWith(IOS)) {
                    extrasDir.mkdirs()
                    safeChild(extrasDir, n)?.writeBytes(bytes)
                }
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            writeData(data)
            true
        } catch (t: Throwable) {
            tmp.delete()
            false
        }
    }

    private fun safeChild(dir: File, name: String): File? =
        if (name.isEmpty() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) null else File(dir, name)

    private fun isPdf(f: File): Boolean = try {
        val b = f.readBytes().let { it.copyOf(minOf(it.size, 1024)) }
        CharArray(b.size) { (b[it].toInt() and 0xff).toChar() }.concatToString().contains("%PDF-")
    } catch (e: Throwable) {
        false
    }
}
