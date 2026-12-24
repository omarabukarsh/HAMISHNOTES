package com.hamishnotes.app

import android.content.pm.PackageManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** نوافذ القفل: تعيين الرمز، وفتح مستند مقفل بالرمز أو البصمة أو الوجه. */
@Composable
fun LockDialogs() {
    val c = AppController
    c.setPinFor?.let { id -> SetPinDialog(id) }
    c.unlockRequest?.let { id -> UnlockDialog(id) }
}

private object LockColors {
    private val L get() = ThemeState.light
    val accent get() = if (L) Color(0xFF1265DB) else Color(0xFF4D8EF5)
    val soft get() = if (L) Color(0xFFE3ECFB) else Color(0xFF12264A)
    val deep get() = if (L) Color(0xFF0E52B4) else Color(0xFF7FB0FF)
    val ok get() = if (L) Color(0xFF1E8E5A) else Color(0xFF4CC38A)
}

/** إطار نوافذ القفل: مربع القفل والعنوان، ثم المحتوى، ثم الزران. */
@Composable
private fun LockShell(
    title: String,
    subtitle: String,
    confirm: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(20.dp).widthIn(max = 440.dp).fillMaxWidth()
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .verticalScroll(rememberScrollState())
                .padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(LockColors.soft),
                    contentAlignment = Alignment.Center
                ) { PhIcon(R.drawable.ph_lock, LockColors.deep, 22.dp) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(subtitle, fontSize = 12.5.sp, color = DlgColors.sub, lineHeight = 18.sp)
                }
            }
            content()
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DlgButton(L("إلغاء", "Cancel"), primary = false, modifier = Modifier.weight(1f), onClick = onDismiss)
                DlgButton(confirm, primary = true, enabled = confirmEnabled, modifier = Modifier.weight(1f), onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DlgColors.sub,
        modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 6.dp)
    )
}

/** حقل الرمز: نقاط بدل الأرقام، وزر العين لإظهارها. */
@Composable
private fun PinDots(
    value: String,
    onChange: (String) -> Unit,
    error: Boolean = false,
    shake: Float = 0f,
    focus: FocusRequester? = null,
    onDone: (() -> Unit)? = null
) {
    var show by remember { mutableStateOf(false) }
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    val borderColor = when {
        error -> DlgColors.danger
        focused -> DlgColors.focus
        else -> DlgColors.fieldBorder
    }
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.filter { ch -> ch.isDigit() }.take(8)) },
        singleLine = true,
        interactionSource = src,
        textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.Transparent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth().offset { IntOffset(shake.roundToInt(), 0) }
            .let { if (focus != null) it.focusRequester(focus) else it },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().clip(shape).background(DlgColors.field).border(1.5.dp, borderColor, shape)
                    .padding(start = 14.dp, end = 6.dp).height(50.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (show) {
                        Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, letterSpacing = 4.sp)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(8) { k ->
                                val filled = k < value.length
                                Box(
                                    Modifier.size(12.dp).clip(CircleShape)
                                        .background(if (filled) DlgColors.text else Color.Transparent)
                                        .border(1.5.dp, if (filled) DlgColors.text else DlgColors.fieldBorder, CircleShape)
                                )
                            }
                        }
                    }
                    Box(Modifier.size(1.dp)) { inner() }
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { show = !show },
                    contentAlignment = Alignment.Center
                ) {
                    PhIcon(R.drawable.ph_eye, if (show) DlgColors.focus else DlgColors.sub, 20.dp, L("إظهار الرمز", "Show PIN"))
                }
            }
        }
    )
}

@Composable
private fun SetPinDialog(id: String) {
    val c = AppController
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    val ok = p1.length in 4..8 && p1 == p2
    val mismatch = p2.isNotEmpty() && p2.length >= p1.length && p1 != p2
    val f1 = remember { FocusRequester() }
    val f2 = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f1.requestFocus() } }
    fun save() {
        if (!ok) return
        c.setPin(p1)
        c.setPinFor = null
        if (id.isNotEmpty()) c.toggleLock(id) else c.say(MsgKind.DONE, L("تم تغيير الرمز", "PIN changed"))
    }
    LockShell(
        title = L("تعيين رمز القفل", "Set a lock PIN"),
        subtitle = L(
            "من 4 إلى 8 أرقام. رمز واحد لكل المستندات المقفلة، ويمكن استعمال البصمة أيضًا.",
            "4–8 digits. One PIN for all locked documents; your fingerprint works too."
        ),
        confirm = if (id.isNotEmpty()) L("حفظ وقفل", "Save and lock") else L("حفظ", "Save"),
        confirmEnabled = ok,
        onConfirm = { save() },
        onDismiss = { c.setPinFor = null }
    ) {
        FieldLabel(L("الرمز", "PIN"))
        PinDots(p1, { p1 = it }, focus = f1, onDone = { runCatching { f2.requestFocus() } })
        FieldLabel(L("أعد كتابة الرمز", "Repeat PIN"))
        PinDots(p2, { p2 = it }, error = mismatch, focus = f2, onDone = { save() })
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp, end = 2.dp)) {
            Text(
                if (p1.isEmpty()) L("4 إلى 8 أرقام", "4–8 digits") else L("${p1.length} أرقام", "{1} digits", p1.length),
                fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.weight(1f)
            )
            when {
                ok -> Text(L("✓ الرمزان متطابقان", "✓ PINs match"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LockColors.ok)
                mismatch -> Text(L("الرمزان غير متطابقين", "PINs don't match"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DlgColors.danger)
            }
        }
    }
}

