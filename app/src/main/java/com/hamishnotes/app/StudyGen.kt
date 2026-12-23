package com.hamishnotes.app

/**
 * ما يعمله نموذج الدراسة المدرَّب: عنوان لنص بلا عنوان، وأهم جمل النص، وسؤال جوابه في جملة معيّنة.
 * النموذج يقترح والكود يتحقق: كل رقم وكل كلمة مهمة يجب أن تكون في النص، وإلا تُرك الاقتراح.
 * لا يعتمد على واجهات أندرويد، فيُختبر كما هو على الحاسوب.
 */
class StudyGen(private val ask: suspend (prompt: String, maxChars: Int) -> String) {

    /** عنوان قصير كلماته من النص، أو null. */
    suspend fun title(text: String): String? =
        ask(prompt("title", chunks(sentences(text)).firstOrNull()?.joinToString(" ") ?: return null), 120).lineSequence().first().trim().trimEnd('.', ':', '،')
            .takeIf { it.length >= 3 && words(it) <= 9 && exact(it, text) && numbersFrom(it, text) && !loose.containsMatchIn(it) }

    /** أرقام أهم الأسطر بترتيبها: النموذج يكتب النقاط المهمة، وكل نقطة تُعاد إلى السطر الذي أُخذت منه. */
    suspend fun important(lines: List<String>, max: Int): List<Int> {
        val hit = LinkedHashSet<Int>()
        var from = 0
        for (ch in groups(lines)) {
            for (ln in ask(prompt("points", ch.joinToString(" ")), 900).lineSequence()) {
                val p = ln.trim().removePrefix("- ")
                if (words(p) < 2) continue
                val k = ch.indices.maxByOrNull { overlap(p, ch[it]) } ?: continue
                if (overlap(p, ch[k]) >= 0.6) hit.add(from + k)
            }
            from += ch.size
        }
        return hit.take(max).sorted()
    }

    /**
     * بطاقة جوابها منسوخ من الجملة [at]، أو null إن لم تجتز الفحص.
     * [alone]: محاولة ثانية يُسأل فيها النموذج عن الجملة وحدها. سؤالها أضعف، ففحصها أشد.
     * للإنجليزية وحدها: في العربية كان نصف ما تنتجه خطأ.
     */
    suspend fun card(units: List<String>, at: Int, alone: Boolean = false): Pair<String, String>? {
        if (alone && isAr(units[at])) return null
        val ctx = units.subList((at - 2).coerceAtLeast(0), (at + 2).coerceAtMost(units.size)).joinToString(" ")
        val (q, a) = asked(if (alone) units[at] else ctx, units[at]) ?: return null
        val ok = sound(q, a, units[at], ctx) && answers(ctx, q, a, alone) && fitting(ctx, q, a) && (!alone || fitting(units[at], q, a))
        return if (ok) q to a else null
    }

    private suspend fun asked(ctx: String, unit: String): Pair<String, String>? {
        val r = ask(prompt("card", ctx) + "\n>> " + unit, 420).lines().map { it.trim() }.filter { it.isNotEmpty() }
        return if (r.size < 2) null else r[0] to r[1].trim().trimStart('-', '•', '*', ' ').trimEnd('.', '؛', '،', ',', ':', ' ')
    }

    private fun sound(q: String, a: String, unit: String, ctx: String): Boolean {
        val na = norm(a)
        return q.last() in "?؟" && words(q) >= 3 && na.isNotEmpty() && " $na " in " ${norm(unit)} " && na !in norm(q) &&
            asks(q, ctx) && numbersFrom(q, ctx) && words(q) <= 16 && !pointing.containsMatchIn(marks.replace(q, "")) && !owned(q) && !retells(q, a) && !otherUnit(q, a, unit) && !cut.containsMatchIn(a) && fits(q, a)
    }

    /** حكم صارم من نموذج منفصل: هل الجواب جواب هذا السؤال؟ تُترك البطاقة ما لم يقل نعم. */
    private suspend fun fitting(ctx: String, q: String, a: String): Boolean =
        ask(prompt("judge", ctx) + "\n>> " + q + "\n= " + a, 20).trim().lowercase() == "yes"

