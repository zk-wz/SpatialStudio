package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.AssetBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A face borrows its placement Entity. Main and portal faces are released before their scene assets. */
internal interface DeskWidgetFace : AutoCloseable {
    fun step(nowNs: Long, reduced: Boolean): Boolean
}

internal interface DeskWidgetAssets : AutoCloseable {
    fun create(): Entity
    fun bind(root: Entity, widgetId: String, wake: () -> Unit): DeskWidgetFace

    companion object {
        suspend fun load(kind: DeskWidgetKind, context: Context, months: CalendarWidgetMonths,
            aperture: WidgetApertureMaterials): DeskWidgetAssets {
            // Cancellation on the return from IO must not strand a fully preloaded native bundle.
            var pending: AssetBundle? = null
            var prepared: DeskWidgetAssets? = null
            return try {
                withContext(Dispatchers.IO) {
                    val app = context.applicationContext
                    when (kind) {
                        DeskWidgetKind.CALENDAR -> {
                            val bundle = AssetBundle.load("asset://models/Calendar/Calendar.bundle").also { pending = it }
                            bundle.preloadModel(DeskCalendarAssets.NEXT)
                            bundle.preloadModel(DeskCalendarAssets.PREVIOUS)
                            DeskCalendarAssets(app, months, bundle, aperture)
                        }
                        DeskWidgetKind.CLOCK -> {
                            val bundle = AssetBundle.load("asset://models/Clock/Clock.bundle").also { pending = it }
                            bundle.preloadModel(DeskClockAssets.SCENE)
                            DeskClockAssets(app, bundle, ClockGlyphBook.read(app))
                        }
                        DeskWidgetKind.AUDIO_VISUALIZER -> (app as SpatialWindowHostProvider).let {
                            val bundle = AssetBundle.load("asset://materials/AudioOrb.bundle").also { pending = it }
                            AudioDiscAssets(it.guestSpectrum, it.windowHost.audioDiscSettings, aperture, bundle)
                        }
                        DeskWidgetKind.NOTEBOOK -> error("The notebook owns its separate paper rig")
                    }.also { prepared = it; pending = null }
                }.also { prepared = null }
            } finally { prepared?.close(); pending?.close() }
        }
    }
}

internal abstract class DeskTimeWidgetAssets(protected val bundle: AssetBundle, private vararg val scenes: String) : DeskWidgetAssets {
    override fun create(): Entity = bundle.loadModel(scenes.first())
    override fun close() {
        try { scenes.forEach(bundle::releaseModel) } finally { bundle.close() }
    }
}

internal fun Entity.widgetChild(name: String): Entity = getChildren().single { it.getName() == name }
