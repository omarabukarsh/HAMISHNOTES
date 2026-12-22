package com.hamishnotes.app

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * «مراجعة ذكية» كاملة بالنموذج الحقيقي على نصوص حقيقية، للقياس والقراءة. لا تعمل إلا بمتغيرات البيئة:
 *  STUDY_MODEL ملف .litertlm، و STUDY_TEXTS مجلد نصوص (.txt، و«# » للعناوين)، و STUDY_OUT ملف الناتج.
 */
class StudyModelRealTest {
    @Test
    fun runOnTexts() {
        val model = System.getenv("STUDY_MODEL").orEmpty()
        assumeTrue(model.isNotEmpty())
        val out = StringBuilder()
        val t0 = System.nanoTime()
        val e = Engine(EngineConfig(modelPath = model, backend = Backend.CPU(System.getenv("STUDY_THREADS")?.toInt() ?: 4), maxNumTokens = 1024))
        e.initialize()
        out.append("load ${(System.nanoTime() - t0) / 1_000_000} ms\n")
        StudyModel(e).use { m ->
            File(System.getenv("STUDY_TEXTS")).listFiles()!!.sorted().forEach { f ->
                val sec = StudyGen.sections(f.readText().split(Regex("\\n\\s*\\n")).filter { it.isNotBlank() }.mapIndexed { i, p ->
                    if (p.startsWith("# ")) SHeading(p.removePrefix("# ").trim(), emptyList(), "$i") else SPara(p.trim(), emptyList(), emptyList(), "$i")
                })
                val t = System.nanoTime()
                val topics = StudyGen(m).run(sec) { _, _ -> }
                val words = sec.sumOf { s -> s.units.sumOf { StudyGen.words(it) } }
                out.append("\n######## ${f.name}: $words words, ${(System.nanoTime() - t) / 1_000_000} ms\n")
                topics.forEach { x ->
                    out.append("\n== ${x.title}\n")
                    x.points.forEach { out.append("  • $it\n") }
                    x.cards.forEach { out.append("  [${it.front}] → ${it.back}\n") }
                }
            }
        }
        File(System.getenv("STUDY_OUT")).writeText(out.toString())
    }
}
