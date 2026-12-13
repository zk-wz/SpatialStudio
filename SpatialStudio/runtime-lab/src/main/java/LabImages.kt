package com.zkwz.spatialstudio.runtimelab

import android.content.Context
import com.zkwz.spatialstudio.NativeBridge
import com.zkwz.spatialstudio.image.HostImageDecoder
import com.zkwz.spatialstudio.image.ImageSocketBroker
import com.zkwz.spatialstudio.platform.HostImageDecodeService
import java.io.File

internal class LabImages(context: Context) : AutoCloseable {
    private val broker = ImageSocketBroker(
        File(context.filesDir, "run/spatialdesktop/image-decode.sock"),
        HostImageDecoder(context, HostImageDecodeService::class.java, NativeBridge::nativeImageValidate)
    )
    override fun close() = broker.close()
}
