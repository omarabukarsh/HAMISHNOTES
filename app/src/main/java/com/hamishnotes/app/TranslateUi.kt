package com.hamishnotes.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties

/*
 * نافذة الترجمة وقائمتا اللغات (لغة التطبيق، ولغات الترجمة).
 */

/** نافذة بحركة التطبيق تبقى كلها فوق لوحة المفاتيح. النقر خارجها يغلقها. */
@Composable
private fun KeyboardDialog(onDismiss: () -> Unit, content: @Composable BoxScope.(close: () -> Unit) -> Unit) {
    OriginDialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { close ->
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }.windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) { content(close) }
    }
}

@Composable
fun TranslateDialog(text: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember { TranslateState(text, scope, MlKitTranslate, TranslatePrefs.target, I18n.lang) { Premium.confirm() } }
    KeyboardDialog(onDismiss) { close -> TranslateCard(state, MlKitTranslate, close) }
}

@Composable
internal fun BoxScope.TranslateCard(s: TranslateState, engine: TranslateEngine, close: () -> Unit) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(0) }
    BoxWithConstraints(Modifier.align(Alignment.Center)) {
        // لوحة المفاتيح مفتوحة على شاشة صغيرة: مسافات أضيق ليبقى كل شيء ظاهرًا
        val tight = maxHeight < 520.dp
        val gap = if (tight) 8.dp else 14.dp
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(if (tight) 8.dp else 20.dp).widthIn(max = 520.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(if (tight) 14.dp else 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tile = if (tight) 32.dp else 44.dp
                Box(Modifier.size(tile).clip(RoundedCornerShape(tile * 0.32f)).background(Lib.accentSoft), contentAlignment = Alignment.Center) {
                    PhIcon(R.drawable.ph_translate, DlgColors.focus, tile / 2)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("ترجمة", "Translate"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
                    if (!tight) Text(
                        L("عدّل النص أو الترجمة، ولا يتغير مستندك", "Edit the text or the translation; your document doesn’t change"),
                        fontSize = 12.5.sp, color = DlgColors.sub
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(DlgColors.secondary).clickable(onClick = close),
                    contentAlignment = Alignment.Center
                ) { PhIcon(R.drawable.ph_close, DlgColors.sub, 16.dp, L("إغلاق", "Close")) }
            }
            Spacer(Modifier.height(gap))
            // النص
            EditBox(
                L("من", "From"), s.from?.let { I18n.nameOf(it) } ?: L("اختر اللغة", "Choose language"), { picking = 1 },
                s.source, s::editSource, Modifier.weight(1f, fill = false), tight,
                action = if (s.canRestore) L("استعادة النص", "Restore text") else null, onAction = s::restore
            )
            Spacer(Modifier.height(if (tight) 6.dp else 10.dp))
            // الترجمة
            val out = s.out
            EditBox(
                L("إلى", "To"), I18n.nameOf(s.to), { picking = 2 },
                out?.text, s::editOut, Modifier.weight(1f, fill = false), tight, faded = s.busy && out?.edited != true, strong = true
            ) {
                val note = @Composable { t: String -> Text(t, fontSize = 13.5.sp, lineHeight = 20.sp, color = DlgColors.text) }
                val down = s.downloading
                when {
                    s.problem != null -> {
                        note(problemText(s.problem!!))
                        if (s.problem != TranslateState.Problem.PREMIUM) {
                            val ask = s.problem == TranslateState.Problem.NEED_LANGUAGE
                            LinkText(if (ask) L("اختر اللغة", "Choose language") else L("إعادة المحاولة", "Try again")) { if (ask) picking = 1 else s.retry() }
                        }
                    }
                    down != null -> Working(L("جارٍ تنزيل ${I18n.nameOf(down)}…", "Downloading {1}…", I18n.nameOf(down)), L("مرة واحدة فقط، ثم تعمل بلا إنترنت", "Only once, then it works offline"))
                    s.busy -> Working(if (out != null) L("تتحدث الترجمة", "Updating translation") else L("جارٍ الترجمة…", "Translating…"))
                    s.outdated -> {
                        Text(L("تغيّر النص، وبقيت الترجمة كما عدّلتها.", "The text changed; your edited translation was kept."), fontSize = 12.5.sp, color = DlgColors.sub)
                        LinkText(L("ترجم من جديد", "Translate again"), s::again)
                    }
                    s.replaced != null -> {
                        Text(L("استُبدلت ترجمتك المعدّلة.", "Your edited translation was replaced."), fontSize = 12.5.sp, color = DlgColors.sub)
                        LinkText(L("تراجع", "Undo"), s::undo)
                    }
                    // نسبة الترجمة إلى Google (شرط استخدام ML Kit للترجمة)
                    out != null -> Text(
                        if (out.edited) L("مترجم بواسطة Google، وعدّلته أنت", "Translated by Google, edited by you") else L("مترجم بواسطة Google", "Translated by Google"),
                        fontSize = 11.5.sp, color = DlgColors.sub
                    )
                }
            }
            Spacer(Modifier.height(if (tight) 10.dp else 18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DlgButton(L("إغلاق", "Close"), primary = false, modifier = Modifier.weight(1f), onClick = close)
                DlgButton(L("نسخ الترجمة", "Copy translation"), primary = true, enabled = s.canCopy, modifier = Modifier.weight(1.4f)) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("MyNotes", s.out?.text.orEmpty()))
                    AppController.say(MsgKind.DONE, L("تم النسخ", "Copied"))
                }
            }
        }
    }
    if (picking == 1) TranslateLanguageSheet(L("لغة النص", "Text language"), s.from, { s.pickFrom(it) }, engine) { picking = 0 }
    if (picking == 2) TranslateLanguageSheet(L("ترجمة إلى", "Translate to"), s.to, { s.pickTo(it) }, engine, except = s.from) { picking = 0 }
}

