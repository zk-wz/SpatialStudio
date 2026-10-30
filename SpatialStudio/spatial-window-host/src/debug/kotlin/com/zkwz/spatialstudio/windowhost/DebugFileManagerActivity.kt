package com.zkwz.spatialstudio.windowhost

import android.view.inspector.WindowInspector
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.zkwz.spatialstudio.runtime.api.WindowId

internal fun debugFileManagerActivity(id: WindowId): FileManagerActivity? =
    WindowInspector.getGlobalWindowViews().asSequence().filter { it.isAttachedToWindow }
        .mapNotNull { it.findViewTreeLifecycleOwner() as? FileManagerActivity }
        .firstOrNull { !it.isDestroyed && it.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == id.raw }
