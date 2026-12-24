package com.hamishnotes.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * نافذة اختيار مجلد بنمط قائمة المادة في «إضافة متعدد»: بحث، ثم «بلا مادة» وشجرة المواد ومجلداتها.
 * الضغط على أي صف يختاره فورًا.
 * selected: المجلد الحالي (تظهر عليه ✓)، أو null إن لم يكن واحدًا.
 * disabled: مجلدات لا يمكن اختيارها (مثل المجلد المنقول نفسه وما بداخله).
 * allowCreate: إن كُتب اسم غير موجود يظهر «إنشاء مادة … والنقل إليها».
 */
@Composable
fun FolderPickDialog(
    title: String,
    subtitle: String,
    selected: String?,
    noneLabel: String,
    allowCreate: Boolean,
    disabled: (String) -> Boolean = { false },
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = AppController
    var query by remember { mutableStateOf("") }
    val collapsed = remember { mutableStateListOf<String>() }
    val shape = RoundedCornerShape(24.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(shape).background(Lib.card).border(1.dp, Lib.line, shape)
                .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp)
        ) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Lib.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.size(2.dp))
            Text(subtitle, fontSize = 13.sp, color = Lib.muted)
            Spacer(Modifier.size(14.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it.replace("/", "") }, singleLine = true,
                placeholder = {
                    Text(
                        if (allowCreate) L("ابحث أو اكتب اسم مادة جديدة…", "Search or type a new subject…") else L("ابحث عن مجلد", "Search folders"),
                        fontSize = 14.sp
                    )
                },
                leadingIcon = { PhIcon(R.drawable.ph_search, Lib.muted, 16.dp) },
                shape = RoundedCornerShape(12.dp),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = Lib.text),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Lib.accent, unfocusedBorderColor = Lib.line,
                    focusedContainerColor = Lib.card, unfocusedContainerColor = Lib.card, cursorColor = Lib.accentDeep
                ),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
            )
            val q = query.trim()
            val tree = c.folderTree()
            val hasKids = remember(tree) { tree.mapNotNull { p -> parentOf(p).takeIf { it.isNotEmpty() } }.toSet() }
            // دون بحث: الشجرة مع إخفاء ما تحت المجلدات المطوية. مع البحث: كل مطابق بمساره الكامل
            val shown = if (q.isEmpty()) tree.filter { p -> collapsed.none { p.startsWith("$it/") } }
            else tree.filter { leafOf(it).contains(q, ignoreCase = true) }
            val canCreate = allowCreate && q.isNotEmpty() && c.folders.none { it.equals(q, ignoreCase = true) }
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (canCreate) item(key = "+create") {
                    PickRow(depth = 0, label = L("إنشاء مادة «$q» والنقل إليها", "Create subject “{1}” and move", q), count = null,
                        selected = false, accent = true, icon = { Icon(Icons.Filled.Add, null, tint = Lib.accentDeep, modifier = Modifier.size(20.dp)) }) {
                        c.addFolder(q)?.let(onPick)
                    }
                }
                if (q.isEmpty()) item(key = "+none") {
                    PickRow(depth = 0, label = noneLabel, count = null, selected = selected == "",
                        icon = { PhIcon(R.drawable.ph_close, Lib.muted, 18.dp) }) { onPick("") }
                }
                items(shown, key = { it }) { p ->
                    val root = '/' !in p
                    val off = disabled(p)
                    PickRow(
                        depth = if (q.isEmpty()) depthOf(p) else 0,
                        label = if (q.isEmpty()) leafOf(p) else folderLabel(p),
                        count = c.countIn(p), selected = selected == p, enabled = !off,
                        expand = if (q.isEmpty() && p in hasKids) (p !in collapsed) else null,
                        onToggle = { if (p in collapsed) collapsed.remove(p) else collapsed.add(p) },
                        icon = {
                            if (root) Image(painterResource(R.drawable.ic_folder_yellow), null, Modifier.size(20.dp))
                            else PhIcon(R.drawable.ph_folder, Lib.accentDeep, 18.dp)
                        }
                    ) { onPick(p) }
                }
                if (shown.isEmpty() && q.isNotEmpty() && !canCreate) item(key = "+empty") {
                    Text(
                        L("لا يوجد مجلد بهذا الاسم", "No folder with this name"), fontSize = 13.sp, color = Lib.muted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(L("إلغاء", "Cancel"), color = Lib.accentDeep, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun PickRow(
    depth: Int, label: String, count: Int?, selected: Boolean,
    enabled: Boolean = true, accent: Boolean = false,
    expand: Boolean? = null, onToggle: () -> Unit = {},
    icon: @Composable () -> Unit, onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(10.dp))
            .background(if (selected) Lib.accentSoft else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = (4 + 20 * depth.coerceAtMost(6)).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // سهم الطي (مكانه محجوز ليبقى كل شيء متحاذيًا)
        Box(
            Modifier.size(24.dp, 32.dp).clip(RoundedCornerShape(6.dp))
                .then(if (expand != null) Modifier.clickable(onClick = onToggle) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            if (expand != null) Icon(
                Icons.Filled.KeyboardArrowDown, null, tint = Lib.muted,
                modifier = Modifier.size(18.dp).rotate(if (expand) 0f else if (I18n.english) -90f else 90f)
            )
        }
        Spacer(Modifier.width(4.dp))
        icon()
        Spacer(Modifier.width(12.dp))
        Text(
            label, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected || accent) FontWeight.Bold else FontWeight.Normal,
            color = if (selected || accent) Lib.accentDeep else Lib.text, modifier = Modifier.weight(1f)
        )
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text("$count", fontSize = 13.sp, color = Lib.muted)
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            PhIcon(R.drawable.ph_check, Lib.accentDeep, 16.dp)
        }
    }
}
