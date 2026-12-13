package me.weishu.kernelsu.ui.screen.hide

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.weishu.kernelsu.data.model.AppInfo
import me.weishu.kernelsu.ui.util.getRootShell
import me.weishu.kernelsu.ui.viewmodel.SuperUserViewModel

data class ModuleStatus(
    val installed: Boolean,
    val version: String,
    val description: String,
    val disabled: Boolean,
)

data class DenyEntry(val packageName: String, val process: String)

data class HideState(
    val zygisk: Boolean,
    val zygiskNext: ModuleStatus,
    val zygiskAssistant: ModuleStatus,
    val shamiko: ModuleStatus,
    val denylist: List<DenyEntry>,
    val whitelist: Boolean,
)

private fun shellOut(cmd: String): List<String> = try {
    getRootShell().newJob().add(cmd).to(ArrayList<String>(), null).exec().out
} catch (_: Throwable) {
    emptyList()
}

private fun loadModule(path: String): ModuleStatus {
    val lines = shellOut("cat $path/module.prop 2>/dev/null; [ -e $path/disable ] && echo __disabled=1")
    val map = lines.mapNotNull { line ->
        val idx = line.indexOf('=')
        if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
    }.toMap()
    return ModuleStatus(
        installed = map["id"] != null,
        version = map["version"] ?: "-",
        description = map["description"] ?: "",
        disabled = map["__disabled"] != null,
    )
}

private fun loadHideState(): HideState {
    val zygisk = shellOut("magisk --sqlite \"SELECT value FROM settings WHERE key='zygisk';\"")
        .any { it.contains("value=1") }

    val denylist = shellOut("magisk --sqlite \"SELECT package_name,process FROM denylist;\"")
        .mapNotNull { line ->
            val pkg = Regex("package_name=([^|]+)").find(line)?.groupValues?.get(1)?.trim()
            val proc = Regex("process=([^|]+)").find(line)?.groupValues?.get(1)?.trim()
            if (pkg != null) DenyEntry(pkg, proc ?: pkg) else null
        }

    val whitelist = shellOut("[ -e /data/adb/shamiko/whitelist ] && echo 1 || echo 0")
        .any { it.trim() == "1" }

    return HideState(
        zygisk = zygisk,
        zygiskNext = loadModule("/data/adb/modules/zygisksu"),
        zygiskAssistant = loadModule("/data/adb/modules/zygisk-assistant"),
        shamiko = loadModule("/data/adb/modules/zygisk_shamiko"),
        denylist = denylist,
        whitelist = whitelist,
    )
}

private fun addDenyEntry(pkg: String) {
    val esc = pkg.replace("'", "''")
    val ok = shellOut("magisk --denylist add '$esc' && echo __ok").any { it.trim() == "__ok" }
    if (!ok) {
        shellOut("magisk --sqlite \"INSERT OR IGNORE INTO denylist(package_name,process) VALUES('$esc','$esc');\"")
    }
}

private fun removeDenyEntry(entry: DenyEntry) {
    val pkg = entry.packageName.replace("'", "''")
    val proc = entry.process.replace("'", "''")
    val ok = shellOut("magisk --denylist rm '$pkg' '$proc' && echo __ok").any { it.trim() == "__ok" }
    if (!ok) {
        shellOut("magisk --sqlite \"DELETE FROM denylist WHERE package_name='$pkg' AND process='$proc';\"")
    }
}

private fun setWhitelist(enabled: Boolean) {
    if (enabled) {
        shellOut("mkdir -p /data/adb/shamiko && touch /data/adb/shamiko/whitelist")
    } else {
        shellOut("rm -f /data/adb/shamiko/whitelist")
    }
}

// 0 = 不使用（交给其他模块/方式），1 = Zygisk Assistant，2 = Shamiko
private fun setHidingMode(mode: Int) {
    val za = "/data/adb/modules/zygisk-assistant"
    val sh = "/data/adb/modules/zygisk_shamiko"
    when (mode) {
        1 -> {
            shellOut("[ -d $za ] && rm -f $za/disable")
            shellOut("[ -d $sh ] && touch $sh/disable")
        }

        2 -> {
            shellOut("[ -d $sh ] && rm -f $sh/disable")
            shellOut("[ -d $za ] && touch $za/disable")
        }

        else -> {
            shellOut("[ -d $za ] && touch $za/disable")
            shellOut("[ -d $sh ] && touch $sh/disable")
        }
    }
}

