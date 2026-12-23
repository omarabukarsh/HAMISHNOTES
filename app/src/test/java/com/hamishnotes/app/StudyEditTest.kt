package com.hamishnotes.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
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
        fun gen(a: String) = StudyGen { q, _ -> if (q.startsWith("judge")) "yes" else if (q.startsWith("answer")) a.substringAfter('\n') else a }
        val u = listOf("المزارع يزرع مساحة صغيرة وينتج غذاء يكفيه هو وعائلته فقط")
        assertNull(gen("من يكفيه غذاء المزارع؟\nوعائلته فقط").card(u, 0))
        assertEquals("ماذا يزرع المزارع؟" to "مساحة صغيرة", gen("ماذا يزرع المزارع؟\nمساحة صغيرة،").card(u, 0))
        assertNull(gen("المزارعة").title(u[0]))
        assertEquals("غذاء المزارع", gen("غذاء المزارع").title(u[0]))
    }

    @Test
    fun aCardTheModelCannotAnswerIsDropped() = runBlocking {
        val u = listOf("The ferry was first run by David Martin in 1739.", "The old wooden bridge opened in 1806 and a new structure was erected in 1895.")
        fun g(reply: String) = StudyGen { q, _ -> if (q.startsWith("judge")) "yes" else if (q.startsWith("answer")) reply else "When was the old wooden bridge opened?\n1895" }
        assertNull(g("1806").card(u, 1))
        assertNull(g("none").card(u, 1))
        assertEquals("1895", g("in 1895").card(u, 1)?.second)
    }

    @Test
    fun aCardIsKeptOnlyIfJudgedRight() = runBlocking {
        val u = listOf("The ferry was first run by David Martin in 1739.", "The old wooden bridge opened in 1806 and a new structure was erected in 1895.")
        fun g(verdict: String) = StudyGen { q, _ -> if (q.startsWith("judge")) verdict.also { assertTrue(q.endsWith("\n>> When was the old wooden bridge opened?\n= 1895")) } else if (q.startsWith("answer")) "1895" else "When was the old wooden bridge opened?\n1895" }
        assertNull(g("no").card(u, 1))
        assertNull(g("").card(u, 1))
        assertEquals("1895", g("yes").card(u, 1)?.second)
    }

    @Test
    fun definitionsAndNumbersMakeCardsWithoutTheModel() {
        assertEquals("ما هو القلب؟" to "عضلة تضخ الدم إلى الجسم", StudyGen.definition("القلب هو عضلة تضخ الدم إلى الجسم، ويقع في الصدر"))
        assertEquals("What is oral poetry?" to "a form of poetry composed without writing", StudyGen.definition("Oral poetry is a form of poetry composed without writing.")?.let { it.first.replace("Oral", "oral") to it.second })
        for (x in listOf("هذا هو السبب الرئيسي للمرض", "ومن أعراضه هو ارتفاع الحرارة الشديد", "It is a common disease in children", "The drug is given orally", "Sometimes there is a problem with the fertilized egg", "Tobacco use Using tobacco is the most common cause of oral cavity cancer", "الجهاز الذي يضخ الدم هو القلب وحده")) assertNull(x, StudyGen.definition(x))
        assertEquals("أكمل: يبلغ قطر المريخ حوالي _____ كم" to "6792", StudyGen.gap("يبلغ قطر المريخ حوالي 6792 كم."))
        assertEquals("Complete: The original bridge opened in _____ after two years" to "1806", StudyGen.gap("The original bridge opened in 1806 after two years"))
        for (x in listOf("يقع القلب في الصدر", "It lasted for 10 days in most people", "Values 1, 2, 3 and 4 were used here", "الفيتامين B12 مهم لصحة الدم والأعصاب")) assertNull(x, StudyGen.gap(x))
    }

    @Test
    fun rulesKeepListsYearsAndWholeSentences() = runBlocking {
        assertEquals("What is thermal physics?" to "the combined study of thermodynamics, statistical mechanics, and kinetic theory", StudyGen.definition("Thermal physics is the combined study of thermodynamics, statistical mechanics, and kinetic theory.", "In thermal physics heat matters"))
        assertNull(StudyGen.definition("كل زمرة هي أيضًا مجموعة، لذلك تمثل كائنًا"))
        assertEquals("ما هو التاريخ؟" to "دراسة الماضي كما هو موصوف في الوثائق المكتوبة", StudyGen.definition("التاريخ هو دراسة الماضي كما هو موصوف في الوثائق المكتوبة."))
        assertEquals("1806", StudyGen.gap("The original wooden bridge opened on October 14, 1806")?.second)
        val line = "It is maintained by the Delaware River Joint Toll Bridge Commission, despite not being a toll bridge in the area"
        assertEquals(listOf(line), StudyGen { _, _ -> "- It is maintained by the Delaware River Joint Toll Bridge Commission\n- Despite not being a toll bridge in the area" }.split(line))
        val two = "The old bridge could not carry the heavy trolley cars, and a new structure was erected near the river in 1895"
        assertEquals(2, StudyGen { _, _ -> "- The old bridge could not carry the heavy trolley cars\n- A new structure was erected near the river in 1895" }.split(two).size)
        val s = "Oral poetry differs from oral literature in most cases"
        assertEquals(listOf(s), StudyGen { _, _ -> "- Oral literature differs from oral poetry" }.points("$s.", 5))
    }

    @Test
    fun answerTypeFitsTheQuestion() {
        assertTrue(StudyGen.fits("متى فُتح الجدار؟", "9 نوفمبر 1989") && StudyGen.fits("How long is the course?", "ten days") && StudyGen.fits("Where is it found?", "in the liver"))
        assertTrue(!(StudyGen.fits("متى فُتح الجدار؟", "برلين") || StudyGen.fits("How many types are there?", "the liver") || StudyGen.fits("What is the value of a good?", "in economics") ||
            StudyGen.fits("ما هو المزارع العيشي الذي يزرع الأرض؟", "المزارع العيشية") || StudyGen.fits("ما هي الزمرة؟", "مجموعة أيضًا، لذلك تمثل كائنًا")))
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

    /** النموذج الثاني يُركَّب من المشترك ومن أجزائه، بايتًا بايتًا. */
    @Test fun theSecondModelIsRebuiltFromTheSharedParts() {
        val r = java.util.Random(7)
        val base = ByteArray(3_000_000).also { r.nextBytes(it) }
        val full = ByteArray(3_100_000).also { r.nextBytes(it) }
        val shared = listOf(0L, 4096L, 10_000L, 2_500_000L)
        val own = java.io.ByteArrayOutputStream()
        var at = 0
        for ((s, n) in shared.chunked(2).map { it[0].toInt() to it[1].toInt() }) { base.copyInto(full, s, s, s + n); own.write(full, at, s - at); at = s + n }
        own.write(full, at, full.size - at)
        val out = java.io.ByteArrayOutputStream()
        Ai.join(own.toByteArray().inputStream(), base.inputStream(), shared, out)
        assertArrayEquals(full, out.toByteArray())
    }

    /** نموذج يكتب [first] من السياق و[alone] من الجملة وحدها، ويوافق على كل شيء. */
    private fun writer(unit: String, first: String, alone: String, answer: String? = null) = StudyGen { q, _ ->
        val task = q.substringBefore('\n')
        when (task) {
            "judge" -> "yes"
            "answer" -> answer ?: listOf(first, alone).first { it.substringBefore('\n') == q.substringAfterLast(">> ") }.substringAfter('\n')
            else -> if (q == StudyGen.prompt("card", unit) + "\n>> " + unit) alone else first
        }
    }

    @Test fun aSecondQuestionIsTriedForEnglishOnly() = runBlocking {
        val u = listOf("The ferry was first run by David Martin.", "Timothy Palmer designed the original wooden bridge.")
        val g = writer(u[1], "Who designed this?\nTimothy Palmer", "Who designed the original wooden bridge?\nTimothy Palmer")
        assertNull(g.card(u, 1))
        assertEquals("Timothy Palmer", g.card(u, 1, alone = true)?.second)
        assertEquals(listOf("Who designed the original wooden bridge?" to "Timothy Palmer"), AiOrganizer.cardsFrom("# Bridge\n- ${u[1]}", ask = { q, _ ->
            when { q.startsWith("judge") -> "yes"; q.startsWith("answer") -> "Timothy Palmer"; q.startsWith("card\n${u[1]}") -> "Who designed the original wooden bridge?\nTimothy Palmer"; else -> "" } }))
        val ar = listOf("تحرك الجيش في الصباح.", "صمم المهندس سنان الجسر القديم.")
        assertNull(writer(ar[1], "", "من صمم الجسر القديم؟\nالمهندس سنان").card(ar, 1, alone = true))
    }

    @Test fun aShorterMatchingAnswerIsTheSameAnswer() = runBlocking {
        val u = listOf("تحرك هولاكو بالجيش في أواخر شهر يناير سنة 1257 نحو بغداد.")
        val c = "متى تحرك هولاكو بالجيش؟\nأواخر شهر يناير سنة 1257"
        assertEquals("أواخر شهر يناير سنة 1257", writer("", c, "", "يناير").card(u, 0)?.second)
        assertNull(writer("", c, "", "بغداد").card(u, 0))
    }

    @Test fun questionsThatDoNotStandAloneAreDropped() = runBlocking {
        suspend fun card(unit: String, q: String, a: String) = writer("", "$q\n$a", "").card(listOf(unit), 0)
        assertNull(card("الهدف من هذا الأمر قمع الجريمة في المدينة", "ما الهدف من هذا الأمر؟", "قمع الجريمة"))
        assertNull(card("أهم إسهاماته نظرية الإلكترون والنسبية", "ما هي أهم إسهاماته؟", "نظرية الإلكترون"))
        assertNull(card("استمر عصر بطولات لويس 140 شهرا وخاض فيها المباريات", "كم عدد المباريات في عصر بطولات لويس؟", "140"))
        assertNull(card("The risk of oral cancer increases with alcohol use", "What is the risk of oral cancer?", "The risk of oral cancer increases with alcohol"))
        assertNull(StudyGen.definition("أشهرها هي تعامد المسطرة مع الفرجار"))
        assertNull(StudyGen.definition("نايل سات هو الآن في نطاق جامعة الكويت"))
        assertNull(StudyGen.gap("القمر نايل سات 452 هو قمر صناعي مصري"))
    }

    @Test fun aColonInsideBracketsOrBeforeSpeechIsNotATerm() {
        for (x in listOf("دييغو فورلان (بالإسبانية: Diego Forlan) لاعب كرة قدم من الأوروغواي", "يقول ياني: ، ويضيف كلاما آخر")) assertTrue(x, AiStructure.keyedCards(listOf("- $x"), "عنوان").isEmpty())
        assertEquals("ضربات القلب في الدقيقة", AiStructure.keyedCards(listOf("- النبض: ضربات القلب في الدقيقة"), null).single().second)
    }
}
