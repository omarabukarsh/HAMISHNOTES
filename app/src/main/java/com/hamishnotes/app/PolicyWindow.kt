package com.hamishnotes.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties

/** سطر في قسم من السياسة: نقطة لها عنوان قصير أو بلا عنوان، أو فقرة عادية. */
internal class PolicyLine(val bullet: Boolean, val label: String?, val text: String)

internal class PolicySection(val number: String, val title: String, val lines: List<PolicyLine>)

/** نص السياسة مقسّمًا للعرض: التاريخ، والخلاصة (إن وُجدت)، والأقسام المرقّمة. النص نفسه لا يتغير. */
internal class PolicyDoc(val updated: String, val summary: PolicySection?, val sections: List<PolicySection>)

private val numbered = Regex("""^(\d+)\. (.+)$""")
private val boldLead = Regex("""^\*\*(.+?)[.:]?\*\*\s*(.+)$""")
private val colonLead = Regex("""^([^:]{2,60}): (.+)$""")

internal fun parsePolicy(text: String): PolicyDoc {
    var updated = ""
    var summary: PolicySection? = null
    val sections = ArrayList<PolicySection>()
    text.split("\n\n").forEachIndexed { i, block ->
        val rows = block.split("\n").filter { it.isNotBlank() }
        if (rows.isEmpty()) return@forEachIndexed
        val head = numbered.find(rows[0])
        val body = rows.drop(1).map(::policyLine)
        when {
            head != null -> sections.add(PolicySection(head.groupValues[1], head.groupValues[2], body))
            // سطر «آخر تحديث» يأتي بعد العنوان مباشرة، والخلاصة قسم بلا رقم
            i > 0 && updated.isEmpty() -> updated = rows[0]
            i > 0 && sections.isEmpty() -> summary = PolicySection("", rows[0], body)
            // فقرة بعد سطر فارغ داخل القسم نفسه: تتمة له
            sections.isNotEmpty() -> sections[sections.lastIndex] =
                sections.last().let { PolicySection(it.number, it.title, it.lines + rows.map(::policyLine)) }
        }
    }
    return PolicyDoc(updated, summary, sections)
}

private fun policyLine(raw: String): PolicyLine {
    val bullet = raw.startsWith("• ")
    val t = raw.removePrefix("• ")
    val m = if (bullet) boldLead.find(t) ?: colonLead.find(t) else null
    return if (m != null) PolicyLine(true, m.groupValues[1], m.groupValues[2].replaceFirstChar { it.uppercaseChar() })
    else PolicyLine(bullet, null, t)
}

private val linkIn = Regex("""https://[^\s)،]+|[\w.]+@[\w.]+\.\w+""")

/** الروابط والبريد داخل النص تُفتح بنقرة. */
private fun linked(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    linkIn.findAll(text).forEach { m ->
        val v = m.value.trimEnd('.')
        append(text.substring(at, m.range.first))
        withLink(
            LinkAnnotation.Url(
                if ('@' in v) "mailto:$v" else v,
                TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
            )
        ) { append(v) }
        at = m.range.first + v.length
    }
    append(text.substring(at))
}

internal enum class PolicyTab { PRIVACY, TERMS, LICENSES }

private object PolicyColors {
    val accent get() = if (ThemeState.light) Color(0xFF1265DB) else Color(0xFF7FB0FF)
    val tint get() = if (ThemeState.light) Color(0xFFE3EDFB) else Color(0xFF24334D)
    val tabOn get() = if (ThemeState.light) Color.White else Color(0xFF363C48)
}

@Composable
fun PrivacyDialog(onDismiss: () -> Unit) = PolicyWindow(PolicyTab.PRIVACY, onDismiss)

@Composable
fun TermsDialog(onDismiss: () -> Unit) = PolicyWindow(PolicyTab.TERMS, onDismiss)

/** نافذة «السياسات والتراخيص»: ثلاثة تبويبات (الخصوصية، الشروط، التراخيص) تُفتح على التبويب المطلوب. */
@Composable
internal fun PolicyWindow(start: PolicyTab, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf(start) }
    var license by remember { mutableStateOf<OssItem?>(null) }
    val privacy = remember { parsePolicy(privacyText()) }
    val terms = remember { parsePolicy(termsText()) }
    PolicyCard(
        title = L("السياسات والتراخيص", "Policies and licenses"),
        subtitle = if (tab == PolicyTab.TERMS) terms.updated else privacy.updated,
        icon = R.drawable.ph_lock, onDismiss = onDismiss
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DlgColors.secondary).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(
                PolicyTab.PRIVACY to L("الخصوصية", "Privacy"),
                PolicyTab.TERMS to L("الشروط", "Terms"),
                PolicyTab.LICENSES to L("التراخيص", "Licenses")
            ).forEach { (k, name) ->
                val on = k == tab
                val shape = RoundedCornerShape(11.dp)
                Box(
                    Modifier.weight(1f).then(if (on) Modifier.shadow(1.dp, shape) else Modifier).clip(shape)
                        .background(if (on) PolicyColors.tabOn else Color.Transparent)
                        .clickable(role = Role.Tab) { tab = k }.heightIn(min = 40.dp).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (on) PolicyColors.accent else DlgColors.sub, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f)) {
            key(tab) {
                when (tab) {
                    PolicyTab.PRIVACY -> PolicySections(privacy)
                    PolicyTab.TERMS -> PolicySections(terms)
                    PolicyTab.LICENSES -> LicenseList { license = it }
                }
            }
        }
    }
    license?.let { item -> LicenseText(item) { license = null } }
}