@Composable
private fun problemText(p: TranslateState.Problem): String = when {
    BuildConfig.TEST_APP -> L("الترجمة غير متاحة في نسخة TEST", "Translation isn’t available in the TEST build")
    p == TranslateState.Problem.DOWNLOAD -> L(
        "تعذر تنزيل حزمة الترجمة. تحتاج اتصالًا بالإنترنت أول مرة، وقد لا تعمل على أجهزة بدون خدمات Google.",
        "Could not download the translation pack. It needs internet the first time and may not work on devices without Google services."
    )
    p == TranslateState.Problem.PREMIUM -> L("الترجمة من مزايا Premium", "Translation is a Premium feature")
    p == TranslateState.Problem.NEED_LANGUAGE -> L("لم نتعرّف على لغة النص. اخترها أنت.", "We couldn’t tell the text’s language. Choose it yourself.")
    else -> L("تعذرت الترجمة", "Translation failed")
}

@Composable
private fun Working(title: String, detail: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = DlgColors.focus)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, fontSize = 13.sp, color = DlgColors.text)
            if (detail != null) Text(detail, fontSize = 12.sp, color = DlgColors.sub)
        }
    }
}

@Composable
private fun LinkText(label: String, onClick: () -> Unit) {
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = DlgColors.focus, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp)
    )
}

/** خانة نص قابل للتعديل: «من/إلى» واللغة فوقه، وسطر حالة تحته. النص الطويل يُمرَّر داخلها. */
@Composable
private fun EditBox(
    side: String, lang: String, onLang: () -> Unit,
    /** null: لا نص بعد. */
    value: String?, onChange: (String) -> Unit,
    modifier: Modifier, tight: Boolean, faded: Boolean = false, strong: Boolean = false,
    action: String? = null, onAction: () -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null
) {
    val shape = RoundedCornerShape(14.dp)
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val alpha by animateFloatAsState(if (faded) 0.45f else 1f, tween(200), label = "faded")
    Column(
        modifier.fillMaxWidth().clip(shape).background(DlgColors.field)
            .border(1.5.dp, if (focused) DlgColors.focus else DlgColors.fieldBorder, shape)
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = if (tight) 6.dp else 10.dp)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(side, fontSize = 12.5.sp, color = DlgColors.sub)
            Spacer(Modifier.width(4.dp))
            Row(
                Modifier.weight(1f, fill = false).clip(RoundedCornerShape(8.dp)).clickable(onClick = onLang).padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(lang, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.focus, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(4.dp))
                PhIcon(R.drawable.ph_caret_down, DlgColors.focus, 13.dp)
            }
            if (action != null) {
                Spacer(Modifier.weight(1f))
                LinkText(action, onAction)
            }
        }
        if (value != null) BasicTextField(
            value, onChange, interactionSource = src,
            textStyle = TextStyle(
                fontSize = if (strong) 16.sp else 15.sp, lineHeight = 25.sp, color = DlgColors.text,
                fontWeight = if (strong) FontWeight.Medium else FontWeight.Normal,
                fontFamily = Fonts.of(value), textDirection = TextDirection.Content
            ),
            cursorBrush = SolidColor(DlgColors.focus),
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = if (tight) 26.dp else 52.dp, max = 220.dp)
                .verticalScroll(rememberScrollState()).alpha(alpha)
                .semantics { contentDescription = side }
        )
        if (footer != null) Column(Modifier.animateContentSize(tween(200)).padding(top = 4.dp)) { footer() }
    }
}

// ---------------------------------------------------------------- قوائم اللغات

/** إطار قائمة اللغات بشكل نافذة «خط الكتابة»: رجوع، وعنوان في الوسط، والقائمة. */
@Composable
private fun LanguageFrame(title: String, onDismiss: () -> Unit, fill: Boolean, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    KeyboardDialog(onDismiss) { close ->
        val shape = RoundedCornerShape(26.dp)
        Column(
            Modifier.padding(vertical = 16.dp).widthIn(max = 560.dp).fillMaxWidth(0.94f)
                .then(if (fill) Modifier.heightIn(max = 760.dp) else Modifier)
                .shadow(18.dp, shape).clip(shape).background(SheetBg)
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    (if (I18n.english) "‹ " else "› ") + L("رجوع", "Back"), fontSize = 16.sp, color = Palette.NavyText,
                    modifier = Modifier.align(Alignment.CenterStart).clip(RoundedCornerShape(10.dp)).clickable(onClick = close)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
                Text(
                    title, fontFamily = Fonts.Display, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 18.sp, color = Palette.TextPrimary, modifier = Modifier.align(Alignment.Center).padding(horizontal = 86.dp)
                )
            }
            content(close)
        }
    }
}

