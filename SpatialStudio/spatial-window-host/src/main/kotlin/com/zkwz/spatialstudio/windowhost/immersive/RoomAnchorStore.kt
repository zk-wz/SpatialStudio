package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import java.util.UUID

/** Only this device's anchor UUID and object-relative transform leave the sensing session. Main-thread callers. */
internal object RoomAnchorStore {
    internal const val RETIRED = "retire:"
    data class Binding(val uuid: UUID, val offset: ShellPose)
    private val writes = mutableMapOf<String,Any>()
    internal fun preferences(context: Context) = context.getSharedPreferences("room-anchor-bindings",Context.MODE_PRIVATE)
    internal fun read(context: Context,key: String): Binding? = preferences(context).getString(key,null)?.let {
        val parts=it.split('|')
        Binding(UUID.fromString(parts[0]),ShellPose(Vector3(parts[1].toFloat(),parts[2].toFloat(),parts[3].toFloat()),
            Quat(parts[4].toFloat(),parts[5].toFloat(),parts[6].toFloat(),parts[7].toFloat()),parts[8].toFloat()))
    }
    fun forget(context: Context,key: String) {
        invalidate(key)
        val old=read(context,key) ?: return
        preferences(context).edit().remove(key).putBoolean(RETIRED+old.uuid,true).apply()
    }
    internal fun invalidate(key: String) { writes.remove(key) }
    internal fun begin(key: String) = Any().also { writes[key]=it }
    internal fun consume(key: String,token: Any): Boolean {
        if (writes[key] !== token) return false
        writes.remove(key); return true
    }
    internal fun install(context: Context,key: String,uuid: UUID,offset: ShellPose) {
        val edit=preferences(context).edit()
        val old=read(context,key)?.uuid
        if (old!=null && old!=uuid) edit.putBoolean(RETIRED+old,true)
        val p=offset.position; val q=offset.rotation
        edit.putString(key,"$uuid|${p.x}|${p.y}|${p.z}|${q.x}|${q.y}|${q.z}|${q.w}|${offset.scale}").apply()
    }
    internal fun retire(context: Context,uuid: UUID) {
        preferences(context).edit().putBoolean(RETIRED+uuid,true).apply()
    }
}
