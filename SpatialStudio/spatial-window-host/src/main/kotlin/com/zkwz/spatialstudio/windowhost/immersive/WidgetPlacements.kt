package com.zkwz.spatialstudio.windowhost

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Active desktop items, distinct from named world snapshots. Saving a pose never serializes note text. */
internal class WidgetPlacements(context: Context) {
    private val preferences = context.getSharedPreferences("placed-widgets", Context.MODE_PRIVATE)

    suspend fun read(): List<ModelWorldObject> = withContext(Dispatchers.IO) {
        preferences.all.values.map { ModelWorldCodec.decodeObject(JSONObject(it as String)) }
    }

    fun put(record: ModelWorldObject) {
        val model = record.model as PlacementModel.DeskNote
        preferences.edit().putString(model.widgetId, ModelWorldCodec.encodeObject(record).toString()).apply()
    }

    fun remove(id: String) { preferences.edit().remove(id).apply() }

    fun replace(records: List<ModelWorldObject>) {
        val editor = preferences.edit().clear()
        for (item in records) {
            val model = item.model as? PlacementModel.DeskNote ?: continue
            editor.putString(model.widgetId, ModelWorldCodec.encodeObject(item).toString())
        }
        editor.apply()
    }
}
