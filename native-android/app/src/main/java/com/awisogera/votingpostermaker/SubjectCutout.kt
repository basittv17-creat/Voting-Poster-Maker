package com.awisogera.votingpostermaker

import android.content.Context
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.TimeUnit

internal class SubjectCutout(private val context: Context, private val files: PosterFiles) {
    sealed interface Result {
        data class Ready(val key: String) : Result
        data object DownloadRequested : Result
        data object NoSubject : Result
    }

    fun process(original: String): Result {
        val options = SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
        val segmenter = SubjectSegmentation.getClient(options)
        try {
            val installer = ModuleInstall.getClient(context)
            if (!Tasks.await(installer.areModulesAvailable(segmenter), 15, TimeUnit.SECONDS).areModulesAvailable()) {
                val request = ModuleInstallRequest.newBuilder().addApi(segmenter).build()
                Tasks.await(installer.installModules(request), 15, TimeUnit.SECONDS)
                return Result.DownloadRequested
            }
            val bitmap = requireNotNull(files.load(original, 2000))
            val result = Tasks.await(segmenter.process(InputImage.fromBitmap(bitmap, 0)), 45, TimeUnit.SECONDS)
            val foreground = result.foregroundBitmap ?: return Result.NoSubject
            return Result.Ready(files.writeCutout(foreground))
        } finally {
            segmenter.close()
        }
    }
}
