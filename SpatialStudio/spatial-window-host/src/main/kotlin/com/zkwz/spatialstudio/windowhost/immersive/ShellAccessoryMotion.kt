package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId

internal object ShellAccessoryPoseRules {
    fun logicalTarget(binding: ShellAccessoryBinding, ownerTarget: ShellPose?): ShellPose? = when (binding.policy) {
        ShellAccessoryPolicy.FLEX -> ownerTarget?.compose(binding.relativePose)
        ShellAccessoryPolicy.ANCHORED -> binding.anchorPose
        else -> null
    }
    fun presented(binding: ShellAccessoryBinding, ownerPresented: ShellPose?, manipulating: Boolean): ShellPose? {
        if (manipulating) return null
        return logicalTarget(binding,ownerPresented)
    }
    fun releasedRelative(binding: ShellAccessoryBinding,ownerPresented: ShellPose,windowPresented: ShellPose): ShellPose? =
        if(binding.policy==ShellAccessoryPolicy.FLEX)ownerPresented.relative(windowPresented)else null
    fun releasedAnchor(binding: ShellAccessoryBinding,windowPresented: ShellPose): ShellPose? =
        if(binding.policy==ShellAccessoryPolicy.ANCHORED)windowPresented else null
}

/**
 * Real attachment relations remain independent of desktop membership and business sessions.
 *
 * A frame touches only actually resident windows: relationships of cold tools are never scanned.
 * FLEX intent is decided by the owner's business record, not by a live ModelWindow, so a parked
 * owner hides its followers instead of turning them into free windows. Derived hiding is a
 * temporary resident flag and never becomes the user's minimize truth.
 */
internal class ShellAccessoryMotion(private val scene: ImmersiveScene) : ShellAccessoryBoundary, AutoCloseable {
    private val accessories=scene.host.workspace.accessories
    private val registration=accessories.bindMotion(this)
    private val leases=mutableMapOf<WindowId,ShellPoseLease>()
    /** Resident tools hidden by their owner; cleared as soon as the real owner shows them again. */
    private val hiddenByOwner=hashSetOf<WindowId>()
    private val anchoredInstances=HashSet<WindowId>()
    private var closed=false

    private fun userMinimized(id: WindowId): Boolean =
        scene.host.workspace.metadata.get(id,ShellMetadata.windowOptions)?.minimized==true

    private fun recordAlive(id: WindowId?): Boolean {
        val window=id?:return false
        val record=scene.host.registry.windows.value[window]?:return false
        return record.state==WindowState.OPEN || record.state==WindowState.OPENING
    }

    /**
     * Whether this tool's relation currently provides its presented pose. ANCHORED never needs the
     * owner; FLEX keeps its intent while the owner business record exists, even when the owner's
     * Stage endpoint is cold.
     */
    fun isDriven(id: WindowId): Boolean {
        if(closed)return false
        val binding=accessories.binding(id)?:return false
        val child=scene.windows[id]?:return false
        if(!child.placed || child.minimized || child.manipulating || child.managed)return false
        return when(binding.policy) {
            ShellAccessoryPolicy.ANCHORED ->true
            ShellAccessoryPolicy.FLEX ->recordAlive(binding.owner)
            else ->false
        }
    }

    /** Only releases leases that no longer describe a real follow; never resurrects a hidden tool. */
    fun beforeFrame() {
        if(closed)return
        val iterator=leases.iterator()
        while(iterator.hasNext()) {
            val (id,lease)=iterator.next()
            if(lease.valid && isDriven(id))continue
            lease.close();iterator.remove()
        }
    }

    /** Follows the resident attachments once per real Stage frame. */
    fun afterFrame() {
        if(closed)return
        for ((id,child) in scene.windows) {
            if(scene.shell.transitions.affects(id) || scene.shell.presentationBlocked(id)) {
                leases.remove(id)?.close();continue
            }
            val binding=accessories.binding(id)
            if(binding==null) {
                leases.remove(id)?.close();hiddenByOwner.remove(id)
                continue
            }
            if(!child.placed || child.manipulating || child.managed) {
                leases.remove(id)?.close()
                continue
            }
            when(binding.policy) {
                ShellAccessoryPolicy.FLEX ->followFlex(binding,child)
                ShellAccessoryPolicy.ANCHORED ->{
                    val current=if(anchoredInstances.add(id)) {
                        accessories.updatePoses(id,anchorPose=child.shellPose())
                        checkNotNull(accessories.binding(id))
                    } else binding
                    followAnchored(current,child)
                }
                else ->{
                    leases.remove(id)?.close()
                    if(hiddenByOwner.remove(id) && !userMinimized(id))child.minimize(false)
                }
            }
        }
    }

