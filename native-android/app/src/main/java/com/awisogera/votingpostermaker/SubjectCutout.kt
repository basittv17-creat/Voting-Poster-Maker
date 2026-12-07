package com.awisogera.votingpostermaker

import android.content.Context
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

internal class SubjectCutout(private val context: Context, private val files: PosterFiles) {
    sealed interface Result {
        data class Ready(val key: String) : Result
        data object NoSubject : Result
    }

    fun createSegmenter(): SubjectSegmenter {
        val options = SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
        return SubjectSegmentation.getClient(options)
    }

    fun process(original: String, segmenter: SubjectSegmenter): Result {
        val bitmap = requireNotNull(files.load(original, 2000))
        try {
            val result = Tasks.await(segmenter.process(InputImage.fromBitmap(bitmap, 0)), 60, TimeUnit.SECONDS)
            val foreground = result.foregroundBitmap ?: return Result.NoSubject
            return try {
                Result.Ready(files.writeCutout(foreground))
            } finally {
                if (foreground !== bitmap && !foreground.isRecycled) foreground.recycle()
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}
