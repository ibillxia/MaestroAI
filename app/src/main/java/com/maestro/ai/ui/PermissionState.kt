package com.maestro.ai.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Minimal runtime-permission state, replacing the unmaintained
 * Accompanist Permissions library (removed in P1 batch 3).
 *
 * [isGranted] is observable Compose state: it updates from the
 * permission dialog result and is re-checked on ON_RESUME, so
 * granting the permission from system Settings is picked up
 * when the user returns to the app.
 */
class PermissionState internal constructor(initialGranted: Boolean) {
    var isGranted by mutableStateOf(initialGranted)
        internal set

    internal var launcher: () -> Unit = {}

    fun launchPermissionRequest() = launcher()
}

@Composable
fun rememberPermissionState(permission: String): PermissionState {
    val context = LocalContext.current
    fun checkGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED

    val state = remember(permission) { PermissionState(checkGranted()) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> state.isGranted = granted }
    SideEffect { state.launcher = { launcher.launch(permission) } }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, permission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state.isGranted = checkGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return state
}
