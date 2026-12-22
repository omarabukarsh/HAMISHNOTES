package com.hamishnotes.app

import org.junit.Assume.assumeTrue
import org.junit.Test
import org.opencv.imgcodecs.Imgcodecs
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * يقرأ صفحات اختبار بالنماذج الحقيقية على الحاسوب ويكتب الناتج للمقارنة بالنص الصحيح.
 * يعمل فقط عند تحديد المجلد: RICH_PAGES=<مجلد صور> (وبجانب كل صورة، اختياريًا، <الاسم>.words.tsv من القراءة العادية).
 */
class RichQualityTest {
    @Test
    fun readPages() {
        val dirs = System.getenv("RICH_PAGES")?.split(':')?.map { File(it) }.orEmpty().filter { it.isDirectory }
        assumeTrue(dirs.isNotEmpty())
        nu.pattern.OpenCV.loadLocally()
        val assets = File("src/main/assets/rich")
        val models = RichModels({ n -> FileChannel.open(File(assets, n).toPath(), StandardOpenOption.READ).use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) as ByteBuffer } }, { File(assets, it).readText() }, 4)
        val a = RichAnalyzer(RichNets(models))
        val only = System.getenv("RICH_ONLY")?.split(',')
        for (dir in dirs) readDir(dir, a, only)
        models.close()
    }

    private fun readDir(dir: File, a: RichAnalyzer, only: List<String>?) {
        val log = StringBuilder()
        for (f in dir.listFiles()!!.filter { it.extension == "jpg" && (only == null || it.nameWithoutExtension in only) }.sorted()) {
            val name = f.nameWithoutExtension
            val typedFile = File(dir, "$name.typed.tsv")
            for (typed in listOf(false, true)) {
                if (System.getenv("RICH_MODE")?.let { it != (if (typed) "typed" else "image") } == true) continue
                val src = if (typed) typedFile else File(dir, "$name.words.tsv")
                if (typed && !src.exists()) continue
                val words = if (!src.exists()) emptyList() else src.readLines().filter { it.isNotBlank() }.map { l ->
                    val p = l.split('\t')
                    OcrWord(p[0], p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toInt())
                }
                val img = Imgcodecs.imread(f.path)
                a.lastTable = ""
                a.lastCheck = ""
                a.lastNumbers = ""
                val t = System.nanoTime()
                val page = a.read(img, words, typed && words.size >= 3, emptyList(), null, 1) // كما يفعل التطبيق: صفحة بلا نص تُقرأ من صورتها
                val ms = (System.nanoTime() - t) / 1_000_000
                log.append("$name typed=$typed $ms ms ${a.times} ${a.lastTable} ${if (a.lastCheck != "") "check=" + a.lastCheck else ""} ${if (a.lastNumbers != "") "numbers=" + a.lastNumbers else ""} links=${page.links.size}\n")
                File(dir, "$name.${if (typed) "typed" else "image"}.new.txt").writeText(RichText.buildAll(page))
                if (words.isNotEmpty()) File(dir, "$name.${if (typed) "typed" else "image"}.old.txt").writeText(TextLayout.buildText(words, words.indices.toList()))
                RichText.columnOrder(page, words)?.let { o -> File(dir, "$name.order.txt").writeText(o.joinToString(" ") { words[it].text }) }
                img.release()
            }
        }
        File(dir, "log.txt").writeText(log.toString())
    }
}
