package com.maestro.ai.ai

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import java.io.File

/**
 * SAF document tree URI -> filesystem path converter.
 * Adapted from VisionAI-Companion's StoragePathUtil.
 */
object StoragePathUtil {

    private const val TAG = "StoragePathUtil"

    fun treeUriToFilePath(treeUri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val split = docId.split(":", limit = 2)
            if (split.size != 2) return null

            val storageType = split[0]
            val relativePath = split[1]

            when (storageType) {
                "primary" -> {
                    val basePath = Environment.getExternalStorageDirectory().absolutePath
                    if (relativePath.isEmpty()) basePath else "$basePath/$relativePath"
                }
                else -> {
                    val path = "/storage/$storageType/$relativePath"
                    if (File(path).exists()) path else null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert tree URI: ${e.message}")
            null
        }
    }

    fun listModelFiles(path: String): List<File> {
        val dir = File(path)
        if (!dir.isDirectory) return emptyList()

        val listed = dir.listFiles { f -> f.isFile && f.name.endsWith(".litertlm") }
        if (listed != null && listed.isNotEmpty()) return listed.sortedBy { it.name }

        // Fallback: probe known model filenames
        return listOf(Gemma4Client.MODEL_E4B, Gemma4Client.MODEL_E2B)
            .map { File(dir, it) }
            .filter { it.exists() && it.isFile }
    }
}
