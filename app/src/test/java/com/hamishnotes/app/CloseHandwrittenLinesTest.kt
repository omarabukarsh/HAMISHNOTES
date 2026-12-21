package com.hamishnotes.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** أسطر متقاربة بخط اليد: كل سطر وحده، والهايلايتر يظلّل السطر الذي مرّ عليه بارتفاعه فقط. */
class CloseHandwrittenLinesTest {

    private fun box(l: Float, t: Float, r: Float, b: Float, cy: Float): Ink {
        // نقاط على طرفي الحدود، وبقيتها عند متوسط ارتفاع الخط
        val mid = (cy * 8 - t - b) / 6f
        val pts = listOf(Pt(l, t, .5f)) + (1..6).map { Pt(l + (r - l) * it / 7f, mid.coerceIn(t, b), .5f) } + Pt(r, b, .5f)
        return Ink(pts, Color.Black, 0.002f, Tool.FOUNTAIN)
    }

    /** صفحة حقيقية مقيسة بالبكسل (عرضها 2000): يسار، أعلى، يمين، أسفل، متوسط الارتفاع، اللون. */
    private val page: List<Pair<Ink, String>> = (
        """
            1142 468 1159 485 477.7 red, 1185 480 1200 491 485.9 red, 1601 476 1609 500 488.6 red, 1584 481 1594 501 491.2 red, 1226 472 1248 520 494.0 red,
            1462 473 1486 519 496.9 red, 1360 479 1364 515 497.2 red, 340 493 354 503 498.9 blue, 1307 474 1326 521 499.0 red, 876 471 909 523 499.7 blue,
            517 479 547 531 500.5 blue, 918 490 936 518 500.8 blue, 1333 489 1350 521 502.3 red, 1203 489 1224 518 502.4 red, 1368 489 1390 518 502.5 red,
            939 478 966 521 503.3 blue, 571 485 578 521 504.5 blue, 321 488 329 520 505.2 blue, 356 481 416 521 506.7 blue, 971 495 1018 520 506.9 blue,
            1188 499 1192 515 507.3 red, 696 492 706 525 508.5 blue, 712 496 733 524 508.5 blue, 1535 494 1576 537 510.4 red, 1249 493 1304 525 510.4 red,
            166 493 190 532 512.3 blue, 296 500 313 529 514.0 blue, 549 497 566 530 514.1 blue, 615 500 632 527 515.4 blue, 266 503 286 532 515.9 blue,
            195 504 216 530 518.0 blue, 736 503 756 530 518.4 blue, 1495 492 1524 545 521.0 red, 640 495 687 549 521.3 blue, 218 502 263 563 527.5 blue,
            578 498 609 552 528.4 blue, 1024 492 1055 577 533.1 blue, 722 660 732 671 665.4 green, 137 655 163 679 667.3 red, 220 645 248 691 668.7 green,
            1190 645 1236 689 670.0 green, 264 646 288 689 671.6 green, 252 663 265 687 672.2 green, 538 656 545 689 672.5 green, 1155 663 1166 688 673.8 green,
            867 664 882 691 674.7 green, 625 646 662 696 676.6 green, 832 656 857 698 676.7 green, 1096 661 1148 691 677.0 green, 410 665 422 693 677.1 green,
            1009 652 1039 695 677.6 green, 571 667 577 688 677.7 green, 495 665 514 695 679.0 green, 293 664 327 695 680.0 green, 517 668 534 695 680.4 green,
            604 667 624 695 680.5 green, 422 664 438 694 680.6 green, 970 669 1006 695 681.4 green, 884 670 917 697 681.5 green, 733 671 748 695 682.1 green,
            549 671 569 694 682.2 green, 722 679 726 690 684.5 green, 577 668 599 726 696.9 green, 1155 669 1190 730 700.9 green, 317 668 354 739 706.7 green,
            1206 812 1219 847 826.1 green, 1340 802 1357 852 827.4 green, 223 807 247 856 830.3 green, 638 814 649 849 831.8 green, 628 813 633 852 832.8 green,
            1527 820 1558 848 832.9 red, 1715 797 1747 868 834.0 red, 1371 806 1408 853 835.1 green, 1595 813 1627 853 835.5 red, 879 816 903 854 835.6 green,
            974 817 982 854 836.1 green, 150 824 163 847 836.2 red, 986 814 996 859 837.5 green, 1115 818 1131 855 837.8 green, 1222 824 1235 856 838.3 green,
            782 814 819 859 838.5 green, 1553 828 1588 850 838.9 red, 251 829 265 851 839.0 green, 566 818 599 855 839.5 green, 266 807 317 859 839.6 green,
            914 828 973 855 841.0 green, 659 823 709 863 841.6 green, 434 822 491 859 843.2 green, 1628 828 1646 859 843.8 red, 411 824 428 859 843.9 green,
            1048 830 1065 856 844.7 green, 491 829 506 859 844.8 green, 602 833 618 855 846.1 green, 659 843 663 852 847.9 green, 1066 832 1109 886 856.7 green,
            312 832 340 895 865.1 green, 1214 893 1231 900 896.2 blue, 507 874 552 934 896.9 blue, 1319 889 1336 933 910.9 blue, 1068 909 1078 918 913.4 blue,
            212 893 248 939 916.9 red, 431 879 479 954 918.1 red, 1574 901 1594 943 918.3 blue, 1619 901 1625 934 918.5 blue, 1344 891 1370 940 918.5 blue,
            540 899 572 933 919.2 blue, 657 891 689 941 919.9 blue, 1653 902 1689 943 919.9 blue, 274 893 293 941 920.3 red, 1094 897 1131 936 921.2 blue,
            692 904 710 938 921.5 blue, 1596 906 1612 940 921.9 blue, 1453 892 1510 942 922.2 blue, 1044 911 1060 937 922.2 blue, 253 908 268 941 923.4 red,
            1436 910 1451 940 923.4 blue, 1203 905 1243 939 923.5 blue, 941 911 1040 936 923.8 blue, 755 897 815 942 923.8 blue, 1628 908 1646 938 923.8 blue,
            918 909 937 938 924.6 blue, 297 895 346 942 925.0 red, 1078 917 1089 933 925.9 blue, 1419 915 1425 939 926.7 blue, 1136 916 1154 942 927.8 blue,
            1065 927 1069 935 931.2 blue, 351 915 370 944 931.7 red, 573 911 602 968 940.2 blue, 1369 958 1599 1126 1055.6 black, 200 1045 222 1092 1069.8 blue,
            231 1046 272 1091 1072.2 blue, 136 1062 149 1087 1074.4 red, 393 1054 426 1100 1079.1 blue, 347 1062 362 1095 1080.7 blue, 576 1062 594 1102 1081.0 blue,
            699 1055 725 1107 1081.3 blue, 1008 1050 1057 1103 1083.3 red, 534 1070 569 1097 1083.5 blue, 1063 1071 1095 1101 1085.0 red, 1222 1060 1266 1105 1086.0 red,
            731 1071 749 1107 1086.2 blue, 1169 1073 1193 1099 1086.4 red, 1198 1078 1216 1104 1090.8 red, 755 1068 826 1138 1095.1 blue, 1099 1070 1119 1135 1099.2 red,
            356 1071 393 1128 1103.1 blue, 826 1069 868 1136 1105.2 blue, 609 1192 665 1274 1232.4 green, 213 1220 229 1263 1239.3 red,
            158 1208 202 1272 1240.0 red, 670 1223 686 1266 1240.1 green, 692 1203 728 1267 1241.9 green, 737 1227 765 1270 1246.8 green, 280 1217 357 1273 1247.4 red,
            769 1230 794 1268 1248.7 green, 399 1219 569 1289 1254.9 red
        """
        ).split(",").map { it.trim().split(" ") }.map { f ->
        val v = f.take(5).map { it.toFloat() / 2000f }
        box(v[0], v[1], v[2], v[3], v[4]) to f[5]
    }

