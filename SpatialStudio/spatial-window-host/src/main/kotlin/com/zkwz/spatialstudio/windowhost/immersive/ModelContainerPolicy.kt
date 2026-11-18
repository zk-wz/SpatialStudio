package com.zkwz.spatialstudio.windowhost

/** Container-local ordering and casting; never a global pin or a new window family. */
internal data class ModelContainerPolicy(
    val controls: Any,
    val members: Set<Any>,
    val inactiveCasters: Set<Any>,
    val usesLocalWindowLayers: Boolean = false,
    val compactControls: Any? = null,
    val expandedMenu: Any? = null,
    val expandedMenuFocused: Boolean = false,
) {
    /** Managed members with local layers never form a foreground band on another member's focus. */
    fun focusGroup(focused: Boolean): Set<Any> = when {
        expandedMenu != null && expandedMenuFocused -> setOf(expandedMenu)
        focused && !usesLocalWindowLayers -> members + controls
        else -> emptySet()
    }

    /** Outside families are strict ordering boundaries even when a control surface is present. */
    fun arrange(order: List<Any>, localOrder: List<Any> = emptyList()): List<Any> {
        if (usesLocalWindowLayers) {
            val ranks = localOrder.withIndex().associate { it.value to it.index }
            val localFamilies = members + controls + listOfNotNull(expandedMenu)
            return order.toMutableList().also { result ->
                var start = 0
                while (start < result.size) {
                    if (result[start] !in localFamilies) {
                        start++
                        continue
                    }
                    var end = start + 1
                    while (end < result.size && result[end] in localFamilies) end++
                    result.subList(start, end).sortWith(compareBy(
                        { if (it == expandedMenu) 2 else if (it == controls) 1 else 0 },
                        { ranks[it] ?: Int.MAX_VALUE },
                    ))
                    start = end
                }
            }
        }
        val anchor=order.indexOf(controls)
        if(anchor<0)return order
        val ahead=order.drop(anchor+1).filter {it in members}
        if(ahead.isEmpty())return order
        val moving=ahead.toHashSet()
        val result=order.filterNot {it in moving}.toMutableList()
        result.addAll(result.indexOf(controls),ahead)
        return result
    }

    fun controlsPrecedeMember(source: Any, receiver: Any): Boolean =
        usesLocalWindowLayers && (source == controls || source == expandedMenu) && receiver in members

    /** The focused menu owns overlap globally. Other menu precedence is local to the container. */
    fun controlHitPriority(source: Any, receiver: Any): Boolean? = when {
        source == receiver -> null
        expandedMenuFocused && source == expandedMenu -> true
        expandedMenuFocused && receiver == expandedMenu -> false
        controlsPrecedeMember(source, receiver) -> true
        controlsPrecedeMember(receiver, source) -> false
        else -> null
    }

    /** A second caster silhouette shares the family rank but excludes the collapsed bar. */
    fun excludedCasterSurface(source: Any, receiver: Any): Any? =
        compactControls.takeIf { source == controls && controlsPrecedeMember(source, receiver) }

    fun suppressesPin(family: Any)=usesLocalWindowLayers && family in members

    fun canCast(source: Any, receiver: Any): Boolean = source !in inactiveCasters &&
        !((receiver == controls || receiver == expandedMenu) && source in members) &&
        !(usesLocalWindowLayers && source in members && receiver in members)
}

/** Casting is restored at the same complete endpoint as the shared track fade. */
internal fun shellManagedCasterReady(window: ShellPlannedWindow?, alpha: Float): Boolean =
    window?.interactive==true && window.pose!=null && alpha>=1f
