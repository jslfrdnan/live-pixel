package com.livepixel.app.interactive

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import com.livepixel.app.data.ShortcutAction
import com.livepixel.app.data.ShortcutActionType

/**
 * Executes the action bound to a clickable pixel icon (launching an installed app,
 * toggling flashlight, opening camera, or sending a media play/pause key).
 */
object ActionLauncher {
    private const val TAG = "ActionLauncher"

    @Volatile
    private var torchEnabled = false

    fun execute(context: Context, action: ShortcutAction): Boolean {
        return when (action.type) {
            ShortcutActionType.NONE -> false
            ShortcutActionType.LAUNCH_APP -> launchApp(context, action.packageName)
            ShortcutActionType.OPEN_CAMERA -> openCamera(context)
            ShortcutActionType.TOGGLE_FLASHLIGHT -> toggleFlashlight(context)
            ShortcutActionType.TOGGLE_MEDIA_PLAY_PAUSE -> toggleMediaPlayPause(context)
        }
    }

    private fun launchApp(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return runCatching {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
                ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            context.startActivity(launchIntent)
            true
        }.onFailure {
            Log.w(TAG, "Failed to launch app $packageName", it)
        }.getOrDefault(false)
    }

    private fun openCamera(context: Context): Boolean {
        return runCatching {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.onFailure {
            Log.w(TAG, "Failed to open camera", it)
        }.getOrDefault(false)
    }

    private fun toggleFlashlight(context: Context): Boolean {
        return runCatching {
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = camManager.cameraIdList.firstOrNull { id ->
                val chars = camManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: camManager.cameraIdList.firstOrNull { id ->
                camManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false

            val next = !torchEnabled
            camManager.setTorchMode(cameraId, next)
            torchEnabled = next
            true
        }.onFailure {
            Log.w(TAG, "Failed to toggle flashlight", it)
        }.getOrDefault(false)
    }

    private fun toggleMediaPlayPause(context: Context): Boolean {
        return runCatching {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
            true
        }.onFailure {
            Log.w(TAG, "Failed to dispatch media play/pause", it)
        }.getOrDefault(false)
    }
}
