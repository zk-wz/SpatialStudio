package com.zkwz.spatialstudio.windowhost

internal enum class ShellComponentRole { FREE_WINDOW, MANAGED_MEMBER, MANAGED_REGION, RACK_PREVIEW }
internal enum class ShellComponentExposure { NONE, DISCOVERY, VISUAL_ONLY, FOCUS_ONLY, INTERACTIVE }
internal enum class ShellComponentKind {
    BODY, FREE_TOOLBAR, WINDOW_HANDLE, WINDOW_ACTIONS, MEMBER_ACTIONS, MEMBER_RESIZE,
    REGION_NAVIGATION, REGION_MENU, REGION_EMPTY, OPTIONAL_TOOL, REQUIRED_PANEL, PREVIEW,
}
internal data class ShellComponentContext(
    val role: ShellComponentRole, val ready: Boolean, val visible: Boolean, val selected: Boolean = false,
    val modal: Boolean = false, val captured: Boolean = false,
    val managementBlocked: Boolean = false,
    /** Title-handle readiness: the body can accept input before the handle has a real frame. */
    val handleReady: Boolean = ready,
    /** Committed outer bounds can remain movable while a replacement body has failed. */
    val frameReady: Boolean = ready,
    /** Only the window's own frame remains operable while its contents are modal. */
    val ownerFrame: Boolean = true,
)
internal data class ShellComponentSpec(
    val key: Any, val owner: ShellTargetId, val kind: ShellComponentKind,
    val context: () -> ShellComponentContext,
    /** Applies to the existing draw/hit/occlusion/resource bindings, not a second cache. */
    val bind: (ShellComponentExposure) -> Unit,
)
internal class ShellComponentLease internal constructor(private val retire: () -> Unit) : AutoCloseable {
    override fun close() = retire()
}

/**
 * Semantic policy is evaluated once per component and drives the real draw/hit/occlusion/resource
 * leases. Registration applies its initial result even when that result is [ShellComponentExposure.NONE]:
 * creating a component never grants resources before the policy allows them.
 */
internal class ShellComponents : AutoCloseable {
    private class Entry(var spec: ShellComponentSpec) {
        var exposure: ShellComponentExposure? = null
    }
    private val entries = LinkedHashMap<Any, Entry>()
    private var nextPass = 0L
    private var readPass = 0L

    /** Share owner facts between siblings only while evaluating a contiguous read-only pass.
     * Binding a component can revoke capture, retire a target or change the next control's readiness.
     * Registration, input dispatch and reads from inside a bind must always sample live state. */
    inner class WindowSample {
        private var pass = 0L
        private var value: ShellComponentContext? = null

        inline fun read(sample: (ShellComponentContext?) -> ShellComponentContext): ShellComponentContext {
            if (readPass != 0L && readPass == pass) return checkNotNull(value)
            pass = readPass
            return sample(value).also { value = it }
        }
    }
    val leaseCount get() = entries.size
    fun register(spec: ShellComponentSpec): ShellComponentLease {
        check(spec.key !in entries) { "duplicate component instance: ${spec.key}" }
        val entry = Entry(spec); entries[spec.key] = entry
        update(entry)
        return ShellComponentLease {
            if (entries[spec.key] === entry) { entry.spec.bind(ShellComponentExposure.NONE); entries.remove(spec.key) }
        }
    }
    private fun update(entry: Entry) {
        val result = resolve(entry.spec.kind, entry.spec.context())
        if (entry.exposure != result) {
            readPass = 0L
            entry.exposure = result
            entry.spec.bind(result)
        }
    }
    fun tick() {
        try {
            for (entry in entries.values) {
                if (readPass == 0L) readPass = ++nextPass
                update(entry)
            }
        } finally {
            readPass = 0L
        }
    }
    fun exposure(key: Any): ShellComponentExposure = entries[key]?.exposure ?: ShellComponentExposure.NONE
    fun reassignOwner(key: Any, owner: ShellTargetId) {
        entries[key]?.let {
            it.spec = it.spec.copy(owner = owner)
            it.exposure = null
            update(it)
        }
    }
    fun snapshot(): List<Triple<ShellTargetId, ShellComponentKind, ShellComponentExposure>> =
        entries.values.map { Triple(it.spec.owner, it.spec.kind, it.exposure ?: ShellComponentExposure.NONE) }
    fun count(kind: ShellComponentKind) = entries.values.count { it.spec.kind == kind }
    override fun close() { entries.values.forEach { it.spec.bind(ShellComponentExposure.NONE) }; entries.clear() }

