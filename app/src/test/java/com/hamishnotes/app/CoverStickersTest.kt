package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.hypot

/** ملصقات الغلاف: الحفظ والتوافق مع النسخ الأقدم، والمكان، والتحريك والتكبير والتدوير والحذف. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-land")
class CoverStickersTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val label = 12
    private val flat = 11

    @Test fun oldSingleStickerStillOpensAndIsReadableByOldVersions() {
        assertEquals(listOf(CoverSticker("brain")), StickerSet.read(JSONObject().put("sticker", "brain")))
        assertEquals(emptyList<CoverSticker>(), StickerSet.read(JSONObject().put("sticker", "")))
        val one = StickerSet.write(JSONObject(), listOf(CoverSticker("brain")))
        assertEquals("brain", one.getString("sticker")); assertFalse(one.has("stickers"))
        val many = listOf(CoverSticker("brain"), CoverSticker("star", 40f, 180f, 30f, 15f), CoverSticker("star", 120f, 180f, 30f, 0f))
        val o = JSONObject(StickerSet.write(JSONObject(), many).toString())
        assertEquals("brain", o.getString("sticker")); assertEquals(many, StickerSet.read(o))
        assertEquals("", StickerSet.write(JSONObject(), emptyList()).getString("sticker"))
    }

    @Test fun damagedValuesStayOnTheCover() {
        val s = StickerSet.read(JSONObject("""{"sticker":"star","stickers":[{"k":"star","x":9999,"y":-50,"s":9000,"r":725},{"k":""},7]}""")).single()
        assertTrue(s.size <= CoverSticker.MAX && s.x in 0f..164f && s.y in 0f..214f); assertEquals(5f, s.rot, 0.01f)
    }

    @Test fun firstStickerSitsUnderTheLabelAndNextOnesDoNotOverlap() {
        assertTrue(StickerSet.labelOnTop(label, Covers.KIND_DESIGN)); assertFalse(StickerSet.labelOnTop(label, Covers.KIND_IMAGE)); assertFalse(StickerSet.labelOnTop(flat, Covers.KIND_DESIGN))
        val s = StickerSet.place(CoverSticker("brain"), true)
        assertTrue(s.y - s.size * 0.42f > 82f && s.y + s.size * 0.42f < 214f)
        // المكان القديم لبقية الأغلفة
        assertEquals(99.8f, StickerSet.place(CoverSticker("brain"), false).y, 0.01f)
        for (top in listOf(true, false)) {
            val l = mutableListOf<CoverSticker>()
            repeat(4) { l.add(StickerSet.next("star", l, top)) }
            val p = l.map { StickerSet.place(it, top) }
            for (a in p.indices) for (b in 0 until a) assertTrue("$top $a $b", hypot(p[a].x - p[b].x, p[a].y - p[b].y) > (p[a].size + p[b].size) * 0.42f - 3f)
            if (top) assertTrue(p.all { it.y - it.size * 0.42f >= 82f })
        }
    }

    @Test fun limitAndRemove() {
        val d = CoverDraft(CoverSpec(flat))
        repeat(20) { d.addSticker("star") }
        assertEquals(CoverSticker.LIMIT, d.stickers.size); assertEquals(CoverSticker.LIMIT, d.toSpec().stickers.size)
        d.removeSticker(3); assertEquals(CoverSticker.LIMIT - 1, d.stickers.size); assertEquals(-1, d.picked)
    }

    private fun board(vararg s: CoverSticker, rtl: Boolean = false): CoverDraft {
        val d = CoverDraft(CoverSpec(flat, Covers.colors[1], stickers = s.toList()))
        rule.setContent {
            MyNotesTheme {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.padding(60.dp)) { CoverStickerBoard(d, coverPreviewEntry(d.toSpec(), "Note"), 200.dp) }
                }
            }
        }
        rule.waitForIdle()
        return d
    }

    private fun touch(f: TouchInjectionScope.(at: (Float, Float) -> Offset) -> Unit) {
        rule.onNode(hasContentDescription(L("اسحب الملصق لتحريكه", "Drag a sticker to move it"))).performTouchInput {
            val px = width / (Covers.BOX_W + 24f)
            f { x, y -> Offset((x + 12f) * px, (y + 12f) * px) }
        }
        rule.waitForIdle()
    }

    private fun near(want: Float, got: Float, tol: Float = 4f) = assertTrue("$want / $got", abs(want - got) <= tol)

    @Test fun dragMovesOnlyThatSticker() {
        val d = board(CoverSticker("brain", 50f, 60f, 50f), CoverSticker("star", 120f, 150f, 40f))
        touch { at -> down(at(120f, 150f)); repeat(10) { moveTo(at(120f - 4 * (it + 1), 150f - 5 * (it + 1))) }; up() }
        near(80f, d.stickers[1].x); near(100f, d.stickers[1].y); assertEquals(50f, d.stickers[0].x); assertEquals(1, d.picked)
    }

    @Test fun dragWorksTheSameInArabic() {
        val d = board(CoverSticker("brain", 50f, 60f, 50f), rtl = true)
        touch { at -> down(at(50f, 60f)); repeat(10) { moveTo(at(50f + 5 * (it + 1), 60f)) }; up() }
        near(100f, d.stickers[0].x); near(60f, d.stickers[0].y)
    }

    @Test fun cannotLeaveTheCover() {
        val d = board(CoverSticker("brain", 50f, 60f, 50f))
        touch { at -> down(at(50f, 60f)); repeat(10) { moveTo(at(50f + 40 * (it + 1), 60f + 40 * (it + 1))) }; up() }
        near(164f - 21f, d.stickers[0].x, 0.5f); near(214f - 21f, d.stickers[0].y, 0.5f)
    }

    @Test fun handleTurnsAndResizes() {
        val d = board(CoverSticker("brain", 80f, 100f, 40f))
        touch { at -> click(at(80f, 100f)) }
        assertEquals(0, d.picked); assertEquals(40f, d.stickers[0].size)
        // المقبض في (100,120): إلى أسفل المركز مباشرة وعلى ضعف المسافة تقريبًا
        touch { at -> down(at(100f, 120f)); repeat(20) { i -> val t = (i + 1) / 20f; moveTo(at(100f - 20f * t, 120f + 36f * t)) }; up() }
        near(45f, d.stickers[0].rot); near(80f, d.stickers[0].size, 5f); near(80f, d.stickers[0].x, 1f)
    }

    @Test fun twoFingersResize() {
        val d = board(CoverSticker("brain", 80f, 100f, 60f))
        touch { at ->
            down(0, at(70f, 100f)); down(1, at(90f, 100f))
            repeat(10) { updatePointerTo(0, at(70f - it, 100f)); updatePointerTo(1, at(90f + it, 100f)); move() }
            up(0); up(1)
        }
        assertTrue("${d.stickers[0].size}", d.stickers[0].size > 85f)
    }

    @Test fun crossDeletesAndTapOutsideDeselects() {
        val d = board(CoverSticker("brain", 80f, 100f, 40f), CoverSticker("star", 40f, 180f, 30f))
        touch { at -> click(at(80f, 100f)) }; assertEquals(0, d.picked)
        touch { at -> click(at(140f, 30f)) }; assertEquals(-1, d.picked); assertEquals(2, d.stickers.size)
        touch { at -> click(at(80f, 100f)) }
        touch { at -> click(at(100f, 80f)) }
        assertEquals(listOf("star"), d.stickers.map { it.key })
    }

    @Test fun canceledTouchKeepsThePlace() {
        val d = board(CoverSticker("brain", 80f, 100f, 40f))
        touch { at -> down(at(80f, 100f)); repeat(5) { moveTo(at(80f + 6 * it, 100f)) }; cancel() }
        assertEquals(80f, d.stickers[0].x)
    }

    @Test fun imageStickerIsCopiedOnceAndRemovedWhenUnused() {
        val ctx = rule.activity.applicationContext
        AppController::class.java.getDeclaredField("appContext").run { isAccessible = true; set(AppController, ctx) }
        val f = CoverImages.file("s-src.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val own = StickerSet.own(listOf(CoverSticker("img:s-src.png"), CoverSticker("star"), CoverSticker("img:s-src.png", 40f, 40f)), copyOwn = true)
        assertEquals(3, own.size); assertEquals(own[0].key, own[2].key); assertTrue(own[0].key != "img:s-src.png")
        val copy = CoverImages.stickerFile(own[0].key)!!; assertTrue(copy.exists())
        val doc = coverPreviewEntry(CoverSpec(flat, stickers = own), "x")
        StickerSet.drop(own, listOf(doc)); assertTrue(copy.exists())
        StickerSet.drop(own, emptyList()); assertFalse(copy.exists()); assertTrue(f.exists())
    }
}