    private fun words(strokes: List<Ink>): List<OcrWord> = HandwritingLayout.evenHeights(
        HandwritingLayout.lines(strokes, HwLang.ENGLISH, false).flatMapIndexed { i, line ->
            line.runs.flatMap { it.words }.map { HandwritingLayout.toWord(it, "word", i) }
        }
    )

    private fun top(line: List<Ink>) = line.minOf { s -> s.pts.minOf { it.y } } * 2000f
    private fun bottom(line: List<Ink>) = line.maxOf { s -> s.pts.maxOf { it.y } } * 2000f

    @Test
    fun realPage_everyLineIsSeparate() {
        val text = page.filter { it.second != "black" }.map { it.first }
        val found = InkToText.lines(text).map { top(it).toInt() to bottom(it).toInt() }
        assertEquals(found.toString(), listOf(468 to 577, 645 to 739, 797 to 895, 874 to 968, 1045 to 1138), found.take(5))
    }

    @Test
    fun realPage_scribbleDoesNotJoinTheText() {
        val lines = InkToText.lines(page.map { it.first })
        val second = lines.filter { l -> top(l) in 600f..790f }
        assertEquals(1, second.size)
        assertTrue(bottom(second[0]) < 745f)
        assertEquals(1, lines.count { l -> top(l) in 860f..890f })
    }

