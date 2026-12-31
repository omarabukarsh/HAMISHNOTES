package com.hamishnotes.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** أكثر من هذا: سؤال واحد قبل فتحها كلها. */
internal const val OPEN_ASK = 10

/** ما يفتحه زر «فتح» في التحديد. [docs]: كل المستندات بترتيب فتحها، ومنها ما بداخل [paths] ومجلداتها الفرعية. */
internal class OpenPlan(val paths: List<String>, val loose: Int, val docs: List<DocEntry>, val locked: Int, private val tabsOn: Boolean) {
    val ids: List<String> get() = docs.map { it.id }
    val opens: Int get() = docs.size - locked
    val needsTabs: Boolean get() = !tabsOn && opens > 1
    val many: Boolean get() = opens > OPEN_ASK

    /** لا شيء يُفتح منها: رسالة تكفي. */
    val asks: Boolean get() = opens > 0 && (paths.isNotEmpty() || needsTabs || many)

    companion object {
        fun of(paths: List<String>, loose: List<DocEntry>, sort: (List<DocEntry>) -> List<DocEntry>): OpenPlan {
            val c = AppController
            val docs = (paths.flatMap { p -> sort(c.library.filter { inFolder(it.folder, p) }) } + sort(loose)).distinctBy { it.id }
            return OpenPlan(paths, loose.size, docs, docs.count { c.isLockedNow(it.id) }, c.openAsTabs)
        }
    }
}

/** أسطر المواضيع في النافذة قبل «وغيرها». */
private const val PATH_LINES = 4

/** سؤال قبل الفتح: عدد كبير، أو مواضيع لا يظهر عدد ما بداخلها، أو التبويبات مطفأة. */
@Composable
internal fun OpenManyDialog(plan: OpenPlan, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val n = plan.opens
    val names = plan.paths.map { it.substringAfterLast('/') }
    AppDialog(
        icon = if (plan.needsTabs) R.drawable.ph_pages else R.drawable.ph_book,
        title = if (plan.needsTabs) L("تشغيل التبويبات؟", "Turn on tabs?") else L("فتح ${docsCountLabel(n)}؟", "Open {1} {1|document|documents}?", n),
        subtitle = when {
            plan.needsTabs -> L("اخترت ${docsCountLabel(n)}", "You chose {1} {1|document|documents}", n)
            plan.paths.isEmpty() -> L("كل مستند في تبويب", "Each one opens in its own tab")
            plan.loose == 0 && names.size == 1 -> L("كل ما بداخل ${names[0]}", "Everything inside {1}", names[0])
            plan.loose == 0 && names.size == 2 -> L("كل ما بداخل ${names[0]} و${names[1]}", "Everything inside {1} and {2}", names[0], names[1])
            else -> L("كل ما بداخل المحدد", "Everything inside what you selected")
        },
        confirm = if (plan.needsTabs) L("تشغيل وفتح", "Turn on and open") else L("فتح $n", "Open {1}", n),
        onConfirm = onOpen, onDismiss = onDismiss
    ) {
        if (plan.needsTabs) Text(
            L(
                "فتحها معًا يحتاج «فتح المستندات في تبويبات»، وهو مطفأ الآن. يمكنك إطفاؤه لاحقًا من الإعدادات.",
                "Opening them together needs “Open documents as tabs”, which is off now. You can turn it off again in Settings."
            ),
            fontSize = 14.sp, lineHeight = 20.sp, color = DlgColors.text, modifier = Modifier.padding(bottom = if (plan.paths.isNotEmpty() || plan.locked > 0 || plan.many) 8.dp else 0.dp)
        )
        plan.paths.take(PATH_LINES).forEachIndexed { i, p ->
            val inside = plan.docs.filter { inFolder(it.folder, p) }
            OpenLine(
                R.drawable.ph_folder,
                if (inside.any { it.folder != p }) L("${names[i]}: ${docsCountLabel(inside.size)} مع مجلداته", "{1}: {2} {2|document|documents}, with the folders in it", names[i], inside.size)
                else L("${names[i]}: ${docsCountLabel(inside.size)}", "{1}: {2} {2|document|documents}", names[i], inside.size)
            )
        }
        val more = plan.paths.size - PATH_LINES
        if (more > 0) OpenLine(R.drawable.ph_folder, L("و$more غيرها", "And {1} more", more))
        if (plan.paths.isNotEmpty() && plan.loose > 0)
            OpenLine(R.drawable.ph_book, L("${docsCountLabel(plan.loose)} محددة وحدها", "{1} {1|document|documents} selected separately", plan.loose))
        if (plan.many) {
            OpenLine(R.drawable.ph_play, L("الأول يُفتح الآن", "The first one opens now"))
            OpenLine(R.drawable.ph_clock, L("والبقية تُحمَّل حين تضغط تبويبها", "The others load when you tap their tab"))
        }
        if (plan.locked > 0) OpenLine(R.drawable.ph_lock, L("${plan.locked} مقفل لن يُفتح", "{1} locked {1|document is|documents are} left out", plan.locked))
    }
}

@Composable
private fun OpenLine(icon: Int, text: String) = Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    PhIcon(icon, DlgColors.sub, 20.dp)
    Spacer(Modifier.width(12.dp))
    Text(text, fontSize = 14.sp, color = DlgColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