@Composable
fun HidePager(bottomInnerPadding: Dp) {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<HideState?>(null) }
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        state = withContext(Dispatchers.IO) { loadHideState() }
    }

    val current = state
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .padding(bottom = bottomInnerPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("隐藏", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { reload++ }) { Text("刷新") }
        }

        val hidingMode = when {
            current?.zygiskAssistant?.installed == true && !current.zygiskAssistant.disabled -> 1
            current?.shamiko?.installed == true && !current.shamiko.disabled -> 2
            else -> 0
        }
        val selectMode: (Int) -> Unit = { mode ->
            scope.launch(Dispatchers.IO) {
                setHidingMode(mode)
                withContext(Dispatchers.Main) { reload++ }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("隐藏方式", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Zygisk Assistant 和 Shamiko 二选一（同时启用会冲突）；也可以都不使用，交给其他模块或方式隐藏。切换后需重启生效。",
                    style = MaterialTheme.typography.bodySmall
                )
                HidingModeRow("Zygisk Assistant", 1, hidingMode, current?.zygiskAssistant, selectMode)
                HidingModeRow("Shamiko", 2, hidingMode, current?.shamiko, selectMode)
                HidingModeRow("不使用（用其他方式隐藏）", 0, hidingMode, null, selectMode)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Zygisk", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Magisk 自带 Zygisk：" + if (current?.zygisk == true) "已开启" else "已关闭",
                    style = MaterialTheme.typography.bodyLarge
                )
                if (current?.zygiskNext?.installed == true) {
                    Text("Zygisk Next ${current.zygiskNext.version}", style = MaterialTheme.typography.bodyLarge)
                    if (current.zygiskNext.description.isNotBlank()) {
                        Text(
                            current.zygiskNext.description,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text("Zygisk Next：未安装", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("隐藏模块", style = MaterialTheme.typography.titleMedium)
                ModuleRow("Zygisk Assistant", current?.zygiskAssistant)
                ModuleRow("Shamiko", current?.shamiko)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Shamiko 白名单模式", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = current?.whitelist == true,
                        onCheckedChange = { checked ->
                            scope.launch(Dispatchers.IO) {
                                setWhitelist(checked)
                                withContext(Dispatchers.Main) { reload++ }
                            }
                        }
                    )
                }
                Text("开启后只对白名单内的应用隐藏 root，重启后生效。", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("DenyList（${current?.denylist?.size ?: 0}）", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { showPicker = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "添加")
                    }
                }
                if (current?.denylist.isNullOrEmpty()) {
                    Text("暂无条目。点右上角 + 添加需要隐藏 root 的应用。", style = MaterialTheme.typography.bodySmall)
                } else {
                    current.denylist.forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.packageName, style = MaterialTheme.typography.bodyMedium)
                                if (entry.process != entry.packageName) {
                                    Text(entry.process, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            IconButton(onClick = {
                                scope.launch(Dispatchers.IO) {
                                    removeDenyEntry(entry)
                                    withContext(Dispatchers.Main) { reload++ }
                                }
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "删除")
                            }
                        }
                    }
                }
            }
        }
    }

    val apps = remember(showPicker) {
        if (showPicker) SuperUserViewModel.apps.filter { !it.special }.sortedBy { it.label } else emptyList()
    }
    if (showPicker) {
        AppPickerDialog(
            apps = apps,
            onDismiss = { showPicker = false },
            onPick = { pkg ->
                scope.launch(Dispatchers.IO) {
                    addDenyEntry(pkg)
                    withContext(Dispatchers.Main) {
                        showPicker = false
                        reload++
                    }
                }
            }
        )
    }
}

@Composable
private fun HidingModeRow(
    title: String,
    value: Int,
    selected: Int,
    status: ModuleStatus?,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(value) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected == value,
            onClick = { onSelect(value) }
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (status != null) {
                Text(
                    when {
                        !status.installed -> "未安装"
                        status.disabled -> "已安装 ${status.version}（已禁用）"
                        else -> "已安装 ${status.version}（启用中）"
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                Text("两个模块都保持禁用", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ModuleRow(name: String, status: ModuleStatus?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "$name：" + when {
                status == null -> "..."
                !status.installed -> "未安装"
                status.disabled -> "已安装 ${status.version}（已禁用）"
                else -> "已安装 ${status.version}"
            },
            style = MaterialTheme.typography.bodyLarge
        )
        if (status != null && status.installed && status.description.isNotBlank()) {
            Text(
                status.description,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<AppInfo>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = apps.filter {
        query.isBlank() ||
            it.label.contains(query, ignoreCase = true) ||
            it.packageName.contains(query, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        title = { Text("选择要隐藏的应用") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("搜索") },
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(filtered) { app ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(app.packageName) }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    )
}
