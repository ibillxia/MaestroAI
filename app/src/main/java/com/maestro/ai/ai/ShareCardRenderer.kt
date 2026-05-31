package com.maestro.ai.ai

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.core.content.FileProvider
import com.maestro.ai.data.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Captures a Compose GraphicsLayer to PNG and exposes share / save-to-gallery actions.
 * Files go to cacheDir/share/ and surface via FileProvider for Intent.ACTION_SEND.
 */
object ShareCardRenderer {
    private const val TAG = "ShareCardRenderer"

    suspend fun renderToPng(context: Context, layer: GraphicsLayer): Uri =
        withContext(Dispatchers.IO) {
            val bitmap: Bitmap = layer.toImageBitmap().asAndroidBitmap()
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "weekly_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }

    fun launchShare(context: Context, contentUri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, S.shareWeeklyReport))
    }

    /** Returns true on success. */
    suspend fun saveToGallery(context: Context, src: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val displayName = "MaestroAI_Weekly_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MaestroAI")
                }
                val outUri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                ) ?: return@withContext false
                context.contentResolver.openOutputStream(outUri)?.use { os ->
                    context.contentResolver.openInputStream(src)?.use { it.copyTo(os) }
                }
                true
            } else {
                // Android <10 — fall back to Pictures/MaestroAI on external storage.
                @Suppress("DEPRECATION")
                val picsDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "MaestroAI"
                ).apply { mkdirs() }
                val target = File(picsDir, displayName)
                context.contentResolver.openInputStream(src)?.use { ins ->
                    FileOutputStream(target).use { os -> ins.copyTo(os) }
                }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "saveToGallery failed: ${e.message}", e)
            false
        }
    }
}
