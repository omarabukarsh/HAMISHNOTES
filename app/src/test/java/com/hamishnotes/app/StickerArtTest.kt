package com.hamishnotes.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** الملصقات المرسومة: ملفاتها كاملة وصحيحة، والمفاتيح القديمة باقية، والصور تُحفظ في الذاكرة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StickerArtTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val old = "pill ribbon brain heart lungs dna germ tooth bone syringe microscope flask book pencil star leaf bolt target trophy globe".split(' ')

    @Before fun setUp() = StickerArt.init(rule.activity)

    @Test fun everyStickerHasItsFileAndNothingElse() {
        val keys = StickerArt.groups.flatMap { it.keys }
        assertEquals(104, keys.size)
        assertEquals(104, keys.toSet().size)
        assertEquals(keys.map { "$it.json" }.toSet(), rule.activity.assets.list("stickers")!!.toSet())
        assertEquals(listOf(20) + List(10) { 6 } + listOf(12, 12), StickerArt.groups.map { it.keys.size })
    }

    @Test fun everyPathIsValidAndInsideTheBox() {
        for (k in StickerArt.groups.flatMap { it.keys }) {
            val p = StickerArt.pieces(k)
            assertNotNull(k, p)
            assertTrue(k, p!!.size > 2)
            p.forEach {
                val nodes = PathParser().parsePathString(it.d).toNodes()
                assertTrue(k, nodes.size > 1 && nodes[0] is PathNode.MoveTo)
                val n = Regex("-?\\d+(\\.\\d+)?").findAll(it.d).map { m -> m.value.toFloat() }.toList()
                assertTrue("$k ${n.minOrNull()} ${n.maxOrNull()}", n.all { v -> v in -3f..103f })
            }
            assertTrue(k, p.count { it.fill != null || it.stroke != null } > 2)
        }
    }

    @Test fun oldNotebooksKeepTheirStickers() {
        assertEquals(old, StickerArt.groups[0].keys)
        for (k in old) {
            assertEquals(k, StickerSet.read(JSONObject().put("sticker", k)).single().key)
            assertNotNull(k, StickerArt.load(k, 128))
        }
    }

    @Test fun colorsKeepTheirTransparency() {
        val see = StickerArt.pieces("books")!!.mapNotNull { it.fill }
        assertEquals(0xFFFFFFFF.toInt(), see[0])
        assertTrue(see.any { it == 0x241E2A44 })
    }

    @Test fun picturesAreDrawnOnce() {
        val a = StickerArt.load("rose", 128)
        assertNotNull(a)
        assertTrue(a === StickerArt.load("rose", 128))
        assertEquals(128, StickerArt.bucket(60f)); assertEquals(256, StickerArt.bucket(150f)); assertEquals(512, StickerArt.bucket(900f))
    }

    @Test fun unknownNamesAreNotWrittenOnTheCover() {
        assertNull(StickerArt.pieces("newer_one"))
        assertTrue(StickerArt.isName("newer_one"))
        assertFalse(StickerArt.isName("⭐"))
        rule.setContent { StickerIcon("newer_one", 40.dp); StickerIcon("⭐", 40.dp) }
        rule.onAllNodesWithText("newer_one").assertCountEquals(0)
        rule.onAllNodesWithText("⭐").assertCountEquals(1)
    }

    @Test fun everyGroupIsATabOnThePage() {
        val cats = StickerStore.categories
        assertEquals(StickerArt.groups.map { it.label() }, cats.take(StickerArt.groups.size).map { it.first })
        assertEquals(cats.size, cats.map { it.first }.toSet().size)
        val study = cats[1].second
        assertEquals(6, study.takeWhile { it.kind == 'c' }.size)
        assertTrue(study.size > 6 && study.drop(6).all { it.kind == 'e' })
    }

    @Test fun lastUsedComesFirstAndDeletedOnesReturn() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        StickerStore.init(app)
        val list = StickerStore.categories.first().second
        val ids = list.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        fun shown() = StickerStore.shown(list, StickerStore.ranks()) { it.id }.map { it.id }
        assertEquals(ids, shown())
        StickerStore.used(ids[3]); StickerStore.used(ids[1])
        assertEquals(listOf(ids[1], ids[3]) + ids.filter { it != ids[1] && it != ids[3] }, shown())
        StickerStore.hide(ids[0])
        assertFalse(ids[0] in shown())
        // يبقى بعد إغلاق التطبيق
        StickerStore.init(app)
        assertEquals(ids[1], shown().first()); assertFalse(ids[0] in shown())
        StickerStore.restoreAll()
        assertEquals(ids.toSet(), shown().toSet())
        UndoBar.commitNow()
    }
}
