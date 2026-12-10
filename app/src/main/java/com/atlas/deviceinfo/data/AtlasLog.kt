package com.atlas.deviceinfo.data

import android.util.Log
import com.atlas.deviceinfo.BuildConfig

internal object AtlasLog {
    fun sample(page: String, channel: String, durationMs: Float) {
        if (BuildConfig.DEBUG) Log.d("Atlas", "sample page=$page channel=$channel durationMs=$durationMs")
    }

    fun failure(operation: String) {
        if (BuildConfig.DEBUG) Log.w("Atlas", "$operation failed")
    }
}
