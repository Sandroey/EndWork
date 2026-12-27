package com.example.mpfor200.agent.task

import android.content.Context
import android.os.Build

internal sealed interface AndroidTaskRuntimeAccess {
    data class Found(val ownerId: String,val store: PhotoTaskStore,val executor: LocalTaskExecutor,
        val artifacts: LocalTaskArtifactStore,val gallerySupported: Boolean) : AndroidTaskRuntimeAccess
    data class Rejected(val reason: String) : AndroidTaskRuntimeAccess
}

/** Shared private task runtime; call on IO, no network/dependency on the ordinary camera orchestrator. */
internal object AndroidLocalTaskRuntime {
    fun get(context: Context): AndroidTaskRuntimeAccess =
        when (val access = AndroidLocalTaskStoreProvider.get(context)) {
            is LocalTaskStoreAccess.Rejected -> AndroidTaskRuntimeAccess.Rejected(access.reason)
            is LocalTaskStoreAccess.Found -> {
                val artifacts = LocalTaskArtifactStore(access.artifactRoot,AndroidLocalImageProbe)
                AndroidTaskRuntimeAccess.Found(access.ownerId,access.store,
                    LocalTaskExecutor(access.store,artifacts,AndroidLocalImageProcessor,
                        AndroidLocalGallerySaveAdapter(context,access.store)),artifacts,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            }
        }
}
