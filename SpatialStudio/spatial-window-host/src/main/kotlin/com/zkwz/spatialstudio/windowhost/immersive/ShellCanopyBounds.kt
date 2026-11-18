package com.zkwz.spatialstudio.windowhost

import kotlin.math.ceil
import kotlin.math.round

/** Initial reference extent, derived from the member edges selected by the user. */
internal object ShellCanopyBounds {
    const val LEFT = -38
    const val RIGHT = 38
    const val BOTTOM = -13
    const val TOP = 19
    const val WIDTH = RIGHT-LEFT
    const val HEIGHT = TOP-BOTTOM

    fun contains(member: ShellCanopyMember): Boolean = member.x>=LEFT && member.y>=BOTTOM &&
        member.x+member.width<=RIGHT && member.y+member.height<=TOP

    /** Reference origins stay on grid lines, including at the extent; body size is independent. */
    fun confine(member: ShellCanopyMember): ShellCanopyMember? {
        val width=ceil(member.width);val height=ceil(member.height)
        if(width>WIDTH || height>HEIGHT)return null
        return member.copy(x=round(member.x).coerceIn(LEFT.toDouble(),RIGHT-width),
            y=round(member.y).coerceIn(BOTTOM.toDouble(),TOP-height),width=width,height=height)
    }
}