private enum class BioState { READY, SCANNING, SUCCESS, ERROR }

@Composable
private fun UnlockDialog(id: String) {
    val c = AppController
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = c.library.firstOrNull { it.id == id }?.name ?: ""
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val pinShake = remember { Animatable(0f) }
    val activity = ctx as? FragmentActivity
    val canBio = remember {
        activity != null && BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }
    // الوجه فقط إن لم يكن في الجهاز حساس بصمة
    val face = remember {
        val pm = ctx.packageManager
        !pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) &&
            Build.VERSION.SDK_INT >= 29 && pm.hasSystemFeature(PackageManager.FEATURE_FACE)
    }
    var state by remember { mutableStateOf(BioState.READY) }
    var note by remember { mutableStateOf<String?>(null) }
    var errorTick by remember { mutableIntStateOf(0) }

    fun granted() {
        if (c.unlockRequest != id) return
        c.unlockGranted()
    }

    fun bio() {
        val act = activity ?: return
        if (!canBio) return
        note = null
        state = BioState.SCANNING
        val prompt = BiometricPrompt(act, ContextCompat.getMainExecutor(act), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                state = BioState.SUCCESS
                scope.launch {
                    delay(550)
                    granted()
                }
            }

            override fun onAuthenticationFailed() {
                // إصبع أو وجه غير معروف: النظام يبقى ينتظر محاولة أخرى
                state = BioState.ERROR
                errorTick++
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                state = BioState.READY
                note = when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED -> null
                    else -> errString.toString()
                }
            }
        })
        runCatching {
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(if (c.unlockPurpose == 2) L("تغيير رمز القفل", "Change lock PIN") else L("فتح «$name»", "Open “{1}”", name))
                    .setNegativeButtonText(L("استعمال الرمز", "Use PIN"))
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    .build()
            )
        }.onFailure {
            state = BioState.READY
            note = it.message
        }
    }

    fun tryPin() {
        if (pin.length < 4) return
        if (c.checkPin(pin)) {
            state = BioState.SUCCESS
            scope.launch {
                delay(350)
                granted()
            }
        } else {
            wrong = true
            scope.launch {
                for (x in listOf(14f, -12f, 9f, -6f, 3f, 0f)) pinShake.animateTo(x, tween(45))
            }
        }
    }

    // بعد محاولة فاشلة تعود الحركة إلى المسح
    LaunchedEffect(errorTick) {
        if (errorTick > 0) {
            delay(900)
            if (state == BioState.ERROR) state = BioState.SCANNING
        }
    }
    LaunchedEffect(id) {
        delay(250)
        bio()
    }

    val purpose = c.unlockPurpose
    LockShell(
        title = when (purpose) {
            2 -> L("الرمز الحالي", "Current PIN")
            1 -> L("إلغاء قفل «$name»", "Remove the lock from “{1}”", name)
            else -> L("«$name» مقفل", "“{1}” is locked", name)
        },
        subtitle = when {
            purpose == 2 -> L("تحقق من نفسك قبل تعيين رمز جديد", "Confirm it’s you before setting a new PIN")
            !canBio -> L("اكتب رمز القفل لفتحه", "Enter your PIN to open it")
            face -> L("افتحه بوجهك أو اكتب رمز القفل", "Use face unlock or enter your PIN")
            else -> L("افتحه ببصمتك أو اكتب رمز القفل", "Use your fingerprint or enter your PIN")
        },
        confirm = if (purpose == 0) L("فتح", "Open") else L("متابعة", "Continue"),
        confirmEnabled = pin.length >= 4,
        onConfirm = { tryPin() },
        onDismiss = {
            c.unlockRequest = null
            c.unlockPurpose = 0
        }
    ) {
        if (canBio) {
            Spacer(Modifier.height(30.dp))
            BioSensor(state, face, errorTick, Modifier.align(Alignment.CenterHorizontally)) {
                if (state == BioState.READY || state == BioState.ERROR) bio()
            }
            Spacer(Modifier.height(26.dp))
            val (t, s) = when (state) {
                BioState.SUCCESS -> L("تم فتح القفل", "Unlocked") to L("جارٍ الفتح…", "Opening…")
                BioState.ERROR -> L("حاول مرة أخرى", "Try again") to
                    (if (face) L("لم يُتعرف على الوجه", "Face not recognized") else L("لم يُتعرف على البصمة", "Fingerprint not recognized"))
                BioState.SCANNING -> (if (face) L("انظر إلى الشاشة", "Look at the screen") else L("ضع إصبعك على حساس البصمة", "Touch the fingerprint sensor")) to
                    (if (face) L("أمسك الجهاز أمام وجهك", "Hold your device in front of your face") else L("الحساس في جهازك (غالبًا زر التشغيل)", "The sensor is on your device (usually the power button)"))
                BioState.READY -> (if (face) L("اضغط الدائرة لفتحه بوجهك", "Tap the circle to use face unlock") else L("اضغط الدائرة لاستعمال البصمة", "Tap the circle to use your fingerprint")) to
                    (note ?: L("أو اكتب الرمز في الأسفل", "Or enter your PIN below"))
            }
            Text(t, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = DlgColors.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(3.dp))
            Text(s, fontSize = 12.sp, color = DlgColors.sub, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(1.dp).background(DlgColors.border))
                Text(L("أو اكتب الرمز", "or enter your PIN"), fontSize = 12.sp, color = DlgColors.sub, modifier = Modifier.padding(horizontal = 10.dp))
                Box(Modifier.weight(1f).height(1.dp).background(DlgColors.border))
            }
        } else {
            FieldLabel(L("الرمز", "PIN"))
        }
        PinDots(pin, {
            pin = it
            wrong = false
        }, error = wrong, shake = pinShake.value, onDone = { tryPin() })
        if (wrong) {
            Text(
                L("الرمز غير صحيح", "Wrong PIN"), color = DlgColors.danger, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp)
            )
        }
    }
}

