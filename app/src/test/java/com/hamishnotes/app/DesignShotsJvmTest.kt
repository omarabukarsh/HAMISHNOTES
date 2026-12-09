package com.hamishnotes.app

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * لقطات التصميم على الحاسوب: التطبيق الحقيقي (MainActivity و MyNotesApp) مرسومًا بمحرك Android الأصلي
 * (Robolectric native graphics)، على مقاس لوحي أفقي قريب من MatePad 11.5 (1100×720dp، كثافة 2).
 * لا تعمل إلا مع: gradle testDebugUnitTest -PdesignShots --tests '*DesignShotsJvmTest*'
 * ملاحظة: صفحات PDF لا تُرسم هنا (PdfRenderer غير متاح على الحاسوب)، فالصفحات بيضاء؛ الواجهة كلها حقيقية.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1100dp-h720dp-land-xhdpi")
class DesignShotsJvmTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val out: File by lazy { File(System.getProperty("designShotsDir") ?: "build/design-shots-jvm").apply { mkdirs() } }

    @Test
    fun captureApp() {
        assumeTrue(System.getProperty("designShots") == "true")
        val c = AppController
        idle(); rule.waitUntil(20_000) { idle(); c.libraryLoaded }
        ui {
            c.skipLogin()
            Premium.activateTest()
            UiPrefs.changeTips(false)
            UiPrefs.changeDone(false)
            c.setTheme(AppTheme.LIGHT)
            c.setEnglish(false)
        }
        idle()
        shot("01-library-empty-ar")
        ui { c.setEnglish(true) }
        shot("02-library-empty-en")

        // مستندات المكتبة: تُضاف إلى قائمة التطبيق نفسها (PdfDocument غير متاح على الحاسوب، فلا ملفات PDF حقيقية)
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val seed = listOf(
            Triple("Pharmacology — Beta-lactams", "Pharmacology", 0xFF1D5C53.toInt()),
            Triple("Anatomy — Brachial plexus", "Anatomy", 0xFF7A3B2E.toInt()),
            Triple("Biochemistry — Glycolysis", "Biochemistry", 0xFF2F4B7C.toInt()),
            Triple("Physiology — Cardiac cycle", "Anatomy", 0xFF4A4E57.toInt()),
            Triple("Pathology — Inflammation", "", 0xFF8C6A1F.toInt()),
            Triple("Microbiology — Gram stains", "Pharmacology", 0xFF5B3F73.toInt()),
            Triple("Exam plan — Block 3", "", 0)
        )
        ui {
            c.addFolder("Pharmacology"); c.addFolder("Anatomy"); c.addFolder("Biochemistry")
            seed.forEachIndexed { i, (n, f, col) ->
                c.library.add(
                    DocEntry(
                        id = "seed$i", name = n, type = DocType.PDF, fileName = "seed$i.pdf", sizeBytes = 1_200_000,
                        pageCount = 24 + i * 7, addedAt = now - (i + 3) * day, lastOpened = if (i < 4) now - i * 3_600_000L else 0L,
                        favorite = i < 2, lastPage = 6 + i, isNote = i == 6, readMs = (40 - i * 5) * 60_000L, folder = f, coverColor = col
                    )
                )
            }
        }
        val editId = ui { c.library.first { it.name.startsWith("Pharm") }.id }
        ui { c.openDocument(editId) }
        // الملف غير موجود على الحاسوب: ننتظر حتى تستقر الجلسة (جاهزة أو خطأ) ثم نلتقط الواجهة
        runCatching { rule.waitUntil(8_000) { idle(); c.tabs.firstOrNull { it.id == editId }?.status is SessionStatus.Ready } }
        ui { c.selectTool(Tool.FOUNTAIN); c.penBarOpen = false }
        shot("10-editor-en")
        ui { c.penBarOpen = true }
        shot("11-editor-penbar-en")
        ui { c.setTheme(AppTheme.NAVY) }
        shot("12-editor-penbar-dark-en")
        ui { c.setTheme(AppTheme.LIGHT); c.setEnglish(false) }
        shot("13-editor-penbar-ar")
        ui { c.penBarOpen = false; c.setEnglish(true) }

        ui { c.activate(null); c.libraryFilter = LibraryFilter.RECENT }
        shot("03-library-recent-en")
        ui { c.libraryFilter = LibraryFilter.ALL }
        shot("04-library-all-en")
        ui { c.setEnglish(false) }
        shot("05-library-all-ar")
        ui { c.setTheme(AppTheme.NAVY); c.setEnglish(true) }
        shot("06-library-all-dark-en")
        ui { c.libraryFolder = "Pharmacology" }
        shot("07-library-folder-dark-en")
        ui { c.setTheme(AppTheme.LIGHT) }
        shot("08-library-folder-en")
        ui { c.libraryFolder = null; c.libraryFilter = LibraryFilter.RECENT; c.settingsOpen = true }
        shot("20-settings-en", dialog = true)
        ui { c.setTheme(AppTheme.NAVY) }
        shot("21-settings-dark-en", dialog = true)
        ui { c.settingsOpen = false; c.setTheme(AppTheme.LIGHT) }
    }

    private fun idle() { ShadowLooper.idleMainLooper(); rule.mainClock.advanceTimeBy(50) }

    private fun <T> ui(block: () -> T): T {
        var r: Result<T>? = null
        rule.runOnUiThread { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    private fun shot(name: String, @Suppress("UNUSED_PARAMETER") dialog: Boolean = false) {
        repeat(40) { idle() }
        rule.mainClock.advanceTimeBy(1500)
        rule.waitForIdle()
        val bmp = ui { renderWindows() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * يرسم كل نوافذ التطبيق (النشاط ثم النوافذ المنبثقة والحوارات) كما تظهر على الشاشة:
     * كل نافذة في موضعها، والحوار فوق ظلّ خفيف كما يفعل النظام.
     */
    private fun renderWindows(): Bitmap {
        val decor = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        decor.draw(canvas)
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val inst = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val views = wmg.getDeclaredField("mViews").apply { isAccessible = true }.get(inst) as List<android.view.View>
        @Suppress("UNCHECKED_CAST")
        val params = wmg.getDeclaredField("mParams").apply { isAccessible = true }.get(inst) as List<android.view.WindowManager.LayoutParams>
        views.forEachIndexed { i, v ->
            if (v === decor || v.width == 0 || v.height == 0 || !v.isShown) return@forEachIndexed
            val lp = params.getOrNull(i)
            if (lp != null && (lp.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) {
                canvas.drawColor(android.graphics.Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
            }
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            var x = loc[0].toFloat(); var y = loc[1].toFloat()
            // نافذة في المنتصف لم يُحسب موضعها على الحاسوب: نضعها في المنتصف بأنفسنا
            if (x == 0f && y == 0f && lp != null && (lp.gravity and android.view.Gravity.CENTER) == android.view.Gravity.CENTER && v.width < bmp.width) {
                x = (bmp.width - v.width) / 2f; y = (bmp.height - v.height) / 2f
            }
            canvas.save(); canvas.translate(x, y); v.draw(canvas); canvas.restore()
        }
        return bmp
    }
}