    /** يجيب النموذج عن السؤال من النص دون أن يرى الجواب: إن اختلف الجوابان فالسؤال ليس عن هذا الجواب. */
    private suspend fun answers(ctx: String, q: String, a: String, strict: Boolean): Boolean {
        val r = ask(prompt("answer", ctx) + "\n>> " + q, 300).lineSequence().first().trim()
        if (r.isEmpty() || r.lowercase() == "none") return false
        val x = norm(r).split(' ').toSet()
        val y = norm(a).split(' ').toSet()
        val same = x.count { it in y }
        // جواب أقصر أو أطول من الآخر («يناير» و«أواخر يناير سنة 1257») هو الجواب نفسه
        return digits(r).let { it.isEmpty() || digits(a).isEmpty() || it.any { n -> n in digits(a) } } && same > 0 && (same * 2 >= maxOf(x.size, y.size) || !strict && same == minOf(x.size, y.size))
    }

    /** يقسم نقطة طويلة إلى نقاط أقصر. لا تضيع كلمة مهمة ولا رقم ولا نفي، وإلا بقيت كما هي. */
    suspend fun split(line: String): List<String> {
        val src = line.trim().replace("**", "")
        // النص المشكول يبقى كما هو: النموذج يقرأه بلا تشكيل، فلا يُفقد تشكيله
        if (words(src) !in 16..70 || marks.containsMatchIn(src)) return listOf(line.trim())
        val parts = ask(prompt("split", src), src.length + 120).lines().map { tidy(it) }.filter { it.isNotEmpty() }
        val all = parts.joinToString(" ")
        val ok = parts.size in 2..5 && parts.all { words(it) >= 3 } && sameWords(all, src) && parts.withIndex().all { (i, x) -> i == 0 && isAr(x) || stands(x, src) } && digits(all) == digits(src) &&
            negative.findAll(all).count() == negative.findAll(src).count()
        return if (ok) parts else listOf(line.trim())
    }

    /** نقاط قصيرة من نص المصدر أو الصفحة: كل نقطة كلماتها وأرقامها منه. */
    suspend fun points(text: String, max: Int): List<String> {
        val out = ArrayList<String>()
        for (ch in chunks(sentences(text))) {
            val src = ch.joinToString(" ")
            for (l in ask(prompt("points", src), 900).lines()) {
                val p = tidy(l)
                if (words(p) < 3 || !numbersFrom(p, src) || !exact(p, src)) continue
                // النفي كما في الجملة التي أُخذت منها النقطة
                val from = ch.maxByOrNull { overlap(p, it) } ?: continue
                if (negation(p) != negation(from)) continue
                // نقطة تكاد تكون الجملة كلها: تؤخذ الجملة نفسها، فلا يتغير معناها بترتيب آخر
                val best = if (overlap(from, p) >= 0.6) tidy(from) else p
                if (out.none { overlap(best, it) > 0.8 }) out.add(best)
            }
            if (out.size >= max) break
        }
        return out.take(max)
    }

    /** هل يوافق المصدر النقطة؟ نعم، لا، أو null = لا يتحدث عنها. لا «نعم» إن كان في النقطة رقم لم يذكره المصدر. */
    suspend fun verdict(point: String, source: String): Boolean? =
        when (ask(prompt("check", source) + "\n>> " + point.replace("**", ""), 20).trim().lowercase()) {
            "yes" -> if (numbersFrom(point, source)) true else null
            "no" -> false
            else -> null
        }