/** بطاقة النافذة: رأس بأيقونة وعنوان وسطر صغير وزر إغلاق، بحجم ثابت كي لا تقفز بين التبويبات. */
@Composable
private fun PolicyCard(
    title: String, subtitle: String, icon: Int, onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    OriginDialog(onDismiss = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) { close ->
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.padding(16.dp).widthIn(max = 580.dp).fillMaxWidth().heightIn(max = 860.dp).fillMaxHeight(0.9f)
                .shadow(18.dp, shape).clip(shape).background(DlgColors.card).border(1.dp, DlgColors.border, shape)
                .padding(start = 20.dp, end = 20.dp, top = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhIcon(icon, DlgColors.icon, 27.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, fontSize = 12.5.sp, color = DlgColors.sub)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(DlgColors.secondary).clickable(onClick = close),
                    contentAlignment = Alignment.Center
                ) { PhIcon(R.drawable.ph_close, DlgColors.sub, 16.dp, L("إغلاق", "Close")) }
            }
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
private fun PolicySections(doc: PolicyDoc) {
    val open = remember { mutableStateMapOf<String, Boolean>() }
    LazyColumn(
        Modifier.fillMaxWidth().fillMaxHeight(), state = rememberLazyListState(),
        contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        doc.summary?.let { s ->
            item {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(16.dp)).background(PolicyColors.tint)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(s.title, Modifier.semantics { heading() }, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
                    s.lines.forEach { l ->
                        Row {
                            PhIcon(R.drawable.ph_check_circle, PolicyColors.accent, 19.dp, modifier = Modifier.padding(top = 1.dp))
                            Spacer(Modifier.width(9.dp))
                            Text(l.text, Modifier.weight(1f), fontSize = 14.5.sp, lineHeight = 22.sp, color = DlgColors.text)
                        }
                    }
                }
            }
        }
        items(doc.sections, key = { it.number }) { s ->
            val on = open[s.number] == true
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(DlgColors.field).border(1.dp, DlgColors.border, shape)) {
                val state = if (on) L("مفتوح", "Expanded") else L("مغلق", "Collapsed")
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { open[s.number] = !on }
                        .semantics { stateDescription = state }
                        .heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(27.dp).clip(RoundedCornerShape(9.dp)).background(PolicyColors.tint), contentAlignment = Alignment.Center) {
                        Text(s.number, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = PolicyColors.accent)
                    }
                    Spacer(Modifier.width(11.dp))
                    Text(s.title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
                    Spacer(Modifier.width(8.dp))
                    PhIcon(if (on) R.drawable.ph_caret_up else R.drawable.ph_caret_down, DlgColors.sub, 16.dp)
                }
                AnimatedVisibility(on, enter = Motion.barEnter, exit = Motion.barExit) {
                    Column(
                        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 15.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) { s.lines.forEach { PolicyLineView(it) } }
                }
            }
        }
    }
}

@Composable
private fun PolicyLineView(l: PolicyLine) {
    Row {
        if (l.bullet) {
            Box(Modifier.padding(top = 9.dp).size(6.dp).background(PolicyColors.accent, CircleShape))
            Spacer(Modifier.width(9.dp))
        }
        Column(Modifier.weight(1f)) {
            if (l.label != null) Text(l.label, fontSize = 14.5.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
            Text(linked(l.text, PolicyColors.accent), fontSize = 14.5.sp, lineHeight = 24.sp, color = DlgColors.sub)
        }
    }
}

@Composable
private fun LicenseList(onOpen: (OssItem) -> Unit) {
    Column(Modifier.fillMaxWidth().fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
        // الاسم نفسه الذي تشير إليه شروط الاستخدام
        Text(L("تراخيص المكتبات المفتوحة", "Open-source licenses"), Modifier.semantics { heading() },
            fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = DlgColors.text)
        Spacer(Modifier.height(4.dp))
        Text(
            L("بُني التطبيق بهذه المكوّنات. انقر على أي منها لقراءة نص رخصته كاملًا.",
                "The app is built with these components. Tap one to read its full license."),
            fontSize = 14.sp, lineHeight = 21.sp, color = DlgColors.sub
        )
        listOf(
            OssItem.Kind.TOOL to L("المكتبات والأدوات", "Libraries and tools"),
            OssItem.Kind.MODEL to L("نماذج القراءة", "Reading models"),
            OssItem.Kind.FONT to L("الخطوط", "Fonts")
        ).forEach { (kind, name) ->
            Text(name, Modifier.padding(start = 2.dp, end = 2.dp, top = 16.dp, bottom = 7.dp).semantics { heading() },
                fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = PolicyColors.accent)
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(DlgColors.field).border(1.dp, DlgColors.border, shape)) {
                ossItems.filter { it.kind == kind }.forEachIndexed { i, item ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(DlgColors.border))
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = item.asset != null) { onOpen(item) }
                            .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = DlgColors.text)
                            // ما لا نص لرخصته هنا (ML Kit) تظهر شروطه كاملة في السطر
                            Text(if (item.asset == null) item.owner + " · " + item.license else item.owner, fontSize = 12.sp, lineHeight = 17.sp, color = DlgColors.sub)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            item.badge, Modifier.clip(RoundedCornerShape(8.dp)).background(DlgColors.secondary).padding(horizontal = 9.dp, vertical = 5.dp),
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DlgColors.secondaryText, maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/** النص الكامل للرخصة (إنجليزي دائمًا، فاتجاهه من اليسار). */
@Composable
private fun LicenseText(item: OssItem, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val txt = remember(item) {
        try {
            ctx.assets.open("licenses/" + item.asset).bufferedReader().use { it.readText() }
        } catch (t: Throwable) {
            item.license
        }
    }
    PolicyCard(title = item.name, subtitle = item.license, icon = R.drawable.ph_note, onDismiss = onDismiss) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                txt, Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, color = DlgColors.text, textAlign = TextAlign.Left
            )
        }
    }
}
