package com.hamishnotes.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** تعديل الملخص بتعليمات، وتقسيم النقاط، والمقارنة بالمصادر: لا تضيع معلومة ولا تُضاف. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class StudyEditTest {
    private val sum = "# القلب\n- يضخ القلب الدم إلى الجسم\n- عدد الحجرات 4 حجرات\n- يقع في الصدر\n\n# الرئة\n- تبادل الغازات\n- عدد الفصوص 14 فصًا"
    private fun gen(answer: String) = StudyGen { _, _ -> answer }
    private fun edit(what: String, text: String = sum, answer: String = "") = runBlocking {
        StudyEdit.parse(what).fold(text) { t, o -> StudyEdit.apply(t, o, gen(answer)) }
    }

    @Test
    fun ordersAreUnderstood() {
        fun ops(t: String) = StudyEdit.parse(t).map { it.op }
        assertEquals(listOf(StudyEdit.Order(StudyEdit.Op.REPLACE, "الدم", "البلازما")), StudyEdit.parse("استبدل «الدم» بـ «البلازما»"))
        assertEquals(listOf(StudyEdit.Order(StudyEdit.Op.REPLACE, "heart", "lung")), StudyEdit.parse("replace heart with lung"))
        assertEquals(listOf(StudyEdit.Order(StudyEdit.Op.DELETE, "الصدر")), StudyEdit.parse("احذف النقاط التي فيها الصدر"))
        assertEquals(listOf(StudyEdit.Order(StudyEdit.Op.DELETE, "الرئة")), StudyEdit.parse("احذف قسم الرئة"))
        assertEquals(listOf(StudyEdit.Op.SHORTEN), ops("اختصر الملخص"))
        assertEquals(listOf(StudyEdit.Op.TABLE, StudyEdit.Op.TRANSLATE), ops("اجعله في جدول ثم ترجمه"))
        assertTrue(StudyEdit.parse("ما رأيك؟").isEmpty())
    }

    @Test
    fun deleteAndReplaceTouchOnlyWhatWasNamed() {
        assertEquals(sum.replace("\n- يقع في الصدر", ""), edit("احذف النقاط التي فيها الصدر"))
        assertEquals(sum.substringBefore("\n\n"), edit("احذف قسم الرئة"))
        // «4» وحدها، لا داخل «14»
        assertEquals(sum.replace("الحجرات 4", "الحجرات 5"), edit("استبدل 4 إلى 5"))
        assertEquals(sum, edit("احذف النقاط التي فيها الكلية"))
    }

    @Test
    fun shortenKeepsWordsAndNamedSectionOnly() {
        assertEquals(sum.replace("\n- يقع في الصدر", ""), edit("اختصر قسم القلب", answer = "- يضخ القلب الدم إلى الجسم\n- عدد الحجرات 4"))
        assertEquals(sum, edit("اختصر", answer = "كلام لا علاقة له بالنص"))
    }

    @Test
    fun keyedPointsBecomeATable() =
        assertEquals("# أ\nItem | Details\nIron | Fe\nGold | Au\nTin | Sn", edit("table", "# أ\n- Iron: Fe\n- Gold: Au\n- Tin: Sn"))

    private val long = "The heart pumps about 5 liters of blood every minute and it does not rest during sleep at any age of life"

    @Test
    fun splitLosesNothing() = runBlocking {
        val good = "- The heart pumps about 5 liters of blood every minute\n- It does not rest during sleep at any age of life"
        assertEquals(good.lines().map { it.removePrefix("- ") }, gen(good).split(long))
        for (bad in listOf(good.replace("5", "6"), good.replace("does not rest", "rests"), good.lines()[0], good.replace("of blood", ""), "$good\n- The kidney filters urea daily"))
            assertEquals(listOf(long), gen(bad).split(long))
    }

    @Test
    fun arabicPartsStandAlone() = runBlocking {
        val l = "يتكون نظام التشغيل من برامج تدير التطبيقات والأجهزة الموجودة على الجهاز، ويوفر واجهة تستخدم للتفاعل مع هذه الميزات كلها"
        val ok = "- يتكون نظام التشغيل من برامج تدير التطبيقات والأجهزة الموجودة على الجهاز\n- يوفر واجهة تستخدم للتفاعل مع هذه الميزات كلها"
        assertEquals(2, gen(ok).split(l).size)
        // جزء مكرر، وجزء هو بقية قائمة
        assertEquals(listOf(l), gen("$ok\n- يوفر واجهة تستخدم للتفاعل").split(l))
        assertEquals(listOf(l), gen("- يتكون نظام التشغيل من برامج تدير التطبيقات\n- والأجهزة الموجودة على الجهاز، ويوفر واجهة تستخدم للتفاعل مع هذه الميزات كلها").split(l))
    }

    @Test
    fun cutAnswersAndWrongWordsAreDropped() = runBlocking {
        fun gen(a: String) = StudyGen { q, _ -> if (q.startsWith("answer")) a.substringAfter('\n') else a }
        val u = listOf("المزارع يزرع مساحة صغيرة وينتج غذاء يكفيه هو وعائلته فقط")
        assertNull(gen("من يكفيه غذاء المزارع؟\nوعائلته فقط").card(u, 0))
        assertEquals("ماذا يزرع المزارع؟" to "مساحة صغيرة", gen("ماذا يزرع المزارع؟\nمساحة صغيرة،").card(u, 0))
        assertNull(gen("المزارعة").title(u[0]))
        assertEquals("غذاء المزارع", gen("غذاء المزارع").title(u[0]))
    }

    @Test
    fun aCardTheModelCannotAnswerIsDropped() = runBlocking {
        val u = listOf("The ferry was first run by David Martin in 1739.", "The old wooden bridge opened in 1806 and a new structure was erected in 1895.")
        fun g(reply: String) = StudyGen { q, _ -> if (q.startsWith("answer")) reply else "When was the old wooden bridge opened?\n1895" }
        assertNull(g("1806").card(u, 1))
        assertNull(g("none").card(u, 1))
        assertEquals("1895", g("in 1895").card(u, 1)?.second)
    }

    @Test
    fun explanationComesFromTheText() = runBlocking {
        val src = "Insulin lowers blood sugar. It is made in the pancreas. It is not a steroid."
        assertEquals(listOf("Insulin lowers blood sugar"), gen("- Insulin lowers blood sugar\n- Insulin was discovered in 1921\n- It is a steroid").points(src, 5))
    }

    private fun passage(t: String) = Passage(SourceDoc("Doc", "https://x", t, 0), t, 1.0)

    @Test
    fun onlyAClearConflictIsReported() = runBlocking {
        val p = "عدد حجرات القلب 5"
        val src = "يتكون القلب من ٤ حجرات"
        val ck = StudyCheck(TrustedSources { null }, gen("no"))
        val f = ck.check("", p) { _, _ -> listOf(passage(src)) }!!
        assertEquals("5" to "٤", f.old to f.new)
        assertEquals("- عدد حجرات القلب ٤\n- عمره 5", StudyCheck.apply("- عدد حجرات القلب 5\n- عمره 5", f))
        assertEquals(listOf(f), StudyCheck.fromJson(StudyCheck.toJson(listOf(f))))
        assertNull(ck.check("", p) { _, _ -> emptyList() })
        // مصدر يخالف وآخر يوافق: لا خطأ
        val both = StudyCheck(TrustedSources { null }, StudyGen { q, _ -> if ("agree" in q) "yes" else "no" })
        assertNull(both.check("", p) { _, _ -> listOf(passage(src), passage("agree 5")) })
        // رقمان محتملان: لا اقتراح
        assertEquals("" to "", StudyCheck.suggest("طوله 5", "طوله 3 وعرضه 4"))
    }
}