    private fun followFlex(binding: ShellAccessoryBinding,child: ModelWindow) {
        val id=child.id
        val ownerId=binding.owner
        if(ownerId==null || !recordAlive(ownerId)) {
            // The relationship is stale; the owner-close boundary removes it. Never float the tool.
            leases.remove(id)?.close()
            return
        }
        val owner=scene.windows[ownerId]
        val ownerHidden=owner==null || !scene.shell.presentationShown(ownerId)
        if(ownerHidden) {
            leases.remove(id)?.close()
            if(userMinimized(id)){hiddenByOwner.remove(id);return}
            if(child.minimized){hiddenByOwner.add(id);return}
            scene.releaseInput(child)
            child.minimize(true)
            hiddenByOwner.add(id)
            return
        }
        if(child.minimized) {
            if(!hiddenByOwner.remove(id))return
            if(userMinimized(id))return
            child.minimize(false)
        }
        val visibleOwner=owner?:return
        val pose=ShellAccessoryPoseRules.presented(binding,visibleOwner.shellPose(),child.manipulating)?:return
        val lease=leases[id]?.takeIf {it.valid}?:scene.scheduler.acquire(child.poseTarget,ShellPoseDriver.ACCESSORY)?.also {leases[id]=it}?:return
        scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,visibleOwner.desktopAlpha)
    }

    private fun followAnchored(binding: ShellAccessoryBinding,child: ModelWindow) {
        val id=child.id
        if(child.minimized) {
            leases.remove(id)?.close()
            return
        }
        val pose=ShellAccessoryPoseRules.presented(binding,null,child.manipulating)?:return
        val lease=leases[id]?.takeIf {it.valid}?:scene.scheduler.acquire(child.poseTarget,ShellPoseDriver.ACCESSORY)?.also {leases[id]=it}?:return
        scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,1f)
    }

    /**
     * Command boundary: the owner actually became visible/hidden. Called after Main commits the
     * owner's target, so a cold FLEX follower is only rebuilt once its owner can be seen.
     */
    fun presentationChanged(ownerId: WindowId, visible: Boolean) {
        if(closed)return
        accessories.forEachBinding {binding ->
            if(binding.policy!=ShellAccessoryPolicy.FLEX || binding.owner!=ownerId)return@forEachBinding
            val id=binding.window
            if(visible) {
                scene.shell.setDerivedHidden(id,false)
                if(userMinimized(id)){hiddenByOwner.remove(id);return@forEachBinding}
                hiddenByOwner.remove(id)
                // Real endpoint restore; an existing instance is only unminimized and never focused.
                scene.shell.restoreFollower(id)
            } else {
                scene.shell.setDerivedHidden(id,true)
                leases.remove(id)?.close()
                val child=scene.windows[id]?:return@forEachBinding
                if(userMinimized(id)){hiddenByOwner.remove(id);return@forEachBinding}
                if(child.minimized) {
                    hiddenByOwner.add(id)
                } else {
                    scene.releaseInput(child)
                    child.minimize(true)
                    hiddenByOwner.add(id)
                }
            }
        }
    }

    /**
     * A FLEX child with an active user operation keeps its owner's management commands BUSY. Only
     * resident children are consulted; ANCHORED/DETACHED never block owner navigation.
     */
    fun blocksOwner(id: WindowId): Boolean {
        if(closed)return false
        for ((childId,child) in scene.windows) {
            val binding=accessories.binding(childId)?:continue
            if(binding.policy!=ShellAccessoryPolicy.FLEX || binding.owner!=id)continue
            if(scene.interactions.capture?.window==childId || child.dragging)return true
            if(scene.panels.modal(childId) || scene.imeActive(childId) ||
                scene.focused==childId && child.hostUiView?.findFocus()?.onCheckIsTextEditor()==true)return true
            if(scene.sink.hasActiveGuestDrag(childId))return true
            if(child.resizeMotion.busy)return true
        }
        return false
    }

    /**
     * Scene park/close retired this presentation instance. Only transient follow state dies with
     * it: the business binding and the shell's persistent derived-hidden eligibility stay for the
     * Main caller that knows whether the owner was restored or truly closed.
     */
    fun retired(id: WindowId) {
        leases.remove(id)?.close()
        hiddenByOwner.remove(id)
        anchoredInstances.remove(id)
    }

    override fun ownerRemoved(owner: WindowId, followers: List<WindowId>) {
        if(followers.isEmpty())return
        for (id in followers) {
            leases.remove(id)?.close()
            hiddenByOwner.remove(id)
            // The source is gone; this tool is an ordinary window again.
            scene.shell.setDerivedHidden(id,false)
            if(closed)continue
            // A tool that is itself really closing is not resurrected by its source going away.
            if(!recordAlive(id))continue
            if(id in scene.host.workspace.desktop.state.value.membership)continue
            if(userMinimized(id))continue
            if(!scene.shell.restoreFollower(id))continue
            val child=scene.windows[id]?:continue
            presentIndependent(id,child.shellPose())
        }
    }

    override fun attachedTool(window: WindowId) {
        leases.remove(window)?.close()
        hiddenByOwner.remove(window)
        scene.shell.setDerivedHidden(window,false)
    }

    fun released(id: WindowId) {
        val binding=accessories.binding(id)?:return
        val child=scene.windows[id]?.takeIf {it.placed}?:return
        when(binding.policy) {
            ShellAccessoryPolicy.FLEX ->binding.owner?.let(scene.windows::get)?.takeIf {it.placed}?.let {owner ->
                accessories.updatePoses(id,relativePose=owner.shellPose().relative(child.shellPose()))
            }
            ShellAccessoryPolicy.ANCHORED ->accessories.updatePoses(id,anchorPose=child.shellPose())
            else ->Unit
        }
    }

    override fun setPolicy(id: WindowId,policy: ShellAccessoryPolicy): Boolean {
        if(closed || policy==ShellAccessoryPolicy.FIXED)return false
        val child=scene.windows[id]?.takeIf {it.placed}?:return false
        if(child.managed && policy!=ShellAccessoryPolicy.DETACHED)return false
        val binding=accessories.binding(id)
        val owner=binding?.owner?.let(scene.windows::get)?.takeIf {it.placed}
        if(policy==ShellAccessoryPolicy.FLEX && owner==null)return false
        leases.remove(id)?.close()
        val changed=accessories.setPolicy(id,policy,owner?.shellPose(),child.shellPose())
        if(!changed)return false
        val previous=binding?.policy
        if(previous!=null && previous!=policy) {
            // Leaving the FLEX relation also leaves owner-driven residency: the tool is independent.
            if(hiddenByOwner.remove(id) && !userMinimized(id))child.minimize(false)
            if(previous==ShellAccessoryPolicy.FLEX)scene.shell.setDerivedHidden(id,false)
        }
        if(policy==ShellAccessoryPolicy.FLEX) {
            val visible=owner!=null && !owner.minimized && scene.shell.isInteractive(owner.id)
            scene.shell.setDerivedHidden(id,!visible)
        }
        if(policy==ShellAccessoryPolicy.DETACHED && previous?.driven==true && !child.minimized)
            child.releaseFromContainer()
        else {
            scene.shell.adoptPose(id)
            if(policy!=ShellAccessoryPolicy.FLEX)presentIndependent(id,child.shellPose())
        }
        return true
    }

    /**
     * Presents one already-real tool exactly once at its own pose. A direct/resize/other accessory
     * gesture keeps its lease: this recovery never steals an active gesture.
     */
    private fun presentIndependent(id: WindowId,pose: ShellPose) {
        if(!pose.usable())return
        val child=scene.windows[id]?:return
        if(!child.placed || child.minimized)return
        leases.remove(id)?.close()
        val lease=scene.scheduler.acquire(child.poseTarget,ShellPoseDriver.DESKTOP)
        if(lease==null) {scene.scheduler.setAlpha(child.poseTarget,1f);return}
        scene.scheduler.presentDirect(lease,pose.position,pose.rotation,pose.scale,1f)
        lease.close()
    }

    override fun close() {if(closed)return;closed=true;registration.close();leases.values.forEach {it.close()};leases.clear();hiddenByOwner.clear();anchoredInstances.clear()}
}
