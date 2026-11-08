package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Attachment intent for a tool window that may live apart from the window it belongs to. */
internal enum class ShellAccessoryPolicy {
    /** Draws inside the owner again; the independent host window must be reattached by the host. */
    FIXED,

    /** Independent host window whose world pose is the owner pose composed with [ShellAccessoryBinding.relativePose]. */
    FLEX,

    /** Independent host window with its own world pose; the logical owner is retained. */
    DETACHED,

    /** Independent host window fixed at its own Stage-space anchor; owner motion does not move it. */
    ANCHORED,
    ;

    /** Policies whose presented pose is produced by the accessory follower rather than the window motion. */
    val driven: Boolean get() = this == FLEX || this == ANCHORED
}

/**
 * One independent tool's attachment truth. All values are plain Stage-space poses; no Entity,
 * Surface, ViewModel or Window object is retained here.
 *
 * [owner] is null only after the source window disappeared. Such an orphan has no meaningful
 * relative pose and can still be DETACHED or ANCHORED; its [relativePose] is never composed.
 */
internal data class ShellAccessoryBinding(
    val window: WindowId,
    val owner: WindowId?,
    val policy: ShellAccessoryPolicy,
    val relativePose: ShellPose,
    val anchorPose: ShellPose,
)

/**
 * Stage reactions to relationship changes. The store owns only relationship truth;
 * [ShellAccessoryMotion] owns the current presentation and its pose leases.
 */
internal interface ShellAccessoryBoundary {
    fun setPolicy(id: WindowId, policy: ShellAccessoryPolicy): Boolean

    /** The source disappeared; surviving tools lose follow eligibility and remain ordinary windows. */
    fun ownerRemoved(owner: WindowId, followers: List<WindowId>)

    /** The tool was reattached into its owner; it is leaving the independent stage, not surviving. */
    fun attachedTool(window: WindowId)
}

/**
 * Observable attachment store shared by the window host, the scene follower and the hosted tool
 * composition. It publishes once per real relationship change; per-frame pose traffic never
 * writes Compose state.
 */
internal class ShellAccessories {
    private val bindings = mutableStateMapOf<WindowId, ShellAccessoryBinding>()
    private var policyMotion: ShellAccessoryBoundary? = null


    /** Changes when any binding changes; panels re-query their session owner after a transfer. */
    var revision by mutableIntStateOf(0)
        private set

    fun binding(window: WindowId): ShellAccessoryBinding? = bindings[window]

    internal fun forEachBinding(block: (ShellAccessoryBinding) -> Unit) {
        bindings.values.forEach(block)
    }

    /**
     * Records a real detached tool before its composition exists. The poses must already be the
     * measured world poses; the binding is rejected rather than seeded with a fake default.
     */
    fun detach(
        window: WindowId,
        owner: WindowId,
        windowPose: ShellPose,
        ownerPose: ShellPose,
        policy: ShellAccessoryPolicy = ShellAccessoryPolicy.DETACHED,
    ): Boolean {
        if (window == owner || policy == ShellAccessoryPolicy.FIXED) return false
        if (!windowPose.usable() || !ownerPose.usable()) return false
        return publish(
            ShellAccessoryBinding(
                window = window,
                owner = owner,
                policy = policy,
                relativePose = ownerPose.relative(windowPose),
                anchorPose = windowPose,
            ),
        )
    }

    /**
     * Switches an existing detached tool, or creates an orphan binding after its source closed.
     *
     * FLEX needs a live owner and [ownerPose]. DETACHED/ANCHORED also work without one; ANCHORED
     * uses [windowPose] as the real anchor. FIXED is rejected here because it is realised by
     * transferring the session back into the owner.
     */
    fun setPolicy(
        window: WindowId,
        policy: ShellAccessoryPolicy,
        ownerPose: ShellPose?,
        windowPose: ShellPose,
    ): Boolean {
        if (policy == ShellAccessoryPolicy.FIXED || !windowPose.usable()) return false
        val current = bindings[window]
        val owner = current?.owner
        if (policy == ShellAccessoryPolicy.FLEX && (owner == null || ownerPose == null || !ownerPose.usable())) return false
        if (ownerPose != null && !ownerPose.usable()) return false
        val relative = if (owner != null && ownerPose != null) ownerPose.relative(windowPose)
        else current?.relativePose ?: windowPose
        return publish(
            ShellAccessoryBinding(
                window = window,
                owner = owner,
                policy = policy,
                relativePose = relative,
                anchorPose = windowPose,
            ),
        )
    }

    /** Keeps the current relationship but updates the measured relative and/or anchor pose once. */
    fun updatePoses(
        window: WindowId,
        relativePose: ShellPose? = null,
        anchorPose: ShellPose? = null,
    ): Boolean {
        val current = bindings[window] ?: return false
        if (relativePose != null && !relativePose.usable()) return false
        if (anchorPose != null && !anchorPose.usable()) return false
        val next = current.copy(
            relativePose = relativePose ?: current.relativePose,
            anchorPose = anchorPose ?: current.anchorPose,
        )
        return publish(next)
    }

    /** Restores the exact binding captured before a failed session transfer. */
    internal fun restore(binding: ShellAccessoryBinding): Boolean = publish(binding)

    /**
     * The independent tool was reattached (or is being rolled back); no binding remains. The
     * follower only forgets transient follow state: the tool is about to disappear inside its
     * owner, so it must never be resurrected as an independent window here.
     */
    fun attached(window: WindowId): ShellAccessoryBinding? {
        val removed = bindings.remove(window) ?: return null
        revision++
        policyMotion?.attachedTool(window)
        return removed
    }

    /**
     * Forgets [window] and every relationship that mentions it. A closed source window removes
     * the owner relation without touching the detached tool's session or store; the follower is
     * told exactly which tools lost their owner so it can clear derived hiding and restore an
     * independently usable presentation without recreating the closed source.
     */
    fun remove(window: WindowId) {
        val followers = bindings.entries.filter { it.value.owner == window }.map { it.key }
        var changed = bindings.remove(window) != null
        for (id in followers) if (bindings.remove(id) != null) changed = true
        if (changed) revision++
        if (followers.isNotEmpty()) policyMotion?.ownerRemoved(window, followers)
    }

    /** Host-side policy entry point; FIXED is handled by the host as a session transfer. */
    internal fun requestPolicy(window: WindowId, policy: ShellAccessoryPolicy): Boolean =
        policyMotion?.setPolicy(window, policy) == true

    /** Binds the single Stage instance that can read real window poses. */
    internal fun bindMotion(value: ShellAccessoryBoundary): AutoCloseable {
        policyMotion = value
        return AutoCloseable { if (policyMotion === value) policyMotion = null }
    }

    private fun publish(next: ShellAccessoryBinding): Boolean {
        if (!next.windowPoseIsSane()) return false
        val previous = bindings[next.window]
        if (previous != null && previous == next) return false
        bindings[next.window] = next
        revision++
        return true
    }

    private fun ShellAccessoryBinding.windowPoseIsSane(): Boolean =
        owner != window && relativePose.usable() && anchorPose.usable()
}

/** Stage poses must be finite so a rejected drag sample can never become a layout target. */
internal fun ShellPose.usable(): Boolean {
    val p = position
    val r = rotation
    val s = scale
    return p.x.isFinite() && p.y.isFinite() && p.z.isFinite() &&
        r.x.isFinite() && r.y.isFinite() && r.z.isFinite() && r.w.isFinite() &&
        s.isFinite() && s > .00001f
}
