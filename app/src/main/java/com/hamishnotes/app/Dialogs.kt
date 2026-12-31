package com.hamishnotes.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * ألوان النوافذ الصغيرة في الوضعين، مختارة لتباين واضح (النص الخافت ≥ 5:1 على خلفيته).
 */
internal object DlgColors {
    private val L get() = ThemeState.light
    val card get() = if (L) Color(0xFFFFFFFF) else Color(0xFF1A1D23)
    val border get() = if (L) Color(0xFFD8DDE6) else Color(0xFF2C313B)
    val text get() = if (L) Color(0xFF141821) else Color(0xFFEEF1F6)
    val sub get() = if (L) Color(0xFF5B6472) else Color(0xFFA4ADBB)
    val icon get() = if (L) Color(0xFF2B3340) else Color(0xFFE3E7EE)
    val field get() = if (L) Color(0xFFF6F8FB) else Color(0xFF1F2229)
    val fieldBorder get() = if (L) Color(0xFFD8DDE6) else Color(0xFF363C48)
    val focus get() = if (L) Color(0xFF1265DB) else Color(0xFF4D8EF0)
    val placeholder get() = if (L) Color(0xFF5F6878) else Color(0xFF8F98A8)
    val step get() = if (L) Color(0xFFE6EAF1) else Color(0xFF2A2F39)
    val secondary get() = if (L) Color(0xFFEEF1F6) else Color(0xFF2A2F39)
    val secondaryText get() = if (L) Color(0xFF2B3340) else Color(0xFFE3E7EE)
    val primary = Color(0xFF1265DB)
    val danger get() = if (L) Color(0xFFC62828) else Color(0xFFE5534B)
}

/**
 * نافذة صغيرة بتصميم التطبيق: بطاقة بحواف 24 وحد رفيع، رأس بأيقونة خطية بلا خلفية وعنوان وسطر صغير وزر ✕،
 * ثم المحتوى وزرّان كبيران («إلغاء» رمادي والإجراء أزرق).
 */
@Composable
fun AppDialog(
    icon: Int,
    title: String,
    subtitle: String? = null,
    /** null = بلا أزرار سفلية (الاختيار من المحتوى نفسه، والإغلاق من ✕). */
    confirm: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    dismissLabel: String = L("إلغاء", "Cancel"),
    onDismissButton: () -> Unit = onDismiss,
    danger: Boolean = false,
    /** بدل الأيقونة الخطية. */
    leading: (@Composable () -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 440.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leading != null) leading() else PhIcon(icon, DlgColors.icon, 28.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!subtitle.isNullOrEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(subtitle, fontSize = 12.5.sp, color = DlgColors.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(DlgColors.secondary).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { PhIcon(R.drawable.ph_close, DlgColors.sub, 16.dp, L("إغلاق", "Close")) }
            }
            if (content != null) {
                Spacer(Modifier.height(18.dp))
                content()
            }
            if (confirm == null) return@Column
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DlgButton(dismissLabel, primary = false, modifier = Modifier.weight(1f), onClick = onDismissButton)
                DlgButton(confirm, primary = true, enabled = confirmEnabled, danger = danger, modifier = Modifier.weight(1f), onClick = onConfirm)
            }
        }
    }
}

@Composable
fun DlgButton(label: String, primary: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        !primary -> DlgColors.secondary
        danger -> DlgColors.danger
        else -> DlgColors.primary
    }
    Box(
        modifier.height(46.dp).clip(shape).background(if (enabled) bg else bg.copy(alpha = 0.45f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        FitText(
            label, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            color = if (primary) Color.White.copy(alpha = if (enabled) 1f else 0.8f) else DlgColors.secondaryText
        )
    }
}

/** حقل نص بإطار أزرق عند الكتابة، ونص إرشادي داخله. */
@Composable
fun DlgTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    autoFocus: Boolean = true,
    onDone: (() -> Unit)? = null
) {
    val focus = remember { FocusRequester() }
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (tfv.text != value) tfv = TextFieldValue(value, TextRange(value.length))
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value = tfv,
        onValueChange = { tfv = it; onValueChange(it.text) },
        singleLine = true,
        interactionSource = src,
        textStyle = TextStyle(fontSize = 16.sp, color = DlgColors.text),
        cursorBrush = SolidColor(DlgColors.focus),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(shape).background(DlgColors.field)
                    .border(1.5.dp, if (focused) DlgColors.focus else DlgColors.fieldBorder, shape)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                if (tfv.text.isEmpty()) Text(placeholder, fontSize = 16.sp, color = DlgColors.placeholder)
                inner()
            }
        }
    )
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/**
 * رقم بين − و+ يُكتب مباشرة أيضًا (لوحة الأرقام)، ووحدته تحت الحقل.
 * الحدود تُطبَّق بصمت عند الخروج من الحقل أو عند الحفظ.
 */
@Composable
fun DlgNumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    range: IntRange,
    unit: (Int) -> String,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false
) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val focus = remember { FocusRequester() }
    val shape = RoundedCornerShape(14.dp)
    val n = value.toIntOrNull()
    fun bump(d: Int) {
        val cur = (n ?: range.first).coerceIn(range)
        onValueChange((cur + d).coerceIn(range).toString())
    }
    Column(modifier) {
        Text(label, fontSize = 12.5.sp, color = DlgColors.sub, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Row(
            Modifier.fillMaxWidth().clip(shape).background(DlgColors.field)
                .border(1.5.dp, if (focused) DlgColors.focus else DlgColors.fieldBorder, shape)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepBtn("−", enabled = (n ?: range.first) > range.first) { bump(-1) }
            BasicTextField(
                value = value,
                onValueChange = { t -> onValueChange(t.filter { it.isDigit() }.take(3)) },
                singleLine = true,
                interactionSource = src,
                textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(DlgColors.focus),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { f ->
                    // عند الخروج من الحقل: الرقم يُصحَّح إلى الحدود بصمت
                    if (!f.isFocused) {
                        val v = value.toIntOrNull()
                        val fixed = (v ?: range.first).coerceIn(range).toString()
                        if (fixed != value) onValueChange(fixed)
                    }
                }
            )
            StepBtn("+", enabled = (n ?: range.first) < range.last) { bump(1) }
        }
        Text(
            unit(n ?: range.first), fontSize = 12.5.sp, color = DlgColors.sub,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        )
    }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun StepBtn(sign: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(DlgColors.step).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(sign, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = DlgColors.text.copy(alpha = if (enabled) 1f else 0.35f))
    }
}

/** «دقيقة / دقائق» بحسب العدد. */
fun minutesUnit(n: Int): String = L(if (n in 3..10) "دقائق" else "دقيقة", "{1|minute|minutes}", n)
