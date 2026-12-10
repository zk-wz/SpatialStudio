package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.math.EulerAngles
import java.io.File

/** Archived model references retain their original file extension and runtime format. */
enum class PlacementFileFormat(val extension: String, internal val sdkFormat: ModelFormat) {
    GLB("glb", ModelFormat.GLTF), USDZ("usdz", ModelFormat.USD), STL("stl", ModelFormat.STL)
}

enum class DeskWidgetKind(internal val presentationYaw: Float = 0f, internal val defaultScale: Float = 1f) {
    NOTEBOOK(30f), CALENDAR(defaultScale = .75f), CLOCK(defaultScale = .70f), AUDIO_VISUALIZER(defaultScale = 1.80f);

    internal val designTurn = if (presentationYaw == 0f) null else EulerAngles(yaw = presentationYaw).toQuat()
    internal val menuCounterTurn = designTurn?.conjugate()
}

sealed interface PlacementModel {
    data object CUBOID : PlacementModel
    data class Prop(val kind: DeskPropKind) : PlacementModel
    data class Widget(val kind: DeskWidgetKind, val widgetId: String) : PlacementModel
    data class Imported(val id: String, val title: String, val format: PlacementFileFormat) : PlacementModel
}

/** Stable model identities outlive catalog deletion so saved worlds never depend on the source file. */
internal class PlacementModelLibrary(private val root: File) {
    fun file(model: PlacementModel.Imported): File = File(File(root, model.id), "model.${model.format.extension}")
}