@Composable
private fun LanguageRow(name: String, other: String, selected: Boolean, missing: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(62.dp).background(if (selected) Palette.NavySoft else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name, fontSize = 16.sp, fontFamily = Fonts.of(name), fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Palette.NavyText else Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (other != name) Text(other, fontSize = 12.5.sp, fontFamily = Fonts.of(other), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (missing) PhIcon(R.drawable.ph_download, Muted, 18.dp, L("تُنزَّل عند أول استعمال", "Downloads on first use"))
        if (selected) {
            Spacer(Modifier.width(12.dp))
            PhIcon(R.drawable.ph_check, Palette.NavyText, 20.dp)
        }
    }
}

/** لغة التطبيق: اسم كل لغة كما يكتبه أهلها، وتحته اسمها بلغة التطبيق. */
@Composable
fun AppLanguageSheet(onDismiss: () -> Unit) {
    LanguageFrame(L("لغة التطبيق", "App language"), onDismiss, fill = false) { close ->
        Column(
            Modifier.weight(1f, fill = false).padding(start = 16.dp, end = 16.dp, bottom = 16.dp).clip(RoundedCornerShape(18.dp))
                .background(CardBg).verticalScroll(rememberScrollState())
        ) {
            I18n.all.forEachIndexed { i, l ->
                if (i > 0) RowDividerLine()
                LanguageRow(l.native, I18n.nameOf(l.code), selected = l.code == I18n.lang) {
                    AppController.setLanguage(l.code)
                    close()
                }
            }
        }
    }
}

/** ترتيب لغات الترجمة وبحثها: المختارة أولًا ثم أبجديًا بلغة التطبيق. */
internal fun languageRows(all: List<String>, picked: String?, query: String, only: Set<String>?): List<String> {
    val by = java.text.Collator.getInstance(I18n.locale)
    val q = query.trim().lowercase()
    return all.filter { only == null || it in only }
        .filter { q.isEmpty() || I18n.nameOf(it).lowercase().contains(q) || I18n.nativeOf(it).lowercase().contains(q) }
        .sortedWith { a, b -> if (a == picked) (if (b == picked) 0 else -1) else if (b == picked) 1 else by.compare(I18n.nameOf(a), I18n.nameOf(b)) }
}

/** كل لغات الترجمة مع بحث. */
@Composable
fun TranslateLanguageSheet(
    title: String, picked: String?, onPick: (String) -> Unit, engine: TranslateEngine = MlKitTranslate, except: String? = null, onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf(false) }
    // null: لا نعرف بعد ما نُزّل، فلا تظهر علامة التنزيل
    var ready by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(Unit) { ready = try { engine.downloaded() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (t: Throwable) { null } }
    val all = remember { engine.languages.filter { it != except } }
    val list = remember(query, mine, ready, I18n.lang) { languageRows(all, picked, query, if (mine) ready.orEmpty() else null) }
    LanguageFrame(title, onDismiss, fill = true) { close ->
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (ThemeState.light) Color(0xFFE6E8EC) else Color(0xFF2A2E37)).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhIcon(R.drawable.ph_search, Muted, 17.dp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(L("ابحث عن لغة", "Search languages"), color = Muted, fontSize = 15.sp)
                BasicTextField(
                    query, { query = it }, singleLine = true, cursorBrush = SolidColor(Palette.NavyText),
                    textStyle = TextStyle(fontSize = 15.sp, color = Palette.TextPrimary, fontFamily = Fonts.of(query)), modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to L("الكل", "All"), true to L("المنزّلة", "Downloaded")).forEach { (k, label) ->
                Text(
                    label, fontSize = 14.sp, color = if (mine == k) Color.White else Palette.TextPrimary,
                    fontWeight = if (mine == k) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (mine == k) Palette.Navy else CardBg)
                        .clickable { mine = k }.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
        Text(
            L("تُنزَّل كل لغة مرة واحدة، وبعدها تترجم بلا إنترنت.", "Each language downloads once, then translates offline."),
            fontSize = 12.5.sp, color = Palette.TextSecondary, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
        )
        if (list.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Text(L("لا توجد نتائج", "No results"), color = Muted) }
        } else LazyColumn(
            Modifier.weight(1f, fill = false).padding(start = 16.dp, end = 16.dp, bottom = 16.dp).clip(RoundedCornerShape(18.dp)).background(CardBg)
        ) {
            items(list, key = { it }) { code ->
                LanguageRow(I18n.nameOf(code), I18n.nativeOf(code), selected = code == picked, missing = ready?.contains(code) == false) {
                    onPick(code)
                    close()
                }
                RowDividerLine()
            }
        }
    }
}
