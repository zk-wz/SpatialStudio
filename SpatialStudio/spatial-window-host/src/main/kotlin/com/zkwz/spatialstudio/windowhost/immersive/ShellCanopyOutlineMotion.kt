package com.zkwz.spatialstudio.windowhost

/** Visual interpolation only; the desktop retains the integer landing rectangle and commit. */
internal class ShellCanopyOutlineMotion {
    private var target: ShellCanopyOutline?=null
    private var channels=emptyList<ShellScalarMotion>()
    val running get()=channels.any {it.running}

    fun target(value: ShellCanopyOutline?,now: Long,reduced: Boolean) {
        if(value==null) {clear();return}
        val before=target
        val values=listOf(value.member.x,value.member.y,value.member.width,value.member.height)
        if(before==null || before.member.id!=value.member.id || before.reference!=value.reference ||
            before.preferences.canopyGeometryKey!=value.preferences.canopyGeometryKey) {
            channels=values.map {ShellScalarMotion(it.toFloat())}
        } else for(i in values.indices)channels[i].target(values[i].toFloat(),now,reduced)
        target=value
    }
    fun sample(now: Long): ShellCanopyOutline? {
        channels.forEach {it.tick(now)}
        val value=target?:return null
        return value.copy(member=value.member.copy(x=channels[0].value.toDouble(),y=channels[1].value.toDouble(),
            width=channels[2].value.toDouble(),height=channels[3].value.toDouble()))
    }
    fun pause(now: Long) {channels.forEach {it.pause(now)}}
    fun resume(now: Long) {channels.forEach {it.resume(now)}}
    fun clear() {target=null;channels=emptyList()}
}
