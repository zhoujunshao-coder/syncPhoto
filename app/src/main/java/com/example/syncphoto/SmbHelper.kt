package com.example.syncphoto

import android.content.Context
import android.net.Uri
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.*

class SmbHelper(private val config: AppSmbConfig) {

    private fun getClient(): SMBClient {
        val smbConfig = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .build()
        return SMBClient(smbConfig)
    }

    suspend fun testConnection(): Boolean = withContext(Dispatchers.IO) {
        val client = getClient()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use {
                    return@withContext true
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            client.close()
        }
    }

    suspend fun uploadFile(context: Context, uri: Uri, fileName: String): Boolean {
        val md5 = FileUtil.calculateMd5(context, uri)
        return uploadFilesWithProgress(context, listOf(Triple(uri, fileName, md5))) { /* no-op */ } == 1
    }

    suspend fun readSyncHistory(): Set<String> = withContext(Dispatchers.IO) {
        val client = getClient()
        val history = mutableSetOf<String>()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare && share.fileExists(".sync_history.txt")) {
                        share.openFile(
                            ".sync_history.txt",
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { file ->
                            file.inputStream.bufferedReader().useLines { lines ->
                                history.addAll(lines)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            client.close()
        }
        return@withContext history
    }

    suspend fun saveSyncHistory(history: Set<String>): Boolean = withContext(Dispatchers.IO) {
        val client = getClient()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare) {
                        share.openFile(
                            ".sync_history.txt",
                            EnumSet.of(AccessMask.GENERIC_WRITE),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OVERWRITE_IF,
                            null
                        ).use { file ->
                            file.outputStream.bufferedWriter().use { writer ->
                                history.forEach { 
                                    writer.write(it)
                                    writer.newLine()
                                }
                            }
                        }
                        return@withContext true
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            client.close()
        }
        return@withContext false
    }

    suspend fun listRemoteFiles(): Map<String, Long> = withContext(Dispatchers.IO) {
        val client = getClient()
        val fileMap = mutableMapOf<String, Long>()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare) {
                        val path = config.remotePath.ifEmpty { "" }
                        val list = if (path.isEmpty()) share.list("") else share.list(path)
                        list.forEach { info ->
                            val attrs = info.fileAttributes
                            val isDir = (attrs and 0x10L) != 0L // FILE_ATTRIBUTE_DIRECTORY
                            val isHidden = (attrs and 0x02L) != 0L // FILE_ATTRIBUTE_HIDDEN
                            
                            if (!isDir && !isHidden && info.fileName != "." && info.fileName != "..") {
                                fileMap[info.fileName] = info.endOfFile
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            client.close()
        }
        return@withContext fileMap
    }

    private fun getMd5FileName(): String {
        return ".sync_md5_${config.deviceName.replace(" ", "_")}.txt"
    }

    suspend fun readMd5Database(): Set<String> = withContext(Dispatchers.IO) {
        val client = getClient()
        val md5Set = mutableSetOf<String>()
        val md5FileName = getMd5FileName()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare && share.fileExists(md5FileName)) {
                        share.openFile(
                            md5FileName,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        ).use { file ->
                            file.inputStream.bufferedReader().useLines { lines ->
                                md5Set.addAll(lines)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            client.close()
        }
        return@withContext md5Set
    }

    suspend fun appendMd5ToDatabase(md5s: List<String>): Boolean = withContext(Dispatchers.IO) {
        val client = getClient()
        val md5FileName = getMd5FileName()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare) {
                        share.openFile(
                            md5FileName,
                            EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.FILE_APPEND_DATA),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN_IF,
                            null
                        ).use { file ->
                            file.outputStream.bufferedWriter().use { writer ->
                                md5s.forEach { 
                                    writer.write(it)
                                    writer.newLine()
                                }
                            }
                        }
                        return@withContext true
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            client.close()
        }
        return@withContext false
    }

    suspend fun listAllRemoteFilesRecursive(onLog: (String) -> Unit): Map<String, Long> = withContext(Dispatchers.IO) {
        val client = getClient()
        val fileMap = mutableMapOf<String, Long>()
        try {
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare) {
                        onLog("开始全盘扫描远程目录...")
                        scanFolderRecursive(share, "", fileMap, onLog)
                        onLog("全盘扫描完成，共发现 ${fileMap.size} 个文件")
                    }
                }
            }
        } catch (e: Exception) {
            onLog("扫描失败: ${e.message}")
        } finally {
            client.close()
        }
        return@withContext fileMap
    }

    private fun scanFolderRecursive(
        share: DiskShare, 
        path: String, 
        fileMap: MutableMap<String, Long>,
        onLog: (String) -> Unit
    ) {
        val list = share.list(path)
        list.forEach { info ->
            val fileName = info.fileName
            if (fileName == "." || fileName == "..") return@forEach
            
            val fullPath = if (path.isEmpty()) fileName else "$path/$fileName"
            val attrs = info.fileAttributes
            val isDir = (attrs and 0x10L) != 0L
            
            if (isDir) {
                // onLog("正在扫描目录: $fullPath") // 日志太多会刷屏，可选开启
                scanFolderRecursive(share, fullPath, fileMap, onLog)
            } else {
                // 记录文件名及其大小，用于辅助校验
                fileMap[fileName] = info.endOfFile
            }
        }
    }

    suspend fun uploadFilesWithProgress(
        context: Context, 
        files: List<Triple<Uri, String, String>>, // Uri, FileName, MD5
        onLog: (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val client = getClient()
        var successCount = 0
        try {
            onLog("正在连接服务器...")
            client.connect(config.host).use { connection ->
                val ac = AuthenticationContext(config.username, config.password.toCharArray(), "")
                val session = connection.authenticate(ac)
                session.connectShare(config.shareName).use { share ->
                    if (share is DiskShare) {
                        for ((uri, fileName, _) in files) {
                            try {
                                onLog("正在上传: $fileName")
                                val remoteFilePath = if (config.remotePath.isEmpty()) fileName else "${config.remotePath}/$fileName"
                                
                                share.openFile(
                                    remoteFilePath,
                                    EnumSet.of(AccessMask.GENERIC_WRITE),
                                    null,
                                    SMB2ShareAccess.ALL,
                                    SMB2CreateDisposition.FILE_OVERWRITE_IF,
                                    null
                                ).use { file ->
                                    context.contentResolver.openInputStream(uri)?.use { inputStream ->
                                        file.outputStream.use { outputStream ->
                                            inputStream.copyTo(outputStream)
                                        }
                                    }
                                }
                                successCount++
                            } catch (e: Exception) {
                                onLog("失败: $fileName (${e.message})")
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            onLog("连接发生错误: ${e.message}")
        } finally {
            client.close()
        }
        return@withContext successCount
    }

    private fun listRemoteFilesInternal(share: DiskShare): Map<String, Long> {
        val fileMap = mutableMapOf<String, Long>()
        val path = config.remotePath.ifEmpty { "" }
        val list = if (path.isEmpty()) share.list("") else share.list(path)
        list.forEach { info ->
            val attrs = info.fileAttributes
            val isDir = (attrs and 0x10L) != 0L
            if (!isDir && info.fileName != "." && info.fileName != "..") {
                fileMap[info.fileName] = info.endOfFile
            }
        }
        return fileMap
    }

    private fun getLocalFileSize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        } catch (e: Exception) { 0L }
    }

    private fun formatSize(size: Long): String {
        if (size <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (Math.log10(size.toDouble()) / Math.log10(1024.0)).toInt()
        return String.format("%.1f %s", size / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
    }
}
