// نقطة دخول نسخة iPad: تقابل MainActivity في أندرويد. يستدعيها كود Swift في ipad/iosApp.
package com.hamishnotes.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.ComposeUIViewController
import android.net.Uri
import platform.Foundation.NSURL
import platform.UIKit.UIViewController

/** نشاط واحد ثابت (بعض الدوال تطلب Activity، مثل الشراء وتسجيل الدخول). */
object IosActivity : android.app.Activity()

private var started = false

fun appLaunched() {
    if (started) return
    started = true
    val ctx = IosPlatform.appContext
    AppController.initialize(ctx)
    Premium.init(ctx)
}

fun appBackgrounded() {
    AppController.setVisible(false)
    AppController.flush()
}

fun appForegrounded() {
    AppController.setVisible(true)
    Premium.attach(IosActivity)
    Premium.evaluate()
}

/** ملف PDF فُتح من تطبيق آخر («فتح في هامش»). */
fun openExternalFile(url: NSURL) {
    val path = url.path ?: return
    val access = url.startAccessingSecurityScopedResource()
    try {
        val dir = java.io.File(IosPlatform.cacheDir, "inbox/" + platform.Foundation.NSUUID().UUIDString).apply { mkdirs() }
        val dst = java.io.File(dir, path.substringAfterLast('/'))
        java.io.File(path).copyTo(dst, true)
        val u = Uri.fromFile(dst)
        IosPlatform.pickedNames[u.toString()] = dst.name
        AppController.openExternal(u, IosPlatform.mimeOf(u))
    } catch (t: Throwable) {
    } finally {
        if (access) url.stopAccessingSecurityScopedResource()
    }
}

@Suppress("FunctionName")
fun MainViewController(): UIViewController {
    appLaunched()
    appForegrounded()
    return ComposeUIViewController {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * UiPrefs.textScale)) {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    // مكان كل لمسة (لتخرج النوافذ منه، كما تسجله MainActivity في أندرويد)
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            e.changes.firstOrNull()?.let { TouchOrigin.record(it.position.x, it.position.y) }
                        }
                    }
                }
            ) {
                MyNotesTheme { MyNotesApp() }
            }
        }
    }
}
