package com.rebatchname.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { Folder, Config, Result }
enum class Mode { Manual, AutoPad, Append }

class AppState {
    var uri by mutableStateOf<Uri?>(null)
    var files by mutableStateOf<List<FileEntry>>(emptyList())
    var selected by mutableStateOf<Set<String>>(emptySet())
    var screen by mutableStateOf(Screen.Folder)

    var mode by mutableStateOf(Mode.Manual)
    var template by mutableStateOf(ManualTemplate.XXX_N)
    var prefix by mutableStateOf("")
    var suffix by mutableStateOf("")
    var startText by mutableStateOf("1")
    var extraDigit by mutableStateOf(true)
    var appendFront by mutableStateOf("")
    var appendBack by mutableStateOf("")

    var autoPadPlan by mutableStateOf<AutoPadResult?>(null)
    var selectedGroup by mutableStateOf(-1)

    var order by mutableStateOf<List<String>>(emptyList())
    var pendingMapping by mutableStateOf<List<Pair<String, String>>?>(null)
    var result by mutableStateOf<RenameResult?>(null)
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF3F51B5),
    secondary = Color(0xFF5C6BC0),
    tertiary = Color(0xFF9FA8DA),
    onSurfaceVariant = Color(0xFF3C3F44)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FA8DA),
    secondary = Color(0xFF7986CB),
    tertiary = Color(0xFF5C6BC0)
)

@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}

class MainActivity : ComponentActivity() {

    private val appState = AppState()

    private val folderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            appState.uri = uri
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme(darkTheme = false) {
                App(
                    state = appState,
                    onPickFolder = { folderPicker.launch(null) },
                    onToast = { msg -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                )
            }
        }
    }
}

