package com.hamishnotes.app

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** لون المجلد يتبعه عند التسمية والنقل والحذف والتراجع، ويُحفظ. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolderColorsTest {
    private val c = AppController
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("colors", 0)

    @Before fun setUp() {
        val ctx = RuntimeEnvironment.getApplication() as Application
        fun put(name: String, v: Any) = c::class.java.getDeclaredField(name).run { isAccessible = true; set(c, v) }
        put("appContext", ctx); put("repo", LibraryRepository(ctx)); put("prefs", prefs)
        clear()
        c.folders.addAll(listOf("Bio", "CS")); c.sections.addAll(listOf("Bio/W1", "Bio/W1/Deep"))
        c.setFolderColor("Bio", FolderColor.GREEN); c.setFolderColor("Bio/W1", FolderColor.RED)
    }

    @After fun clear() {
        UndoBar.commitNow()
        c.folders.clear(); c.sections.clear(); c.library.clear(); c.expandedSubjects.clear(); c.folderColors.clear(); c.libraryFolder = null
    }

    @Test fun newTopicTakesItsColorAndInnerFoldersStayBlue() {
        c.addFolder("Phy", FolderColor.PURPLE)
        assertEquals(FolderColor.PURPLE, c.folderColor("Phy"))
        c.addSection("Phy", "Part")
        assertEquals(FolderColor.BLUE, c.folderColor("Phy/Part"))
        // اسم موجود: لا يتغير لونه
        c.addFolder("Bio", FolderColor.PINK)
        assertEquals(FolderColor.GREEN, c.folderColor("Bio"))
    }

    @Test fun colorIsSavedAndBlueRemovesIt() {
        assertTrue(prefs.getString("folder_colors", "")!!.contains("GREEN"))
        c.setFolderColor("Bio", FolderColor.BLUE)
        assertEquals("""{"Bio\/W1":"RED"}""", prefs.getString("folder_colors", ""))
    }

    @Test fun colorFollowsRenameAndMove() {
        c.renameFolder("Bio", "Biology")
        assertEquals(FolderColor.GREEN, c.folderColor("Biology")); assertEquals(FolderColor.RED, c.folderColor("Biology/W1"))
        c.moveFolder("Biology/W1", "CS")
        assertEquals(FolderColor.RED, c.folderColor("CS/W1")); assertEquals(FolderColor.BLUE, c.folderColor("CS"))
        assertEquals(setOf("Biology", "CS/W1"), c.folderColors.keys.toSet())
    }

    @Test fun mergingIntoAnotherTopicKeepsThatTopicsColor() {
        c.renameFolder("Bio", "CS")
        assertEquals(FolderColor.BLUE, c.folderColor("CS"))
    }

    @Test fun deletingAnInnerFolderDoesNotColorItsParent() {
        c.setFolderColor("Bio", FolderColor.BLUE)
        c.deleteFolder("Bio/W1")
        assertEquals(FolderColor.BLUE, c.folderColor("Bio")); assertTrue(c.folderColors.isEmpty())
    }

    @Test fun undoBringsColorsBack() {
        c.deleteSelection(listOf("Bio"), emptyList(), true)
        assertTrue(c.folderColors.isEmpty())
        UndoBar.undo()
        assertEquals(FolderColor.GREEN, c.folderColor("Bio")); assertEquals(FolderColor.RED, c.folderColor("Bio/W1"))
    }
}
