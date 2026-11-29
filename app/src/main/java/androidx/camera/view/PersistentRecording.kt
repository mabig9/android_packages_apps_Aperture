/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

// Lives in the CameraX package to reach the package-private recording state of
// CameraController, which has no public way to start a persistent recording.
package androidx.camera.view

import android.Manifest
import android.content.Context
import android.os.Looper
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.annotation.RequiresPermission
import androidx.camera.video.ExperimentalPersistentRecording
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.video.AudioConfig
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import java.util.concurrent.Executor

/**
 * Same as [CameraController.startRecording], but the recording keeps going when CameraController
 * rebinds its use cases. It does that whenever the preview gets a new viewport, for example when
 * the window rotates on a large screen, and a normal recording is finalized at that point.
 */
@MainThread
@OptIn(markerClass = [ExperimentalPersistentRecording::class])
@RequiresPermission(Manifest.permission.RECORD_AUDIO, conditional = true)
fun CameraController.startPersistentRecording(
    context: Context,
    outputOptions: MediaStoreOutputOptions,
    audioConfig: AudioConfig,
    executor: Executor,
    listener: Consumer<VideoRecordEvent>,
): Recording {
    check(Looper.myLooper() == Looper.getMainLooper()) { "Not in application's main thread" }
    check(isVideoCaptureEnabled) { "VideoCapture disabled." }
    check(!isRecording) { "Recording video. Only one recording can be active at a time." }

    // Mirrors CameraController.wrapListenerToDeactivateRecordingOnFinalized().
    val mainExecutor = ContextCompat.getMainExecutor(context)
    val wrappedListener = object : Consumer<VideoRecordEvent> {
        override fun accept(value: VideoRecordEvent) {
            if (value is VideoRecordEvent.Finalize) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    deactivateRecordingByListener(this)
                } else {
                    mainExecutor.execute { deactivateRecordingByListener(this) }
                }
            }
            listener.accept(value)
        }
    }

    var pendingRecording = mVideoCapture.output
        .prepareRecording(context, outputOptions)
        .asPersistentRecording()
    if (audioConfig.audioEnabled) {
        pendingRecording = pendingRecording.withAudioEnabled()
    }

    return pendingRecording.start(executor, wrappedListener).also {
        // Mirrors CameraController.setActiveRecording().
        mRecordingMap[wrappedListener] = it
        mActiveRecording = it
    }
}