    companion object {
        fun resolve(kind: ShellComponentKind, state: ShellComponentContext): ShellComponentExposure {
            if (!state.visible) return ShellComponentExposure.NONE
            val role = state.role
            if (role == ShellComponentRole.RACK_PREVIEW) return if (kind == ShellComponentKind.PREVIEW) {
                if (state.ready) ShellComponentExposure.INTERACTIVE else ShellComponentExposure.VISUAL_ONLY
            } else ShellComponentExposure.NONE
            val exposed = when (kind) {
                ShellComponentKind.BODY -> role != ShellComponentRole.MANAGED_REGION
                ShellComponentKind.FREE_TOOLBAR -> role == ShellComponentRole.FREE_WINDOW
                ShellComponentKind.WINDOW_HANDLE -> role == ShellComponentRole.FREE_WINDOW || role == ShellComponentRole.MANAGED_MEMBER
                ShellComponentKind.MEMBER_RESIZE ->
                    role == ShellComponentRole.FREE_WINDOW ||
                        role == ShellComponentRole.MANAGED_MEMBER
                ShellComponentKind.WINDOW_ACTIONS -> when (role) {
                    ShellComponentRole.FREE_WINDOW -> true
                    ShellComponentRole.MANAGED_MEMBER -> true
                    else -> false
                }
                ShellComponentKind.MEMBER_ACTIONS -> role == ShellComponentRole.MANAGED_MEMBER && state.selected
                ShellComponentKind.REGION_NAVIGATION, ShellComponentKind.REGION_MENU,
                ShellComponentKind.REGION_EMPTY -> role == ShellComponentRole.MANAGED_REGION
                ShellComponentKind.OPTIONAL_TOOL -> role == ShellComponentRole.FREE_WINDOW || state.selected || state.captured
                ShellComponentKind.REQUIRED_PANEL -> role != ShellComponentRole.MANAGED_REGION
                ShellComponentKind.PREVIEW -> false
            }
            if (!exposed) return ShellComponentExposure.NONE
            if (kind == ShellComponentKind.REGION_EMPTY) return ShellComponentExposure.VISUAL_ONLY
            val movesOrResizesOwner = state.ownerFrame &&
                (kind == ShellComponentKind.WINDOW_HANDLE || kind == ShellComponentKind.MEMBER_RESIZE)
            // A modal gates business input independently of the owner's move and resize controls.
            if (state.modal && !movesOrResizesOwner && kind != ShellComponentKind.REQUIRED_PANEL) {
                return if (kind == ShellComponentKind.BODY && state.ready) ShellComponentExposure.FOCUS_ONLY
                    else ShellComponentExposure.VISUAL_ONLY
            }
            if(state.managementBlocked && (kind==ShellComponentKind.WINDOW_HANDLE ||
                    kind==ShellComponentKind.WINDOW_ACTIONS || kind==ShellComponentKind.FREE_TOOLBAR ||
                    kind==ShellComponentKind.MEMBER_RESIZE))
                return ShellComponentExposure.VISUAL_ONLY
            val ready = when {
                // The handle owns its own real frame and committed outer geometry; a body that is
                // still resizing must not turn the title drag into a visual-only highlight.
                kind == ShellComponentKind.WINDOW_HANDLE -> state.handleReady
                kind == ShellComponentKind.MEMBER_RESIZE ->
                    state.frameReady || state.captured
                kind == ShellComponentKind.WINDOW_ACTIONS -> state.frameReady
                else -> state.ready
            }
            if (!ready) {
                // A held title retains its existing lease while its raster is replaced;
                // this does not grant a new grab or certify the body and unrelated controls.
                if (state.captured && kind == ShellComponentKind.WINDOW_HANDLE)
                    return ShellComponentExposure.INTERACTIVE
                return ShellComponentExposure.VISUAL_ONLY
            }
            return if (kind == ShellComponentKind.MEMBER_RESIZE)
                ShellComponentExposure.DISCOVERY else ShellComponentExposure.INTERACTIVE
        }
    }
}