@Composable
fun App(state: AppState, onPickFolder: () -> Unit, onToast: (String) -> Unit) {
    val context = LocalContext.current

    LaunchedEffect(state.uri, state.screen) {
        if (state.screen == Screen.Folder && state.uri != null) {
            val list = withContext(Dispatchers.IO) { listFiles(context, state.uri!!) }
            state.files = list
            state.selected = emptySet()
        }
    }
    LaunchedEffect(state.mode, state.order) {
        state.autoPadPlan = if (state.mode == Mode.AutoPad) buildAutoPad(state.order) else null
    }

    Box(Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.app_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.45f)))
        when (state.screen) {
            Screen.Folder -> FolderScreen(state, onPickFolder)
            Screen.Config -> ConfigScreen(state, onToast)
            Screen.Result -> ResultScreen(state)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(state: AppState, onPickFolder: () -> Unit) {
    val context = LocalContext.current
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("批量重命名") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = "批量重命名文件",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "统一修改文件名、自动补齐序号，让文件排序更整齐。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onPickFolder) {
                    Icon(Icons.Default.Folder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("选择文件夹")
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = state.uri?.let { uriToDisplayName(it) } ?: "未选择文件夹",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (state.uri == null) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "请选择你要重命名文件的文件夹",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "支持多选文件、自动补零、前后缀追加",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (state.files.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("该文件夹下没有文件")
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val allChecked = state.selected.size == state.files.size
                    Checkbox(
                        checked = allChecked,
                        onCheckedChange = { c ->
                            state.selected = if (c) state.files.map { it.name }.toSet() else emptySet()
                        }
                    )
                    Text("全选")
                    Spacer(Modifier.weight(1f))
                    Text("已选 ${state.selected.size} / ${state.files.size}")
                }
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(state.files) { _, f ->
                        val checked = f.name in state.selected
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                state.selected = if (checked) state.selected - f.name else state.selected + f.name
                            }.padding(horizontal = 16.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(f.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
                Button(
                    onClick = {
                        state.order = state.files.filter { it.name in state.selected }.map { it.name }
                        state.screen = Screen.Config
                    },
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    enabled = state.selected.isNotEmpty()
                ) {
                    Text("下一步（已选 ${state.selected.size} 个）")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigScreen(state: AppState, onToast: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showConfirm by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("配置重命名") },
                navigationIcon = {
                    IconButton(onClick = { state.screen = Screen.Folder }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
        ) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("手动改名", Mode.Manual, state)
                ModeChip("自动补零", Mode.AutoPad, state)
                ModeChip("前后缀追加", Mode.Append, state)
            }
            when (state.mode) {
                Mode.Manual -> ManualPanel(state)
                Mode.AutoPad -> AutoPadPanel(state)
                Mode.Append -> AppendPanel(state)
            }
            Button(
                onClick = {
                    val mapping = computeMapping(state)
                    if (mapping == null) {
                        onToast(if (state.mode == Mode.AutoPad) "请先选择序号段" else "请检查配置")
                        return@Button
                    }
                    state.pendingMapping = mapping
                    showConfirm = true
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                enabled = state.order.isNotEmpty()
            ) {
                Text("执行重命名（${state.order.size} 个文件）")
            }
        }
    }

    if (showConfirm && state.pendingMapping != null) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("确认执行") },
            text = { Text("将重命名 ${state.pendingMapping!!.size} 个文件，此操作不可撤销。是否继续？") },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    doRename(state, scope, context)
                }) { Text("执行") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
fun ModeChip(label: String, mode: Mode, state: AppState) {
    FilterChip(selected = state.mode == mode, onClick = { state.mode = mode }, label = { Text(label) })
}

@Composable
fun ManualPanel(state: AppState) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("命名模板", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ManualTemplate.entries.forEach { t ->
                FilterChip(selected = state.template == t, onClick = { state.template = t }, label = { Text(t.label) })
            }
        }
        if (state.template == ManualTemplate.XXX_N || state.template == ManualTemplate.XXX_N_YYY) {
            OutlinedTextField(
                value = state.prefix,
                onValueChange = { state.prefix = it },
                label = { Text("XXX（固定前缀）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
        if (state.template == ManualTemplate.XXX_N_YYY) {
            OutlinedTextField(
                value = state.suffix,
                onValueChange = { state.suffix = it },
                label = { Text("YYY（固定后缀）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
        OutlinedTextField(
            value = state.startText,
            onValueChange = { state.startText = it },
            label = { Text("起始序号") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = state.extraDigit, onCheckedChange = { state.extraDigit = it })
            Text("补零位数额外 +1（留冗余）")
        }

        val start = state.startText.toIntOrNull() ?: 1
        val sample = buildManualNames(state.order, state.template, state.prefix, state.suffix, start, state.extraDigit)

        Text("顺序与预览（编号按此顺序，点箭头调整）", fontWeight = FontWeight.Bold)
        state.order.forEachIndexed { i, name ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.", Modifier.width(34.dp), style = MaterialTheme.typography.bodySmall)
                Text(name, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text("→", Modifier.padding(horizontal = 6.dp))
                Text(sample.getOrElse(i) { name }, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                IconButton(onClick = { moveUp(state, i) }, enabled = i > 0) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "上移")
                }
                IconButton(onClick = { moveDown(state, i) }, enabled = i < state.order.size - 1) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = "下移")
                }
            }
        }
    }
}

@Composable
fun AutoPadPanel(state: AppState) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "自动识别文件名中的序号，并在前面补 0 使排序正确（保留原值、不重编号）。",
            style = MaterialTheme.typography.bodyMedium
        )
        when (val plan = state.autoPadPlan) {
            null -> Text("分析中…")
            is AutoPadResult.NoSequence -> Text(
                "未检测到共同的序号模式，请改用「手动改名」。",
                color = MaterialTheme.colorScheme.error
            )
            is AutoPadResult.Ready -> {
                val changed = plan.newNames.zip(state.order).count { (a, b) -> a != b }
                Text("检测成功，将调整 $changed / ${state.order.size} 个文件。示例：")
                plan.newNames.zip(state.order).take(8).forEach { (new, old) ->
                    Text("$old  →  $new", style = MaterialTheme.typography.bodySmall)
                }
                if (changed == 0) Text("（这些文件的序号已一致，无需修改）")
            }
            is AutoPadResult.ChooseGroup -> {
                Text("检测到多个数字段，请选择作为「序号」的那一段：")
                plan.groups.forEach { g ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { state.selectedGroup = g.index }
                    ) {
                        RadioButton(selected = state.selectedGroup == g.index, onClick = { state.selectedGroup = g.index })
                        Text("数字段 ${g.index + 1}（示例值：${g.sample}）")
                    }
                }
            }
        }
    }
}

@Composable
fun AppendPanel(state: AppState) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = state.appendFront,
            onValueChange = { state.appendFront = it },
            label = { Text("在文件名开头加") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = state.appendBack,
            onValueChange = { state.appendBack = it },
            label = { Text("在扩展名前加") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        if (state.order.isNotEmpty()) {
            val sample = buildAppendNames(listOf(state.order.first()), state.appendFront, state.appendBack).first()
            Text("示例：${state.order.first()}  →  $sample", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(state: AppState) {
    val r = state.result
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("执行结果") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r == null) {
                Text("无结果")
            } else {
                Text("成功重命名：${r.success} 个", fontWeight = FontWeight.Bold)
                Text("跳过（重名冲突）：${r.skippedConflict.size} 个")
                r.skippedConflict.take(20).forEach { Text("  · $it", style = MaterialTheme.typography.bodySmall) }
                Text("未变化：${r.skippedNoop} 个")
                Text("失败：${r.failed.size} 个")
                r.failed.take(20).forEach { Text("  · $it", style = MaterialTheme.typography.bodySmall) }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { state.screen = Screen.Folder; state.result = null }) {
                Text("返回")
            }
        }
    }
}

private fun moveUp(state: AppState, i: Int) {
    if (i <= 0) return
    val l = state.order.toMutableList()
    val t = l[i]; l[i] = l[i - 1]; l[i - 1] = t
    state.order = l
}

private fun moveDown(state: AppState, i: Int) {
    if (i >= state.order.size - 1) return
    val l = state.order.toMutableList()
    val t = l[i]; l[i] = l[i + 1]; l[i + 1] = t
    state.order = l
}

private fun computeMapping(state: AppState): List<Pair<String, String>>? = when (state.mode) {
    Mode.Manual -> {
        val start = state.startText.toIntOrNull() ?: 1
        state.order.zip(
            buildManualNames(state.order, state.template, state.prefix, state.suffix, start, state.extraDigit)
        )
    }
    Mode.Append -> state.order.zip(buildAppendNames(state.order, state.appendFront, state.appendBack))
    Mode.AutoPad -> when (val p = state.autoPadPlan) {
        is AutoPadResult.Ready -> state.order.zip(p.newNames)
        is AutoPadResult.ChooseGroup ->
            if (state.selectedGroup < 0) null
            else state.order.zip(buildAutoPadForGroup(state.order, state.selectedGroup))
        else -> null
    }
}

private fun doRename(state: AppState, scope: CoroutineScope, context: Context) {
    val mapping = state.pendingMapping ?: return
    val uri = state.uri ?: return
    scope.launch {
        val res = withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, uri)
                ?: return@withContext RenameResult(0, emptyList(), 0, emptyList())
            executeRename(root, mapping)
        }
        state.result = res
        state.screen = Screen.Result
    }
}

private fun listFiles(context: Context, uri: Uri): List<FileEntry> {
    val root = DocumentFile.fromTreeUri(context, uri) ?: return emptyList()
    return root.listFiles()
        .filter { it.isFile }
        .mapNotNull { it.name?.let { n -> FileEntry(n, false) } }
        .sortedBy { it.name.lowercase() }
}

private fun executeRename(root: DocumentFile, mapping: List<Pair<String, String>>): RenameResult {
    val docByName = root.listFiles()
        .filter { it.isFile }
        .mapNotNull { it.name?.let { n -> n to it } }
        .toMap()
        .toMutableMap()

    var success = 0
    var noop = 0
    val conflicts = mutableListOf<String>()
    val failed = mutableListOf<String>()

    for ((old, new) in mapping) {
        if (old == new) { noop++; continue }
        if (new in docByName) { conflicts += "$old → $new"; continue }
        val child = docByName[old]
        if (child == null) { failed += old; continue }
        if (child.renameTo(new)) {
            docByName.remove(old)
            docByName[new] = child
            success++
        } else {
            failed += old
        }
    }
    return RenameResult(success, conflicts, noop, failed)
}

private fun uriToDisplayName(uri: Uri): String = try {
    DocumentsContract.getTreeDocumentId(uri).substringAfter(':')
} catch (_: Exception) {
    uri.toString()
}
