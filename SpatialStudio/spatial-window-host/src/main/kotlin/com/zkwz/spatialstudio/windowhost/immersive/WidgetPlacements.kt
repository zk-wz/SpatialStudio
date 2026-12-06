package com.zkwz.spatialstudio.windowhost

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Keep the existing raw widget preference keys; prop IDs are independently namespaced. */
internal val ModelWorldObject.desktopKey: String? get() = when (val item = model) {
    is PlacementModel.Widget -> item.widgetId
    is PlacementModel.Prop -> propId?.let { "prop:$it" }
    else -> null
}

/** Active desktop items, distinct from named world snapshots. Saving a pose never serializes note text. */
internal class WidgetPlacements(context: Context) {
    private val preferences = context.getSharedPreferences("placed-widgets", Context.MODE_PRIVATE)
    private val attachments = context.getSharedPreferences("placed-prop-bindings", Context.MODE_PRIVATE)

    suspend fun readBindings(objects: List<ModelWorldObject>): Map<String,PropBinding> = withContext(Dispatchers.IO) {
        val reader = ModelWorldCodec.BindingReader(objects)
        attachments.all.mapValues { (key,value) -> reader.decode(key,JSONObject(value as String)) }
    }

    fun putBinding(key: String, binding: PropBinding?) {
        val edit = attachments.edit()
        if (binding == null) edit.remove(key) else edit.putString(key,ModelWorldCodec.encodeBinding(binding).toString())
        edit.apply()
    }

    fun replaceBindings(bindings: Map<String,PropBinding>) {
        val edit = attachments.edit().clear()
        for ((key,binding) in bindings) edit.putString(key,ModelWorldCodec.encodeBinding(binding).toString())
        edit.apply()
    }

    suspend fun read(): List<ModelWorldObject> = withContext(Dispatchers.IO) {
        preferences.all.values.map { ModelWorldCodec.decodeObject(JSONObject(it as String)) }
    }

    fun put(record: ModelWorldObject) {
        val key = record.desktopKey ?: return
        preferences.edit().putString(key, ModelWorldCodec.encodeObject(record).toString()).apply()
    }

    fun remove(id: String) { preferences.edit().remove(id).apply() }

    fun replace(records: List<ModelWorldObject>) {
        val editor = preferences.edit().clear()
        for (item in records) {
            val key = item.desktopKey ?: continue
            editor.putString(key, ModelWorldCodec.encodeObject(item).toString())
        }
        editor.apply()
    }
}