    @Test
    fun highlightOverOneLine_marksThatLineOnly() {
        val w = words(page.map { it.first })
        for ((y, l, r) in listOf(Triple(505f, 170f, 1570f), Triple(678f, 225f, 1230f), Triple(838f, 225f, 1740f), Triple(922f, 215f, 1685f), Triple(1083f, 205f, 1260f))) {
            // خط هايلايتر يتموّج قليلًا
            val pts = (0..40).map { Pt((l + (r - l) * it / 40f) / 2000f, (y + if (it % 2 == 0) 8f else -8f) / 2000f, .5f) }
            val rects = TextLayout.rectsFor(w, TextLayout.wordsUnder(w, pts, 0.024f))
            val shown = rects.joinToString { "${it.l * 2000} ${it.t * 2000} ${it.r * 2000} ${it.b * 2000}" }
            assertEquals("y=$y: $shown", 1, rects.size)
            val m = rects[0]
            assertTrue(shown, (m.b - m.t) * 2000f < 125f) // ارتفاع السطر الأول نفسه 109
            assertTrue(shown, m.t * 2000f < y - 20f && m.b * 2000f > y + 15f)
            assertTrue(shown, m.l * 2000f <= l + 5f && m.r * 2000f >= r - 5f)
        }
    }

    @Test
    fun highlightAcrossTwoLines_marksBoth() {
        val w = words(page.map { it.first })
        val pts = listOf(Pt(.13f, .339f, .5f), Pt(.6f, .339f, .5f), Pt(.6f, .419f, .5f), Pt(.13f, .419f, .5f))
        assertEquals(2, TextLayout.rectsFor(w, TextLayout.wordsUnder(w, pts, 0.024f)).size)
    }

    @Test
    fun slantedLine_staysOneLine_andTheNextOneSeparate() {
        fun slanted(y: Float) = (0 until 30).map { i ->
            val x = .1f + i * .025f
            val t = y + i * .0025f
            val tail = if (i % 5 == 0) .012f else 0f
            box(x, t, x + .018f, t + .02f + tail, t + .01f + tail * .4f)
        }
        assertEquals(listOf(30, 30), InkToText.lines(slanted(.1f) + slanted(.15f)).map { it.size })
    }

    @Test
    fun joinedWordsWithTightLines_staySeparate() {
        // كلمات متصلة (كل كلمة خط واحد) والمسافة بين السطرين أكبر من ارتفاعها بقليل، والسطر الثاني كلمة واحدة
        val first = (0..5).map { box(.1f + it * .1f, .1f, .18f + it * .1f, .14f, .12f) }
        assertEquals(listOf(6, 1), InkToText.lines(first + box(.1f, .144f, .18f, .184f, .164f)).map { it.size })
    }

    @Test
    fun arabicDots_goToTheirOwnLine() {
        // كلمات متصلة، نقاط تحت السطر الأول قريبة من الثاني، ونقاط فوق الثاني
        fun word(r: Float, t: Float) = box(r - .07f, t, r, t + .035f, t + .02f)
        val first = listOf(.9f, .8f, .7f).map { word(it, .10f) } + box(.75f, .139f, .754f, .142f, .1405f)
        val second = listOf(.9f, .8f, .7f).map { word(it, .152f) } + box(.85f, .147f, .855f, .150f, .1485f)
        val lines = InkToText.lines(first + second)
        assertEquals(listOf(first, second), lines)
    }

    @Test
    fun onlyDots_doNotLoop() {
        val dots = (1..5).map { Ink(listOf(Pt(it * .1f, .2f, .5f)), Color.Black, .002f, Tool.FOUNTAIN) }
        assertEquals(1, InkToText.lines(dots).size)
        assertTrue(InkToText.lines(emptyList()).isEmpty())
    }

    @Test
    fun printedTableCells_stillSplit() {
        fun w(l: Float, r: Float, hand: Boolean) = OcrWord("x", l, .1f, r, .12f, 0, hand)
        fun rects(hand: Boolean) = TextLayout.rectsFor(listOf(w(.1f, .2f, hand), w(.24f, .3f, hand)), listOf(0, 1)).size
        assertEquals(2, rects(false))
        assertEquals(1, rects(true))
    }

    @Test
    fun fullPage_isFast() {
        val strokes = (0 until 40).flatMap { row -> (0 until 50).map { i ->
            val t = .05f + row * .032f + (i % 3) * .001f
            box(.05f + i * .018f, t, .063f + i * .018f, t + .014f + (i % 7) / 6 * .012f, t + .008f + (i % 7) / 6 * .006f)
        } }
        val start = System.nanoTime()
        assertEquals(List(40) { 50 }, InkToText.lines(strokes).map { it.size })
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms", ms < 1500)
    }
}
