package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/** A real grid destination. Its integer centre is the same input accepted by Join. */
internal data class OnboardingCanopyTarget(val member: ShellCanopyMember, val centre: Pair<Int,Int>? = null) {
    private val tolerance get() = maxOf(2.0,minOf(member.width,member.height)*.25)
    fun nearCentre(value: Pair<Int,Int>) = centre?.let {abs(value.first-it.first)<=tolerance &&
        abs(value.second-it.second)<=tolerance} == true
    fun nearOrigin(x: Double,y: Double) = abs(x-member.x)<=tolerance && abs(y-member.y)<=tolerance
    fun matches(value: ShellCanopyMember?) = value != null && value.id==member.id &&
        value.x==member.x && value.y==member.y && value.width==member.width && value.height==member.height
}

internal fun onboardingCanopyJoinTarget(natural: ShellCanopyMember, occupied: List<ShellCanopyMember>,
    right: Boolean): OnboardingCanopyTarget? {
    val main=occupied.firstOrNull()
    val goalX=if(main==null)-natural.width/2 else if(right)occupied.maxOf {it.x+it.width}+1 else occupied.minOf {it.x}-natural.width-1
    val goalY=if(main==null)-natural.height/2 else main.y+(main.height-natural.height)/2
    val candidates=buildList {
        for(x in ShellCanopyBounds.LEFT..ShellCanopyBounds.RIGHT)for(y in ShellCanopyBounds.BOTTOM..ShellCanopyBounds.TOP) {
            val centre=x to y
            val member=ShellCanopyBounds.confine(natural.copy(x=round(x-natural.width/2),y=round(y-natural.height/2)))?:continue
            // Clamped edge origins must still use a centre that projects inside the drawn frame.
            if(abs(x-(member.x+member.width/2))>.51 || abs(y-(member.y+member.height/2))>.51)continue
            if(occupied.any {ShellCanopyPacking.overlaps(it,member)})continue
            add(OnboardingCanopyTarget(member,centre))
        }
    }
    return candidates.minByOrNull {abs(it.member.x-goalX)+abs(it.member.y-goalY)*2}
}

/** Select a feasible contact which actually pushes a neighbour, not merely an empty slot. */
internal fun onboardingCanopyMoveTarget(member: ShellCanopyMember, occupied: List<ShellCanopyMember>): OnboardingCanopyTarget? {
    val candidates=occupied.filter {it.id!=member.id}.flatMap {other ->
        val x=(other.x+(other.width-member.width)/2).roundToInt()
        val y=(other.y+(other.height-member.height)/2).roundToInt()
        (-2..2).flatMap {dx ->(-2..2).map {dy -> member.copy(x=(x+dx).toDouble(),y=(y+dy).toDouble())}}
    }.filter {ShellCanopyBounds.contains(it) && it!=member}
        .sortedBy {abs(it.x-member.x)+abs(it.y-member.y)}
    return candidates.firstNotNullOfOrNull {target ->
        val packed=ShellCanopyPacking.edit(occupied,occupied.map {if(it.id==member.id)target else it},member.id)
            ?:return@firstNotNullOfOrNull null
        if(packed.none {next ->next.id!=member.id && occupied.any {old ->old.id==next.id &&
                (abs(next.x-old.x)+abs(next.y-old.y)>=2)}})null else OnboardingCanopyTarget(target)
    }
}
