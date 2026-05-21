package com.example.syncphoto

import android.content.Context
import android.provider.MediaStore
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.ListenableWorker
import kotlinx.coroutines.flow.first

import androidx.work.workDataOf

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private suspend fun addLog(message: String) {
        Log.d("SyncWorker", message)
        setProgress(workDataOf("log" to message))
    }

    override suspend fun doWork(): ListenableWorker.Result {
        val dataStoreManager = DataStoreManager(applicationContext)
        val config = dataStoreManager.configFlow.first() ?: return ListenableWorker.Result.failure()

        if (!config.autoSync && tags.contains("AutoSyncPhotos")) {
             return ListenableWorker.Result.success()
        }

        val smbHelper = SmbHelper(config)
        val db = AppDatabase.getDatabase(applicationContext)
        val dao = db.syncDao()
        
        addLog("开始深度增量同步 (全盘扫描模式)...")
        
        // 1. 获取远程 MD5 数据库
        addLog("正在读取远程 MD5 记录...")
        val remoteMd5Set = smbHelper.readMd5Database()
        if (remoteMd5Set.isNotEmpty()) {
            dao.insertAll(remoteMd5Set.map { SyncRecord(it, "unknown") })
        }

        // 2. 全盘递归扫描 SMB 服务器上的所有文件夹
        val allRemoteFiles = smbHelper.listAllRemoteFilesRecursive { log ->
            kotlinx.coroutines.runBlocking { addLog(log) }
        }
        
        // 3. 扫描本地照片并比对
        addLog("开始全量对比 (极速索引模式)...")
        val allImages = getAllImages(applicationContext) 
        addLog("本地相册共有 ${allImages.size} 张照片")
        
        val toUpload = mutableListOf<Triple<android.net.Uri, String, String>>()
        val md5sFoundByScanning = mutableListOf<String>()
        var skipCount = 0
        
        for ((index, item) in allImages.withIndex()) {
            val (uri, fileName, localId) = item
            
            // 【关键优化】首先检查本地 SQLite 记录，如果 localId 匹配直接跳过，不做任何耗时计算
            if (dao.isLocalIdSynced(localId)) {
                skipCount++
                continue
            }

            if (index % 50 == 0) addLog("正在比对新照片: $index/${allImages.size}")
            
            val localSize = getFileSize(applicationContext, uri)
            val md5 = FileUtil.calculateMd5(applicationContext, uri)
            if (md5.isEmpty()) continue

            // A. 二次检查 MD5 (针对重装应用或多文件夹同步)
            if (dao.exists(md5)) {
                // 虽然 localId 不在，但 MD5 在，说明这是之前同步过但换了 ID 的照片（如恢复备份）
                dao.insert(SyncRecord(md5, fileName, localId))
                continue
            }
            
            // B. 辅助检查：全盘扫描结果中是否有同名同大小的文件
            val remoteSize = allRemoteFiles[fileName]
            if (remoteSize != null && remoteSize == localSize) {
                dao.insert(SyncRecord(md5, fileName, localId))
                if (!remoteMd5Set.contains(md5)) {
                    md5sFoundByScanning.add(md5)
                }
                continue
            }
            
            // C. 真正的全新照片
            toUpload.add(Triple(uri, fileName, md5))
        }

        addLog("跳过已记录文件: $skipCount 张")
        
        // 4. 如果发现了已存在但没记录 MD5 的文件，立即补传 MD5 记录
        if (md5sFoundByScanning.isNotEmpty()) {
            smbHelper.appendMd5ToDatabase(md5sFoundByScanning)
            addLog("已补全远程 ${md5sFoundByScanning.size} 条 MD5 记录")
        }

        if (toUpload.isEmpty()) {
            addLog("校验完毕：无新照片需要上传")
            return ListenableWorker.Result.success()
        }

        addLog("发现 ${toUpload.size} 张新照片待上传")

        // 5. 执行上传
        val successCount = smbHelper.uploadFilesWithProgress(applicationContext, toUpload) { log ->
            kotlinx.coroutines.runBlocking { addLog(log) }
        }
        
        // 6. 上传成功后更新记录
        if (successCount > 0) {
            val successfulTriples = toUpload.take(successCount)
            val successfulRecords = successfulTriples.map { triple ->
                val localId = allImages.find { it.first == triple.first }?.third ?: -1L
                SyncRecord(triple.third, triple.second, localId)
            }
            
            dao.insertAll(successfulRecords)
            smbHelper.appendMd5ToDatabase(successfulTriples.map { it.third })
            addLog("同步记录已更新至双端")
        }
        
        addLog("同步任务结束：成功 $successCount, 失败 ${toUpload.size - successCount}")
        return ListenableWorker.Result.success()
    }

    private fun getFileSize(context: Context, uri: android.net.Uri): Long {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { 
                it.length 
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun getAllImages(context: Context): List<Triple<android.net.Uri, String, Long>> {
        val images = mutableListOf<Triple<android.net.Uri, String, Long>>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME
        )
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sortOrder
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val name = cursor.getString(nameColumn)
                val contentUri = android.content.ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                images.add(Triple(contentUri, name, id))
            }
        }
        return images
    }
}