    companion object {
        private const val CHUNK = 110

        private val defAr = Regex("^((?:[^\\s،,:؛.«»()]+\\s+){0,4}?[^\\s،,:؛.«»()]+)\\s+(هو|هي)\\s+(.+)$")
        private val defEn = Regex("^((?:(?:The|A|An)\\s+)?(?:[^\\s,:;.()]+\\s+){0,3}[^\\s,:;.()]+)\\s+(is|are)\\s+((?:an?|the|one of|any|form of|type of)\\s.+)$")
        /** ما لا يصلح اسمًا يُسأل عنه: ضمير أو إشارة أو أداة أو جملة. */
        private val vague = Regex("(?i)^(?:it|its|this|that|these|those|they|there|he|she|we|you|here|such|both|all|some|many|most|one|each|other|another|what|which|if|when|while|although|however|in|on|at|for|from|with|by|as|but|and|or|because|since|to|sometimes|often|usually|generally|today|now|also|then|thus|therefore)\\b|\\b(?:who|which|that|not|if|when|because|but|there)\\b|^[وف]?(?:هذا|هذه|ذلك|تلك|هؤلاء|كل|بعض|أحد|إحدى|أهم|أما|إذا|إن|أن|كما|ولكن|لكن|بل|ثم|حيث|هناك|من|في|على|إلى|عن|مع|بعد|قبل|عند|كان|كانت|قال|وقال|يعتبر|تعتبر|ليس|لا|لم|لن|قد|الذي|التي|ما|هو|هي|هم)(?!\\p{L})|(?<!\\p{L})(?:الذي|اللي|التي|ليس|ليست|لا|لم|كان|كانت|بأن|أن)(?!\\p{L})")

        /** «س هو ص» ← «ما هو س؟» وجوابه ص، بكلمات النقطة نفسها. */
        fun definition(line: String, src: String = ""): Pair<String, String>? {
            val t = line.trim().replace("**", "").trimEnd('.', '؛', ' ')
            val ar = defAr.find(t)
            val m = ar ?: defEn.find(t) ?: return null
            val (x, be, rest) = m.destructured
            if (vague.containsMatchIn(marks.replace(x, "")) || x.split(' ').any { w -> w.none { it.isLetterOrDigit() } } || Regex("^(?:أيضا|كذلك|الان|حاليا|من)(?!\\p{L})").containsMatchIn(norm(rest)) || Regex("(?<!\\p{L})[أا]يض").containsMatchIn(marks.replace(a0(rest), "")) || x.none { it.isLetter() } || twice(x) || Regex("^[\\u0621-\\u064A]{3,}(?:ها|هم)$").containsMatchIn(marks.replace(x, "")) || x.first() == 'و' && ar != null && !x.startsWith("ور") ) return null
            // الجواب ينتهي عند أول فاصلة بعد أربع كلمات، إلا أن تكون فاصلة في قائمة
            var a = rest
            Regex("[،؛;,](?=\\s)").findAll(rest).firstOrNull { !Regex("^[,،](?:[^,،]{1,40}[,،])*?[^,،]{0,40}[,،]?\\s+(?:and|or)\\s").containsMatchIn(rest.substring(it.range.first)) && words(rest.substring(0, it.range.first)) >= 4 && rest.substring(0, it.range.first).let { p -> p.count { c -> c == '(' } == p.count { c -> c == ')' } } }?.let { a = rest.substring(0, it.range.first) }
            if (words(a) !in 2..25 || a.length > 180 || norm(x) in norm(a)) return null
            val name = if (ar == null) x.replace(Regex("^(The|A|An)\\s")) { it.value.lowercase() }.let { n -> n.replaceFirstChar { it.lowercase() }.takeIf { " $it " in " $src " } ?: n } else x
            return (if (ar == null) "What ${be.lowercase()} $name?" else "ما $be $name؟") to a.trim()
        }

        /** عنوان التصق بأول الجملة («Tobacco use Using tobacco»): الكلمة نفسها مرتان، فليس اسمًا. */
        private fun twice(x: String) = content(x).let { w -> w.toSet().size < w.size }

        private fun a0(rest: String) = rest.split(' ').take(4).joinToString(" ")

        private val gapNum = Regex("(?<![\\p{L}\\p{N}.,/:–-])\\p{Nd}+(?:[.,٫]\\p{Nd}+)*\\s?%?(?![\\p{L}\\p{N}/:–-]|[.,]\\p{Nd})")

        /** «أكمل الفراغ»: النقطة نفسها ورقمها محذوف. لنقطة تقوم وحدها وفيها رقم أو رقمان. */
        fun gap(line: String): Pair<String, String>? {
            val t = line.trim().replace("**", "").trimEnd('.', '؛', ' ')
            if (words(t) !in 5..28 || t.first() in "([«" || vague.find(t)?.range?.first == 0) return null
            val all = gapNum.findAll(t).toList()
            // «October 14, 1806»: السنة أهم من اليوم
            val m = all.firstOrNull { it.value.trim().length == 4 && all.size == 2 && t.substring(all[0].range.last + 1, all[1].range.first).trim() == "," && it == all[1] } ?: all.firstOrNull() ?: return null
            // قبل الرقم كلمات تدل عليه، ولا يظهر الرقم نفسه في مكان آخر من السؤال
            if (all.size > 2 || words(t.substring(0, m.range.first)) < 2 || all.any { it != m && it.value.trim() == m.value.trim() }) return null
            // رقم هو جزء من اسم يُعرَّف («نايل سات 452 هو…»)
            if (Regex("^\\s*(?:هو|هي)\\s").containsMatchIn(t.substring(m.range.last + 1))) return null
            val q = t.substring(0, m.range.first) + "_____ " + t.substring(m.range.last + 1).trimStart()
            return ((if (t.any { it in '\u0621'..'\u064A' }) "أكمل: " else "Complete: ") + q.trim()) to m.value.trim()
        }

        /** الصيغة نفسها التي دُرّب عليها النموذج: لا تُغيَّر وحدها. */
        fun prompt(task: String, text: String) = "$task\n" + marks.replace(text, "")

        fun words(s: String) = s.split(' ', '\n').count { it.isNotEmpty() }

        private val marks = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
        private val nonWord = Regex("[^\\p{L}\\p{N}_]+")
        fun norm(s: String): String = marks.replace(s.lowercase(), "").map {
            when (it) { 'أ', 'إ', 'آ', 'ٱ' -> 'ا'; 'ى' -> 'ي'; 'ة' -> 'ه'; else -> it }
        }.joinToString("").replace(nonWord, " ").trim()

        private val common = norm(
            "في من على إلى عن مع أن إن هو هي هذا هذه التي الذي ما كان كانت و أو ثم لا لم قد كل بين بعد قبل عند " +
                "the a an of in on to and or for is are was were by with as at from that this it its be what who when where which how"
        ).split(' ').toSet()
        private val prefixes = listOf("وال", "بال", "كال", "فال", "ال", "لل")

        private fun content(s: String): List<String> = norm(s).split(' ').filter { it.length > 1 && it !in common }.map { w ->
            prefixes.firstOrNull { w.startsWith(it) && w.length - it.length >= 3 }?.let { w.substring(it.length) } ?: w
        }

        /** كلمات السؤال نفسه («كم مدة»، «how long does»): ليست معلومة، فلا يُطلب وجودها في النص. */
        private val asking = norm(
            "كم متى أين كيف لماذا ماذا ما من أي هل بم بماذا اسم عدد مدة نوع سبب معنى تعريف المقصود يسمى تسمى هما هم " +
                "how what when where why who whom whose which do does did done can could should would will has have had long many much often far old name kind type main called happen happens mean there"
        ).split(' ').toSet()

        /** السؤال عمّا في النص: كلماته المهمة منه (بصيغتها أو بجذع قريب). */
        fun asks(q: String, src: String): Boolean {
            val w = content(q).filter { it !in asking }
            if (w.isEmpty()) return false
            val b = content(src)
            return w.count { x -> b.any { it == x || x.length >= 4 && it.length >= 4 && it.take(4) == x.take(4) } } >= w.size * 0.7
        }

        /** نسبة الكلمات المهمة في الناتج الموجودة في النص (بصيغتها أو بجذع قريب). */
        fun ground(out: String, src: String): Double {
            val a = content(out)
            if (a.isEmpty()) return 0.0
            val b = content(src).toSet()
            val stems = b.filter { it.length >= 4 }.map { it.take(4) }.toSet()
            return a.count { it in b || it.length >= 5 && it.take(4) in stems }.toDouble() / a.size
        }

        /** كل كلمة مهمة في الناتج موجودة بصيغتها في النص (تُقبل «ال» وواو العطف). */
        fun exact(out: String, src: String): Boolean {
            fun forms(w: String) = if (w.length > 3 && w[0] == 'و') listOf(w, w.substring(1).removePrefix("ال")) else listOf(w)
            val b = content(src).flatMap { forms(it) }.toSet()
            val a = content(out)
            return a.isNotEmpty() && a.all { w -> forms(w).any { it in b } }
        }

        /** الكلمات نفسها بعددها في النصين، ولا يُقبل إلا سقوط واو العطف وزيادة كلمة واحدة (فاعل الجملة الثانية). */
        private fun sameWords(a: String, b: String): Boolean {
            fun all(s: String) = norm(s).split(' ').filter { it.isNotEmpty() }.map { if (it.length > 3 && it[0] == 'و') it.substring(1) else it }.filter { it !in common && it != "و" }.groupingBy { it }.eachCount()
            val x = all(a)
            val y = all(b)
            return y.all { (w, n) -> (x[w] ?: 0) >= n } && x.entries.sumOf { (w, n) -> (n - (y[w] ?: 0)).coerceAtLeast(0) } <= 1
        }

        private val verb = Regex("^[وف]?(?:هو|هي|هم|هما|هناك|كان|كانت|يكون|تكون|قد|لم|لا|لن|ليس|ليست|له|لها|لهم|أما|اما|منها|منه|لكن|(?:ي|ت)[\\u0621-\\u064A]{2,})(?:\\s|$)")
        private val noun = Regex("^[وف]?ت[\\u0621-\\u064A]{2}ي[\\u0621-\\u064A](?:\\s|$)")

        /** الجزء جملة تقوم وحدها، لا بقية قائمة أو صفة («والإخراج مثل…»). للعربية: يبدأ بضمير أو أداة أو فعل. */
        private fun stands(p: String, src: String): Boolean {
            val t = marks.replace(p, "")
            if (!isAr(t)) {
                val v = finite.find(t) ?: return false
                val before = t.substring(0, v.range.first)
                return !starts.containsMatchIn(t) && !loose.containsMatchIn(before.ifBlank { "x" }.takeIf { ',' !in it } ?: "x") && words(before) in 1..9 && !relative.containsMatchIn(before) &&
                    pronoun.findAll(t).all { m -> Regex("(?i)\\b(?:${if (m.value.lowercase() == "he") "he|his|him" else "she|her"})\\b").containsMatchIn(src) }
            }
            return verb.containsMatchIn(t) && !noun.containsMatchIn(t)
        }

        /** سؤال يشير إلى ما قبله («هذا الأمر»): لا يُفهم وحده. */
        private val pointing = Regex("(?i)\\b(?:this|these|those)\\b|(?<!\\p{L})[بلوف]?(?:هذا|هذه|ذلك|تلك|هؤلاء|اللي)(?!\\p{L})")

        /** «ما أهم إسهاماته؟»: ضمير لا يُعرف صاحبه من السؤال. */
        private fun owned(q: String): Boolean {
            val w = marks.replace(q, "").trimEnd('؟', '?', ' ').split(' ')
            return isAr(q) && content(q).count { it !in asking } <= 2 && w.last().let { it.length >= 5 && Regex("(?:[^ا]ه|ها|هم)$").containsMatchIn(it) }
        }

        /** الجواب يعيد كلام السؤال كله قبل أن يجيب. */
        private fun retells(q: String, a: String): Boolean {
            val w = content(q).filter { it !in asking }.toSet()
            return content(q).filter { it !in asking }.size > 1 && content(a).toSet().containsAll(w)
        }

        /** «كم عدد المباريات؟ 140» والنص «140 شهرًا»: الرقم يعدّ شيئًا آخر. */
        private fun otherUnit(q: String, a: String, unit: String): Boolean {
            if (!Regex("(?i)^(?:how many|كم عدد)(?!\\p{L})").containsMatchIn(q) || a.any { it.isLetter() }) return false
            val next = marks.replace(unit.substringAfter(a, ""), "").trim().substringBefore(' ')
            return Regex("(?i)^(?:days?|weeks?|months?|years?|hours?|minutes?|يوم|أيام|أسبوع|شهر|أشهر|سنة|سنوات|عام|أعوام|ساعة|ساعات|دقيقة|دقائق)").find(next)?.let { it.value !in marks.replace(q, "") } == true
        }

        /** جواب مقطوع من وسط الجملة: يبدأ بواو العطف أو بحرف جر متصل. */
        private val cut = Regex("^و(?:ال)?[\\u0621-\\u064A]{2,}(?:ه|ها|هم)(?:\\s|$)|^ب[\\u0621-\\u064A]{3,}ها(?:\\s|$)|^وال|^(?:بطريقة|بشكل|بحيث|مما|الذي|التي)(?:\\s|$)|\\sو[تي][\\u0621-\\u064A]{3,}$")

        private val whenQ = Regex("(?i)^(?:when|in what year|what year|in which year)\\b|^(?:متى|في أي عام|في أي سنة)(?!\\p{L})")
        private val countQ = Regex("(?i)^(?:how (?:many|much|old|long|far|tall)|what percentage)\\b|^كم(?!\\p{L})")
        private val time = Regex("(?i)\\p{Nd}|centur|january|february|march|april|may|june|july|august|september|october|november|december|\\b(?:day|week|month|year|hour|minute)s?\\b|قرن|يناير|فبراير|مارس|أبريل|مايو|يونيو|يوليو|أغسطس|سبتمبر|أكتوبر|نوفمبر|ديسمبر|يوم|أيام|أسبوع|شهر|أشهر|سنة|سنوات|عام|ساعة|ساعات|دقيقة|دقائق")
        private val amount = Regex("(?i)\\p{Nd}|\\b(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|half|dozen|hundred|thousand|million|once|twice)\\b|واحد|اثن|ثلاث|أربع|خمس|ست|سبع|ثمان|تسع|عشر|مائة|مئة|ألف|مليون|نصف|ربع|ثلث")
        private val loose = Regex("(?i)^(?:in|on|at|by|of|to|for|from|with|that|which|using|and|or|but|as|despite)\\s")
        private val whereHow = Regex("(?i)^(?:where|how|why|in|on|at|by|for|from|with|to)\\b")

        private val verbal = Regex("^(?:قد|ي(?!ناير|وليو|ونيو|سار|مين|هود|ورانيوم|رقة|رقات|ابان|ونان)[\\u0621-\\u064A]{3,}|ت(?:قع|طلق|تكون|ستخدم|عتبر|حدث|عد|وجد|شمل|ؤدي|عمل|قوم|حتوي))\\s")

        /** نوع الجواب يناسب نوع السؤال: زمن لـ«متى»، ومقدار لـ«كم»، ولا يبدأ جواب «ما» بحرف جر. */
        fun fits(q: String, a: String): Boolean = when {
            // «ما هو س؟» جوابه اسم لا فعل («يستخدم…»)
            Regex("^ما (?:هو|هي) ").containsMatchIn(q) && verbal.containsMatchIn(marks.replace(a, "")) -> false
            // جواب مأخوذ كله من السؤال، أو يعود على كلام قبله («مجموعة أيضًا»)
            content(a).let { w -> w.isNotEmpty() && w.all { x -> content(q).any { it == x || minOf(x.length, it.length) >= 4 && (x.startsWith(it) || it.startsWith(x)) } } } -> false
            Regex("(?<!\\p{L})[أا]يضا").containsMatchIn(marks.replace(a0(a), "")) -> false
            whenQ.containsMatchIn(q) -> time.containsMatchIn(a) && words(a) <= 10
            countQ.containsMatchIn(q) -> amount.containsMatchIn(a) || time.containsMatchIn(a)
            else -> !loose.containsMatchIn(a) || whereHow.containsMatchIn(q)
        }

        fun isAr(s: String) = s.any { it in '\u0621'..'\u064A' }

        /** الجملة الإنجليزية تقوم وحدها إن كان لها فاعل ثم فعل مصرّف قريب منه، ولا تبدأ برابط. */
        private val finite = Regex("(?i)\\b(?:is|are|was|were|has|have|had|can|could|will|would|may|might|must|should|do|does|did|became|began|made|led|held|took|gave|wrote|pumps|carries|causes?|includes?|contains?|provides?|uses|makes?|helps?|allows?|produces?|requires?|occurs?|depends?|develops?|leads?|increases?|decreases?|reduces?|affects?|treats?|consists?|lies|lives?|grows?|gives?|takes?|becomes?|remains?|moves?|protects?|controls|connects?|[a-z]{3,}ed)\\b")
        private val starts = Regex("(?i)^(?:such as|as well|for example|or|and|but|because|since|despite|following|parallel|including|like|which|who|that|when|while|although|though|if|where|whereas)\\b")
        private val relative = Regex("(?i)\\b(?:who|which|that|when|where)\\b")
        private val pronoun = Regex("(?i)\\b(?:he|she)\\b")

        private fun overlap(a: String, b: String): Double {
            val x = content(a).toSet()
            return if (x.isEmpty()) 0.0 else x.intersect(content(b).toSet()).size.toDouble() / x.size
        }

        private val num = Regex("\\p{Nd}+")
        private fun digits(s: String) = num.findAll(s).map { m -> m.value.map { Character.digit(it, 10) }.joinToString("") }.toSet()
        fun numbersFrom(out: String, src: String) = digits(src).containsAll(digits(out))

        private val negative = Regex("(?i)\\b(not|no|never|without|cannot|\\w+n't)\\b|(?<!\\p{L})(لا|ليس|ليست|لم|لن|غير|بدون|دون)(?!\\p{L})")
        fun negation(s: String) = negative.containsMatchIn(s)

        private fun tidy(s: String) = s.trim().trimStart('-', '•', '*', ' ').trimEnd('.', '؛', ' ')

        private val end = Regex("[.!?؟…]+[\"”»)]*(?=\\s|$)|\\n+|(?<=[\\u0621-\\u064A\"»)])\\.(?=[\\u0621-\\u064A])")
        private val abbr = Regex("(?:\\b(?:e\\.g|i\\.e|Dr|Mr|Mrs|Ms|St|vs|etc|Fig|No|U\\.S|Inc|al|approx)|\\b[A-Za-z]|(?<!\\p{L})[\\u0621-\\u064A]|\\d)$")

        /** جمل النص، دون القطع عند الاختصارات والأرقام. */
        fun sentences(t: String): List<String> {
            val out = ArrayList<String>()
            var st = 0
            for (m in end.findAll(t)) {
                val stop = m.range.last + 1
                if (m.value[0] == '.' && stop < t.length && t[stop] != '\n' && abbr.containsMatchIn(t.substring(st, m.range.first))) {
                    val year = t[m.range.first - 1].isDigit() && t.substring(stop).trimStart().firstOrNull()?.isLetter() == true
                    if (!year) continue
                }
                t.substring(st, stop).trim().let { if (it.isNotEmpty()) out.add(it) }
                st = stop
            }
            if (st < t.length) t.substring(st).trim().let { if (it.isNotEmpty()) out.add(it) }
            return out
        }

        /** أجزاء بحجم مناسب للنموذج، والجملة الطويلة جدًا تُقطع عند فاصلة. */
        fun chunks(units: List<String>): List<List<String>> {
            val out = ArrayList<List<String>>()
            var cur = ArrayList<String>()
            var n = 0
            for (u in units.flatMap { split(it) }) {
                val w = words(u)
                if (cur.isNotEmpty() && n + w > CHUNK) { out.add(cur); cur = ArrayList(); n = 0 }
                cur.add(u)
                n += w
            }
            if (cur.isNotEmpty()) out.add(cur)
            return out
        }

        private fun split(u: String): List<String> {
            if (words(u) <= CHUNK) return listOf(u)
            val ws = u.split(' ', '\n').filter { it.isNotEmpty() }
            val out = ArrayList<String>()
            var i = 0
            while (i < ws.size) {
                var j = (i + CHUNK).coerceAtMost(ws.size)
                if (j < ws.size) (j - 1 downTo i + CHUNK / 2).firstOrNull { ws[it].last() in ",،;؛:" }?.let { j = it + 1 }
                out.add(ws.subList(i, j).joinToString(" "))
                i = j
            }
            return out
        }

        /** مجموعات أسطر كاملة بحجم الجزء (السطر لا يُقطع، فتبقى أرقامه). */
        private fun groups(lines: List<String>): List<List<String>> {
            val out = ArrayList<List<String>>()
            var cur = ArrayList<String>()
            var n = 0
            for (l in lines) {
                val w = words(l)
                if (cur.isNotEmpty() && n + w > CHUNK) { out.add(cur); cur = ArrayList(); n = 0 }
                cur.add(l)
                n += w
            }
            if (cur.isNotEmpty()) out.add(cur)
            return out
        }
    }
}
