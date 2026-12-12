package com.zkwz.spatialstudio.windowhost

internal data class ModelWindowGroup(val main: Any, val members: Set<Any>, val pinned: Boolean)

/** Shared ordering and casting for the environment and window-level containers. */
internal data class ModelContainerPolicy(
    val controls: Any?,
    val members: Set<Any>,
    val inactiveCasters: Set<Any>,
    val usesLocalWindowLayers: Boolean = false,
    val compactControls: Any? = null,
    val expandedMenu: Any? = null,
    val expandedMenuFocused: Boolean = false,
    val windowGroups: Collection<ModelWindowGroup> = emptyList(),
    val freeWindows: Set<Any> = emptySet(),
) {
    private val groupsByMember = buildMap {
        windowGroups.forEach { group -> group.members.forEach { put(it, group) } }
    }

    fun group(family: Any): ModelWindowGroup? = groupsByMember[family]
    fun sameGroup(first: Any, second: Any): Boolean = group(first)?.members?.contains(second) == true

    /** Managed members with local layers never form a foreground band on another member's focus. */
    fun focusGroup(focused: Boolean): Set<Any> = when {
        expandedMenu != null && expandedMenuFocused -> setOf(expandedMenu)
        focused && !usesLocalWindowLayers && controls != null -> members + controls
        else -> emptySet()
    }

    /** Outside families are strict ordering boundaries even when a control surface is present. */
    fun arrange(order: List<Any>, localOrder: List<Any> = emptyList()): List<Any> {
        val environment = arrangeEnvironment(order, localOrder)
        if (windowGroups.isEmpty()) return environment
        val anchor = windowGroups.associateWith { group ->
            group.main.takeIf { it in environment } ?: environment.lastOrNull { it in group.members }
        }
        val ranks = localOrder.withIndex().associate { it.value to it.index }
        return buildList {
            for (family in environment) {
                val group = group(family)
                if (group == null) add(family)
                else if (anchor[group] == family) {
                    addAll(environment.filter { it in group.members }.sortedBy { ranks[it] ?: Int.MAX_VALUE })
                }
            }
        }
    }

    private fun arrangeEnvironment(order: List<Any>, localOrder: List<Any>): List<Any> {
        if (usesLocalWindowLayers) {
            val ranks = localOrder.withIndex().associate { it.value to it.index }
            val localFamilies = members + listOfNotNull(controls, expandedMenu)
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
        val anchor=controls?.let(order::indexOf) ?: return order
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

    /** A managed member in front yields its overlapping area to the free window behind it. */
    fun freeWindowPrecedesMember(source: Any, receiver: Any): Boolean =
        usesLocalWindowLayers && source in freeWindows && receiver in members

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

    fun canCast(source: Any, receiver: Any): Boolean = !sameGroup(source, receiver) && source !in inactiveCasters &&
        !freeWindowPrecedesMember(receiver, source) &&
        !((receiver == controls || receiver == expandedMenu) && source in members) &&
        !(usesLocalWindowLayers && source in members && receiver in members)
}

/** Casting is restored at the same complete endpoint as the shared track fade. */
internal fun shellManagedCasterReady(window: ShellPlannedWindow?, alpha: Float): Boolean =
    window?.interactive==true && window.pose!=null && alpha>=1f
