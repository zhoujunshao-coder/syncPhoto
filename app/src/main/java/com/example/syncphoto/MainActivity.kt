package com.example.syncphoto

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import com.example.syncphoto.ui.theme.SyncPhotoTheme
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SyncPhotoTheme {
                val context = LocalContext.current
                
                // 自动请求权限
                val permissionsToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                } else {
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { permissions ->
                    val allGranted = permissions.values.all { it }
                    if (!allGranted) {
                        Toast.makeText(context, "请授予相册读取权限以进行同步", Toast.LENGTH_LONG).show()
                    }
                }

                LaunchedEffect(Unit) {
                    permissionLauncher.launch(permissionsToRequest)
                }

                val dataStoreManager = remember { DataStoreManager(context) }
                val savedConfig by dataStoreManager.configFlow.collectAsState(initial = null)
                
                var config by remember { mutableStateOf<AppSmbConfig?>(null) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(savedConfig) {
                    if (config == null && savedConfig != null) {
                        config = savedConfig
                        if (savedConfig!!.autoSync) {
                            scheduleAutoSync(context)
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (config == null) {
                        SmbSettingsScreen(
                            initialConfig = savedConfig,
                            onSave = { 
                                scope.launch {
                                    val success = SmbHelper(it).testConnection()
                                    if (success) {
                                        dataStoreManager.saveConfig(it)
                                        config = it
                                        if (it.autoSync) {
                                            scheduleAutoSync(context)
                                        } else {
                                            cancelAutoSync(context)
                                        }
                                        Toast.makeText(context, "连接成功并保存", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "连接失败，请检查配置", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                    } else {
                        MainScreen(config!!, onBack = { config = null })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(config: AppSmbConfig, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val smbHelper = remember(config) { SmbHelper(config) }
    var isManualUploading by remember { mutableStateOf(false) }
    
    // 日志状态
    val logs = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()

    // 监听 WorkManager 状态
    val workInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkLiveData("ManualSync")
        .observeAsState()

    val currentWorkInfo = workInfos?.firstOrNull()
    val isWorkRunning = currentWorkInfo?.state == WorkInfo.State.RUNNING
    
    LaunchedEffect(currentWorkInfo) {
        currentWorkInfo?.let { info ->
            val log = info.progress.getString("log")
            if (log != null && (logs.isEmpty() || logs.last() != log)) {
                logs.add(log)
            }
        }
    }

    // 自动滚动日志到底部
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.size - 1)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("照片同步") },
                actions = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.CloudDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(
                            "已连接至",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            config.host,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 日志面板
            Text(
                "运行日志",
                modifier = Modifier.align(Alignment.Start),
                style = MaterialTheme.typography.titleSmall
            )
            
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black, shape = RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                LazyColumn(state = listState) {
                    items(logs) { log ->
                        Text(
                            text = "> $log",
                            color = Color.Green,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }

            if (isManualUploading || isWorkRunning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            MainActionButtons(
                scope = scope,
                context = context,
                smbHelper = smbHelper,
                logs = logs,
                isEnabled = !isManualUploading && !isWorkRunning,
                onUploadingChanged = { isManualUploading = it }
            )

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun MainActionButtons(
    scope: kotlinx.coroutines.CoroutineScope,
    context: Context,
    smbHelper: SmbHelper,
    logs: MutableList<String>,
    isEnabled: Boolean,
    onUploadingChanged: (Boolean) -> Unit
) {
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                onUploadingChanged(true)
                logs.add("正在读取远程 MD5 库并计算本地 MD5...")
                
                val db = AppDatabase.getDatabase(context)
                val dao = db.syncDao()

                // 优先从远程更新本地 SQLite
                val remoteMd5Set = smbHelper.readMd5Database()
                if (remoteMd5Set.isNotEmpty()) {
                    dao.insertAll(remoteMd5Set.map { SyncRecord(it, "unknown") })
                }

                val filesToUpload = uris.mapNotNull { uri ->
                    val md5 = FileUtil.calculateMd5(context, uri)
                    val fileName = FileUtil.getFileName(context, uri)
                    if (dao.exists(md5)) {
                        logs.add("跳过已同步文件 (数据库命中): $fileName")
                        null
                    } else {
                        Triple(uri, fileName, md5)
                    }
                }

                if (filesToUpload.isEmpty()) {
                    logs.add("所选文件均已在服务器同步过")
                    onUploadingChanged(false)
                    return@launch
                }

                logs.add("开始同步 ${filesToUpload.size} 张照片...")
                val successCount = smbHelper.uploadFilesWithProgress(context, filesToUpload) { log ->
                    logs.add(log)
                }
                
                if (successCount > 0) {
                    val successfulTriples = filesToUpload.take(successCount)
                    dao.insertAll(successfulTriples.map { SyncRecord(it.third, it.second) })
                    smbHelper.appendMd5ToDatabase(successfulTriples.map { it.third })
                    logs.add("已同步更新本地数据库和远程记录")
                }

                onUploadingChanged(false)
                logs.add("处理结束：成功同步 $successCount 张")
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            enabled = isEnabled
        ) {
            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("手动选择上传")
        }

        OutlinedButton(
            onClick = {
                logs.clear()
                WorkManager.getInstance(context)
                    .enqueueUniqueWork("ManualSync", androidx.work.ExistingWorkPolicy.REPLACE, 
                        androidx.work.OneTimeWorkRequestBuilder<SyncWorker>().build())
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            enabled = isEnabled
        ) {
            Icon(Icons.Default.Sync, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("增量同步 (全量扫描 + 校验)")
        }
    }
}

fun scheduleAutoSync(context: Context) {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .setRequiresCharging(false)
        .build()

    val syncRequest = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
        .setConstraints(constraints)
        .build()

    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        "AutoSyncPhotos",
        ExistingPeriodicWorkPolicy.KEEP,
        syncRequest
    )
}

fun cancelAutoSync(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork("AutoSyncPhotos")
}
