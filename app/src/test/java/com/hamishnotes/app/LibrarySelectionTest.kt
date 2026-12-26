package com.hamishnotes.app

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** تحديد المواضيع والمجلدات والمستندات معًا، ونقلها وحذفها دفعة واحدة. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibrarySelectionTest {
    private val c = AppController
    private val s get() = c.selection
    private fun doc(id: String) = c.library.first { it.id == id }
    private fun folderOf(id: String) = c.library.firstOrNull { it.id == id }?.folder

    @Before fun setUp() {
        val ctx = RuntimeEnvironment.getApplication() as Application
        fun put(name: String, v: Any) = c::class.java.getDeclaredField(name).run { isAccessible = true; set(c, v) }
        put("appContext", ctx); put("repo", LibraryRepository(ctx)); put("prefs", ctx.getSharedPreferences("sel", 0))
        clear()
        c.folders.addAll(listOf("Bio", "CS", "Phy"))
        c.sections.addAll(listOf("Bio/W1", "Bio/W2", "Bio/W1/Deep"))
        fun d(id: String, f: String) = c.library.add(DocEntry(id, id, DocType.PDF, "$id.pdf", 0, 1, 0L, 1L, false, 0).copy(folder = f))
        d("loose", ""); d("bio", "Bio"); d("w1", "Bio/W1"); d("deep", "Bio/W1/Deep"); d("w2", "Bio/W2"); d("cs", "CS")
    }

    @After fun clear() {
        UndoBar.commitNow()
        c.folders.clear(); c.sections.clear(); c.library.clear(); c.expandedSubjects.clear(); c.libraryFolder = null; s.end()
    }

    @Test fun countsTopicsFoldersAndDocumentsTogether() {
        s.toggleFolder("Phy"); s.toggleFolder("Bio/W1"); s.toggleDoc(doc("w2")); s.toggleDoc(doc("loose"))
        assertEquals(4, s.count)
        assertEquals(2, s.inside("Bio")); assertEquals(0, s.inside("Phy")); assertEquals(0, s.inside("CS"))
        // تحديد الموضوع كله يحتوي ما حُدد بداخله
        s.toggleFolder("Bio")
        assertEquals(3, s.count); assertEquals(0, s.inside("Bio"))
        assertEquals(listOf("loose"), s.looseDocs().map { it.id })
        assertTrue(s.hasDoc(doc("deep")) && s.hasFolder("Bio/W2"))
    }

    @Test fun removingOneThingFromAPickedTopicKeepsTheRest() {
        s.toggleFolder("Bio")
        s.toggleDoc(doc("deep"))
        assertFalse(s.hasDoc(doc("deep"))); assertFalse(s.hasFolder("Bio"))
        assertTrue(s.hasDoc(doc("w1")) && s.hasDoc(doc("bio")) && s.hasFolder("Bio/W2"))
        assertEquals(3, s.count)
        s.toggleFolder("Bio/W1")
        s.toggleFolder("Bio/W1")
        assertFalse(s.hasDoc(doc("w1")))
        assertEquals(2, s.inside("Bio"))
    }

    @Test fun selectAllIsForTheOpenPageOnly() {
        s.toggleFolder("CS")
        val list = c.library.filter { it.folder == "Bio" }
        s.toggleAll(list, c.childrenOf("Bio"))
        assertTrue(s.allOf(list, c.childrenOf("Bio")))
        assertEquals(4, s.count)
        s.toggleAll(list, c.childrenOf("Bio"))
        assertEquals(listOf("CS"), s.topFolders()); assertEquals(0, s.looseDocs().size)
        // صفحة «كل المستندات»: المواضيع ومستنداتها لا تُعد مرتين
        s.toggleAll(c.library.toList(), c.folders.toList())
        assertEquals(4, s.count)
    }

    @Test fun renamedFolderStaysSelected() {
        s.toggleFolder("Bio/W1"); c.renameFolder("Bio", "Biology")
        assertEquals(listOf("Biology/W1"), s.topFolders())
    }

    @Test fun moveTogetherAndUndo() {
        c.moveSelection(listOf("Bio/W1", "Phy"), listOf("loose"), "CS")
        assertEquals("CS/W1", folderOf("w1")); assertEquals("CS/W1/Deep", folderOf("deep")); assertEquals("CS", folderOf("loose"))
        assertEquals(listOf("Bio", "CS"), c.folders.toList()); assertTrue("CS/Phy" in c.sections)
        // لا يُنقل مجلد إلى داخل نفسه
        c.moveSelection(listOf("CS"), emptyList(), "CS/Phy")
        assertTrue("CS" in c.folders)
    }

    @Test fun deleteTopicsOnlyKeepsDocuments() {
        c.deleteSelection(listOf("Bio", "Phy"), listOf(doc("loose")), false)
        assertEquals(listOf("CS"), c.folders.toList())
        assertEquals(null, folderOf("loose")); assertEquals("", folderOf("w1")?.substringBefore('/') .takeIf { it == "Bio" } ?: "")
        assertEquals(5, c.library.size)
        UndoBar.undo()
        assertEquals(listOf("Bio", "CS", "Phy"), c.folders.toList()); assertEquals("Bio/W1/Deep", folderOf("deep")); assertEquals("", folderOf("loose"))
    }

    @Test fun everyTopicIsItsOwnFile() {
        val app = RuntimeEnvironment.getApplication()
        c.library.filter { it.id != "cs" }.forEach { e ->
            com.tom_roush.pdfbox.pdmodel.PDDocument().use { d -> d.addPage(com.tom_roush.pdfbox.pdmodel.PDPage()); d.save(c.repo.file(e)) }
        }
        c.library.removeAll { it.id == "cs" }
        SubjectPackage.exportMany(app, listOf("Bio", "Bio/W1", "CS"), emptyList())
        val end = System.currentTimeMillis() + 20_000
        while (c.bgTask?.done == false && System.currentTimeMillis() < end) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5)
        }
        // «CS» فارغ فلا ملف له
        val files = java.io.File(app.cacheDir, "share/subject").listFiles()!!.sortedBy { it.length() }
        assertEquals(setOf("Bio.hamish", "Bio - W1.hamish").size, files.size)
        assertTrue(files.all { it.name.endsWith(".hamish") && java.util.zip.ZipFile(it).use { z -> z.size() > 1 } })
        val sent = org.robolectric.Shadows.shadowOf(app).nextStartedActivity.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals(android.content.Intent.ACTION_SEND_MULTIPLE, sent.action)
        assertEquals(2, sent.getParcelableArrayListExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)!!.size)
        assertEquals(2, sent.clipData!!.itemCount)
    }

    @Test fun deleteWithDocumentsAndUndo() {
        c.deleteSelection(listOf("Bio/W1", "Phy"), listOf(doc("cs")), true)
        assertEquals(setOf("loose", "bio", "w2"), c.library.map { it.id }.toSet())
        assertEquals(listOf("Bio", "CS"), c.folders.toList()); assertEquals(listOf("Bio/W2"), c.sections.toList())
        UndoBar.undo()
        assertEquals(6, c.library.size); assertEquals("Bio/W1/Deep", folderOf("deep"))
        assertEquals(setOf("Bio/W1", "Bio/W2", "Bio/W1/Deep"), c.sections.toSet())
    }
}