/** دائرة البصمة أو الوجه المتحركة: نبض الحلقات، وخط المسح، و✓ عند النجاح، واهتزاز عند الخطأ. */
@Composable
private fun BioSensor(state: BioState, face: Boolean, errorTick: Int, modifier: Modifier, onTap: () -> Unit) {
    val tr = rememberInfiniteTransition(label = "bio")
    val pulse by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
    val scan by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Reverse), label = "scan")
    val shake = remember { Animatable(0f) }
    LaunchedEffect(errorTick) {
        if (errorTick > 0) for (x in listOf(10f, -9f, 7f, -5f, 3f, 0f)) shake.animateTo(x, tween(50))
    }
    val tint = when (state) {
        BioState.SUCCESS -> LockColors.ok
        BioState.ERROR -> DlgColors.danger
        else -> LockColors.accent
    }
    val fill = when (state) {
        BioState.SUCCESS -> LockColors.ok.copy(alpha = 0.16f)
        BioState.ERROR -> DlgColors.danger.copy(alpha = 0.14f)
        else -> LockColors.soft
    }
    val active = state == BioState.SCANNING || state == BioState.READY
    Box(
        modifier.size(160.dp).offset { IntOffset(shake.value.roundToInt(), 0) }
            .drawBehind {
                val r0 = 60.dp.toPx()
                // حلقتان ثابتتان خفيفتان
                drawCircle(tint.copy(alpha = 0.35f), r0 + 10.dp.toPx(), style = Stroke(2.dp.toPx()))
                drawCircle(tint.copy(alpha = 0.15f), r0 + 22.dp.toPx(), style = Stroke(2.dp.toPx()))
                // حلقة تنبض نحو الخارج
                if (active) {
                    val r = r0 + pulse * 22.dp.toPx()
                    drawCircle(tint.copy(alpha = 0.45f * (1f - pulse)), r, style = Stroke(3.dp.toPx()))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(120.dp).clip(CircleShape).background(fill).clickable(onClick = onTap),
            contentAlignment = Alignment.Center
        ) {
            if (state == BioState.SUCCESS) {
                PhIcon(R.drawable.ph_check, tint, 56.dp)
            } else {
                PhIcon(if (face) R.drawable.ph_face_scan else R.drawable.ph_fingerprint, tint, 58.dp, L("البصمة", "Fingerprint"))
            }
            if (state == BioState.SCANNING) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(3.dp)
                        .offset { IntOffset(0, ((scan - 0.5f) * 70.dp.toPx()).roundToInt()) }
                        .drawBehind {
                            drawRoundRect(tint, cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                            drawRoundRect(tint.copy(alpha = 0.25f), topLeft = Offset(0f, -3.dp.toPx()), size = size.copy(height = size.height + 6.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                        }
                )
            }
        }
    }
}
