package com.example.syncphoto

import android.content.Context
import android.net.Uri
import java.security.MessageDigest

object FileUtil {
    fun calculateMd5(context: Context, uri: Uri): String {
        return try {
            val digest = MessageDigest.getInstance("MD5")
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            val md5Bytes = digest.digest()
            md5Bytes.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            ""
        }
    }

    fun getFileName(context: Context, uri: Uri): String {
        var name = ""
        val projection = arrayOf(android.provider.MediaStore.Images.Media.DISPLAY_NAME)
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media.DISPLAY_NAME)
                name = cursor.getString(index)
            }
        }
        return if (name.isEmpty()) "upload_${System.currentTimeMillis()}.jpg" else name
    }
}
