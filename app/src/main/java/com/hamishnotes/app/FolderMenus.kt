package com.hamishnotes.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** زر سريع في أعلى قائمة المادة أو المجلد. */
class MenuQuick(val icon: Int, val label: String, val onClick: () -> Unit)

/**
 * قائمة المادة أو المجلد: رأس فيه أيقونة المجلد والاسم وعدد المستندات،
 * ثم أزرار سريعة، ثم بقية الأوامر.
 */
@Composable
fun FolderActionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    path: String,
    title: String,
    info: String,
    infoAlert: String? = null,
    quick: List<MenuQuick>,
    items: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = Lib.card,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Lib.line),
        shadowElevation = 14.dp,
        modifier = Modifier.width(330.dp)
    ) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { FolderIcon(AppController.folderColor(path), 32.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildAnnotatedString {
                        append(info)
                        if (infoAlert != null) {
                            append(" · ")
                            withStyle(SpanStyle(color = Lib.exam, fontWeight = FontWeight.Bold)) { append(infoAlert) }
                        }
                    },
                    fontSize = 12.sp, color = Lib.muted, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(Modifier.padding(horizontal = 10.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quick.forEach { q ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Lib.accentSoft.copy(alpha = 0.6f))
                        .clickable { onDismiss(); q.onClick() }.padding(vertical = 10.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PhIcon(q.icon, Lib.text, 20.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(q.label, fontSize = 11.5.sp, color = Lib.text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
        MenuDivider()
        // القائمة تبقى مفتوحة ليُرى اللون في المجلد نفسه
        Text(L("لون المجلد", "Folder color"), fontSize = 12.5.sp, color = Lib.muted, modifier = Modifier.padding(start = 18.dp, top = 4.dp, bottom = 4.dp))
        FolderColorRow(AppController.folderColor(path), Lib.text, Modifier.padding(horizontal = 12.dp)) { AppController.setFolderColor(path, it) }
        Spacer(Modifier.height(4.dp))
        MenuDivider()
        items()
    }
}

@Composable
fun MenuDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp).height(1.dp).background(Lib.line))
}

/** سطر في قائمة المادة أو المجلد. */
@Composable
fun FolderMenuRow(icon: Int, label: String, danger: Boolean = false, hint: String? = null, onClick: () -> Unit) {
    val color = if (danger) DlgColors.danger else Lib.text
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PhIcon(icon, if (danger) DlgColors.danger else Lib.muted, 20.dp)
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 14.5.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (hint != null) {
            Spacer(Modifier.width(10.dp))
            Text(hint, fontSize = 12.sp, color = Lib.muted, maxLines = 1)
        }
    }
}

fun docsCountLabel(n: Int): String = L(
    when {
        n == 1 -> "مستند واحد"
        n == 2 -> "مستندان"
        n in 3..10 -> "$n مستندات"
        else -> "$n مستند"
    },
    "{1} {1|document|documents}", n
)
