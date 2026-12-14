package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.cos
import kotlin.math.sin

/** Stable semantic identity for the attached translation panel; never derived from titles. */
internal const val TRANSLATION_ACCESSORY_PANEL_KEY = "translation"

/** Shared by panel counterparts; the caller owns visibility, the registry owns exit lifetime. */
data class WorkspacePanelMotion(val enterMillis: Int = 180, val exitMillis: Int = 120,
    val initialScale: Float = .92f, val slideDp: Float = 12f) {
    init {require(enterMillis>=0 && exitMillis>=0 && initialScale>0f && initialScale<=1f)}
}
internal data class ModelPanelPlacement(val anchor: NormalizedPoint3D,val alignment: AugmentContentAlignment,
    val offsetPx: com.pico.spatial.core.math.Vector3,val rotation: Rotation3D?)
internal class ModelPopupPlacement(val provider: androidx.compose.ui.window.PopupPositionProvider,
    val direction: LayoutDirection,val sourceKey: Any?,val clipping: Boolean) {
    var anchor by mutableStateOf(IntRect.Zero)
    var viewport by mutableStateOf(IntSize.Zero)
}
internal enum class ModelPanelAnchor { LEFT, RIGHT, TOP, BOTTOM, CENTER }
/** A stable attachment can share the currently displayed window's input and layer ownership. */
internal interface ModelPanelOwnerKey {
    val windowOwner: WindowId
}

internal data class ModelPanelPresentation(
    val anchor: ModelPanelAnchor, val modal: Boolean, val widthM: Float?, val onDismiss: (() -> Unit)?,
    val placement: ModelPanelPlacement?, val motion: WorkspacePanelMotion, val popup: ModelPopupPlacement?,
    val dismissOnBack: Boolean, val dismissOnOutside: Boolean,
    /** Distance below the owner body for a BOTTOM anchor; the bottom bar owns its own clearance. */
    val bottomGapM: Float = .12f,
    val pose: ShellPose? = null,
    val receivesKeyboardInput: Boolean = false,
    val resize: ModelPanelResizeSpec? = null,
    /** Null is a normal panel; false retains resources without presenting; true waits for this opening's frame. */
    val retainedVisibility: Boolean? = null,
)
/**
 * Final parent-local bounds of one attached panel, derived only from its target transform and real
 * geometry: no Entity, View or flow. Animation keeps the same target, so only a genuine change
 * rebuilds the rectangle and the owner performs one geometry reflow.
 */
internal class ModelPanelEnvelope {
    var rect: ShellFrameRect?=null
        private set
    private var geometry: ModelGeometry?=null
    private var px=0f;private var py=0f;private var pz=0f
    private var sx=1f;private var sy=1f;private var sz=1f
    private var qx=0f;private var qy=0f;private var qz=0f;private var qw=1f

    /** True only when the target envelope changed; an unchanged target is an O(1) no-allocation miss. */
    fun update(geometry: ModelGeometry,position: Vector3,scale: Vector3,rotation: Quat): Boolean {
        if(this.geometry===geometry && position.x==px && position.y==py && position.z==pz &&
            scale.x==sx && scale.y==sy && scale.z==sz &&
            rotation.x==qx && rotation.y==qy && rotation.z==qz && rotation.w==qw) return false
        val halfX=rotation.rotateVector(Vector3(geometry.widthM*scale.x/2f,0f,0f))
        val halfY=rotation.rotateVector(Vector3(0f,geometry.heightM*scale.y/2f,0f))
        val rx=abs(halfX.x)+abs(halfY.x)
        val ry=abs(halfX.y)+abs(halfY.y)
        rect=ShellFrameRect(position.x-rx,position.y-ry,position.x+rx,position.y+ry)
        this.geometry=geometry;px=position.x;py=position.y;pz=position.z
        sx=scale.x;sy=scale.y;sz=scale.z;qx=rotation.x;qy=rotation.y;qz=rotation.z;qw=rotation.w
        return true
    }
}

internal class ModelPanelEntry(
    val key: Any,
    private val initialOwner: WindowId?,
    anchor: ModelPanelAnchor,
    modal: Boolean,
    widthM: Float?,
    onDismiss: (() -> Unit)?,
    val content: @Composable () -> Unit,
    placement: ModelPanelPlacement? = null,
    motion: WorkspacePanelMotion = WorkspacePanelMotion(),
    popup: ModelPopupPlacement? = null,
    val parentKey: Any? = null,
    dismissOnBack: Boolean = true,
    dismissOnOutside: Boolean = false,
    val semanticKey: String? = null,
    bottomGapM: Float = .12f,
    receivesKeyboardInput: Boolean = false,
    /** This panel is the owner's current body editor; the existing body owns its hit plane. */
    val replacesBodyInput: Boolean = false,
) {
    val owner: WindowId? get()=(key as? ModelPanelOwnerKey)?.windowOwner?:initialOwner
    var presentation by mutableStateOf(ModelPanelPresentation(anchor,modal,widthM,onDismiss,placement,motion,popup,dismissOnBack,dismissOnOutside,bottomGapM,
        receivesKeyboardInput=receivesKeyboardInput))
        internal set
    val anchor get()=presentation.anchor
    val modal get()=presentation.modal
    val widthM get()=presentation.widthM
    val onDismiss get()=presentation.onDismiss
    val placement get()=presentation.placement
    val motion get()=presentation.motion
    val popup get()=presentation.popup
    val dismissOnBack get()=presentation.dismissOnBack
    val dismissOnOutside get()=presentation.dismissOnOutside
    val bottomGapM get()=presentation.bottomGapM
    val pose get()=presentation.pose
    // The keyboard binding and editor host observe this bit, never placement or popup geometry.
    val receivesKeyboardInput by derivedStateOf(structuralEqualityPolicy()) {presentation.receivesKeyboardInput}
    val resizeSpec get()=presentation.resize
    var visibilityRevision by mutableLongStateOf(0L)
        private set
    private var committedVisibilityRevision by mutableLongStateOf(-1L)
    val presented get()=when(presentation.retainedVisibility) {
        null -> true
        false -> false
        true -> !retiring && committedVisibilityRevision == visibilityRevision
    }
    fun configurePresentation(value: ModelPanelPresentation) {
        if(presentation.retainedVisibility!=value.retainedVisibility) visibilityRevision++
        presentation=value
    }
    fun commitVisibilityFrame(revision: Long) {
        if(presentation.retainedVisibility==true && !retiring && revision==visibilityRevision)
            committedVisibilityRevision=revision
    }
    internal var resizeController: ModelPanelResize?=null
    val occlusion=ModelOcclusionVisual()
    internal var occlusionGeometry: ModelGeometry?=null
    val envelope=ModelPanelEnvelope()
    var size by mutableStateOf(IntSize.Zero)
    var alpha by mutableFloatStateOf(0f)
    var visualProgress by mutableFloatStateOf(0f)
    internal var view: android.view.View?=null
    internal var contentFrameReady=false
    var sideControlsHitMask=ModelHitMask.EMPTY
    var sideHintItems:List<SideControlHintItem> = emptyList()
    var sideControlsAnchor: Entity?=null
    internal var attachmentResizing by mutableStateOf(false)
    var retiring by mutableStateOf(false)
    var order=0L
    var since: Long? = null
    var from = 0f
    var pixelsPerDp = 1f
    var density by mutableStateOf<androidx.compose.ui.unit.Density>(androidx.compose.ui.unit.Density(1f))
}
internal class ModelPanelRegistry(val activateOwner: (WindowId) -> Unit = {},val clearOwnerFocus: (WindowId) -> Unit = {}) {
    val entries = mutableStateMapOf<Any, ModelPanelEntry>()
    private var nextOrder=0L
    fun publish(entry: ModelPanelEntry) {
        val newlyModal=entry.modal && entries[entry.key]?.takeUnless {it.retiring}?.modal!=true
        entries[entry.key]?.let {entry.alpha=it.alpha;entry.from=it.alpha}
        entry.order=entries[entry.key]?.takeUnless {it.retiring}?.order?: (++nextOrder)
        entry.retiring=false
        entry.since=null
        entries[entry.key]=entry
        if(newlyModal)entry.owner?.let(clearOwnerFocus)
    }
    fun configure(entry: ModelPanelEntry, presentation: ModelPanelPresentation) {
        val newlyModal=presentation.modal && !entry.modal && entries[entry.key]===entry && !entry.retiring
        entry.configurePresentation(presentation)
        if(newlyModal)entry.owner?.let(clearOwnerFocus)
    }
    fun retire(entry: ModelPanelEntry) {
        if(entries[entry.key]!==entry || entry.retiring)return
        entry.retiring=true;entry.from=entry.alpha;entry.since=null
        entries.values.filter {it.parentKey==entry.key && !it.retiring}.toList().forEach(::retire)
    }
    fun tick(now: Long) {
        for(entry in entries.values.toList()) {
            // An attached resizable tool starts its entrance with a real prepared content frame.
            // Source creation remains live at alpha zero; no empty/synthetic frame certifies it.
            if(entry.resizeSpec!=null && !entry.contentFrameReady && !entry.retiring)continue
            if(entry.since==null)entry.since=now
            val duration=if(entry.retiring)entry.motion.exitMillis else entry.motion.enterMillis
            val t=if(duration==0)1f else ((now-checkNotNull(entry.since))/(duration*1_000_000f)).coerceIn(0f,1f)
            val eased=t*t*(3f-2f*t)
            entry.alpha=entry.from+((if(entry.retiring)0f else 1f)-entry.from)*eased
            val elapsed=(now-checkNotNull(entry.since))/1_000_000_000f
            entry.visualProgress=if(entry.retiring || duration==0)entry.alpha else {
                // A lightly damped spatial entrance; opacity remains bounded independently.
                val x=elapsed*(240f/duration)
                if(x>=.5f)1f else 1f-exp(-16f*x)*(cos(16f*x)+sin(16f*x))
            }
            if(entry.retiring && t==1f)entries.remove(entry.key)
        }
    }
    fun blocked(entry: ModelPanelEntry): Boolean {
        val modal=entries.values.filter {it.owner==entry.owner && it.modal && !it.retiring}.maxByOrNull {it.order}?:return false
        var source: Any?=entry.key
        while(source!=null) {
            if(source==modal.key)return false
            source=entries[source]?.parentKey
        }
        return true
    }
    fun dismissOutside(owner: WindowId?,sourceKey: Any?): Boolean {
        val panel=entries.values.filter {it.owner==owner && !it.retiring && (it.modal || it.dismissOnOutside)}.maxByOrNull {it.order}?:return false
        if(!panel.dismissOnOutside)return false
        var source=sourceKey
        while(source!=null) {
            if(source==panel.key)return false
            source=entries[source]?.parentKey
        }
        panel.onDismiss?.invoke()
        return true
    }
    fun dismiss(owner: WindowId?): Boolean {
        val panel = entries.values.filter {it.owner==owner && !it.retiring && (it.modal || it.dismissOnBack && it.onDismiss!=null)}.maxByOrNull {it.order} ?: return false
        if(panel.dismissOnBack)panel.onDismiss?.invoke()
        return true
    }
    fun attachedTranslation(owner: WindowId?): ModelPanelEntry? {
        var latest: ModelPanelEntry?=null
        for(entry in entries.values)if(entry.owner==owner && entry.semanticKey==TRANSLATION_ACCESSORY_PANEL_KEY &&
            (latest==null || entry.order>latest.order))latest=entry
        return latest
    }
    fun modal(owner: WindowId?) = entries.values.any { it.owner == owner && it.modal && !it.retiring }
    fun bodyInput(owner: WindowId): ModelPanelEntry? {
        var current: ModelPanelEntry?=null
        for(entry in entries.values)if(entry.owner==owner && entry.replacesBodyInput && !entry.retiring &&
            (current==null || entry.order>current.order))current=entry
        return current
    }
    fun removeOwner(owner: WindowId) { entries.keys.filter { entries[it]?.owner == owner }.forEach(entries::remove) }
}
internal class ModelPanelSourceSpace(val key: Any) {
    var coordinates by mutableStateOf<LayoutCoordinates?>(null)
    var size by mutableStateOf(IntSize.Zero)
    fun update(value: LayoutCoordinates) {coordinates=value;size=value.size}
}
// Keep the static context stable across resize. Only explicit match-container layouts
// observe the owner's live geometry, never every descendant of every attachment.
internal data class ModelPanelContext(val registry: ModelPanelRegistry, val owner: WindowId?, val window: ModelWindow? = null, val panelKey: Any? = null, val source: ModelPanelSourceSpace? = null)
internal val LocalModelPanelContext = staticCompositionLocalOf<ModelPanelContext?> { null }

/** Reusable attached panel: leaving composition removes its native attachment and hit area. */
@Composable
internal fun ModelPanel(anchor: ModelPanelAnchor, modal: Boolean = false, widthM: Float? = .46f, onDismiss: (() -> Unit)? = null,
    placement: ModelPanelPlacement? = null, motion: WorkspacePanelMotion = WorkspacePanelMotion(),
    popup: ModelPopupPlacement? = null,dismissOnBack: Boolean = true,dismissOnOutside: Boolean = false,
    semanticKey: String? = null, bottomGapM: Float = .12f, pose: ShellPose? = null,
    receivesKeyboardInput: Boolean = false, resize: ModelPanelResizeSpec? = null,
    replacesBodyInput: Boolean = false, presentationGeneration: Int = 0,
    ownerKey: ModelPanelOwnerKey? = null, retainedVisibility: Boolean? = null, content: @Composable () -> Unit) {
    val context = checkNotNull(LocalModelPanelContext.current)
    val callSite=currentCompositeKeyHash
    val key = ownerKey ?: remember(context.owner,context.panelKey,semanticKey,callSite) {"model-panel-${context.owner?.raw}-${semanticKey ?: context.panelKey}-$callSite"}
    val latest by rememberUpdatedState(content)
    val dismiss by rememberUpdatedState(onDismiss)
    val dismissAction=remember(key) {{dismiss?.invoke();Unit}}
    val presentation=ModelPanelPresentation(anchor,modal,widthM,if(onDismiss==null)null else dismissAction,
        placement,motion,popup,dismissOnBack,dismissOnOutside,bottomGapM,pose,receivesKeyboardInput,resize,retainedVisibility)
    // Placement, sizing and policy updates keep content, animation and descendants mounted.
    val entry = remember(context.registry, key, replacesBodyInput) {
        ModelPanelEntry(key, context.owner, anchor, modal, widthM, presentation.onDismiss, { latest() },placement,motion,popup,context.panelKey,dismissOnBack,dismissOnOutside,semanticKey,bottomGapM,receivesKeyboardInput,replacesBodyInput)
    }
    val density=LocalDensity.current
    SideEffect {entry.pixelsPerDp=density.density;entry.density=density;context.registry.configure(entry,presentation)}
    // A new presentation can arrive before Compose observes the previous close.
    DisposableEffect(context.registry, entry, presentationGeneration) {
        context.registry.publish(entry)
        onDispose {context.registry.retire(entry)}
    }
}

/** Same business call site, with the SDK Augment only in Shared Space. */
@Composable
fun WorkspaceAugment(
    anchor: NormalizedPoint3D = NormalizedPoint3D.Center,
    alignment: AugmentContentAlignment = AugmentContentAlignment.Center,
    offset: DpOffset3D = DpOffset3D(0.dp,0.dp,0.dp),
    cornerRadius: Dp = 20.dp,
    enableMaterialBackground: Boolean = true,
    rotation3D: Rotation3D? = null,
    focusable: Boolean? = null,
    windowSizeBehaviors: com.pico.spatial.ui.foundation.window.WindowSizeBehaviors = com.pico.spatial.ui.foundation.window.WindowSizeBehaviors.Adaptive,
    visible: Boolean = true,
    motion: WorkspacePanelMotion = WorkspacePanelMotion(),
    content: @Composable () -> Unit,
) {
    if (LocalModelPanelContext.current == null) {
        if(visible)Augment(anchor=anchor,alignment=alignment,offset=offset,cornerRadius=cornerRadius,
            enableMaterialBackground=enableMaterialBackground,rotation3D=rotation3D,focusable=focusable?:true,
            windowSizeBehaviors=windowSizeBehaviors,content=content)
    } else if(visible) {
        val density=LocalDensity.current
        val placement=ModelPanelPlacement(anchor,alignment,
            with(density) {com.pico.spatial.core.math.Vector3(offset.x.toPx(),offset.y.toPx(),offset.z.toPx())},rotation3D)
        ModelPanel(ModelPanelAnchor.CENTER,widthM=null,placement=placement,motion=motion,receivesKeyboardInput=focusable?:false) {
            val window=LocalModelPanelContext.current?.window
            val sizing=with(LocalDensity.current) {when(windowSizeBehaviors) {
                com.pico.spatial.ui.foundation.window.WindowSizeBehaviors.MatchContainerWidth -> Modifier.width((window?.contentGeometry?.widthPx?:1).toDp())
                com.pico.spatial.ui.foundation.window.WindowSizeBehaviors.MatchContainerHeight -> Modifier.height((window?.contentGeometry?.heightPx?:1).toDp())
                else -> Modifier
            }}
            Box(sizing.then(if(enableMaterialBackground)Modifier.workspacePanelBackground(RoundedCornerShape(cornerRadius))else Modifier)) {content()}
        }
    }
}

/** Modal is attached to its caller, with parent input gated without an invisible blocking collider. */
@Composable
fun WorkspaceAlertDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    if (LocalModelPanelContext.current == null) BasicAlertDialog(onDismissRequest = onDismissRequest, dialogContent = content)
    else ModelPanel(ModelPanelAnchor.CENTER, modal = true, widthM = .56f, onDismiss = onDismissRequest,receivesKeyboardInput=true) {
        Column(Modifier.width(480.dp).workspacePanelBackground(RoundedCornerShape(20.dp))) { content() }
    }
}

@Composable
internal fun ModelPanelSurface(scene: ImmersiveScene,entry: ModelPanelEntry, registry: ModelPanelRegistry) {
    val owner by remember(scene,entry) {derivedStateOf(structuralEqualityPolicy()) {entry.owner?.let {scene.windows[it]}}}
    val raster=rememberModelHostRaster(scene,entry.key,entry.owner)
    val visibilityRevision=entry.visibilityRevision
    val view=androidx.compose.ui.platform.LocalView.current
    DisposableEffect(entry,view) {entry.view=view;onDispose {if(entry.view===view)entry.view=null}}
    val source=remember(entry.key) {ModelPanelSourceSpace(entry.key)}
    DisposableEffect(scene,entry,owner) {
        val resize=if(entry.resizeSpec!=null)owner?.let {ModelPanelResize(scene,it,entry)}else null
        entry.resizeController=resize
        onDispose {entry.resizeController=null;resize?.close()}
    }
    ModelRasterScope(raster) {
        CompositionLocalProvider(LocalDensity provides entry.density,LocalModelPanelContext provides ModelPanelContext(registry, entry.owner,window=owner,panelKey=entry.key,source=source)) {
            PicoTheme {
                Box(Modifier.onGloballyPositioned {source.update(it)}.onSizeChanged { entry.size = it }.modelOcclusionLayer(entry.occlusion,raster,familyAlpha={
                    // Window chrome is independently visible even when the owner's body is occluded.
                    if(entry.semanticKey==WINDOW_SIDE_CONTROLS_KEY)1f else owner?.occlusion?.alpha?:1f
                },onCommit={ entry.commitVisibilityFrame(visibilityRevision) }) {
                    val lessonAlpha=if(entry.semanticKey==WINDOW_SIDE_CONTROLS_KEY)scene.onboarding.sideControlsAlpha(entry.owner) else 1f
                    entry.alpha*(owner?.contentAlpha?:1f)*(entry.resizeController?.alpha?:1f)*lessonAlpha
                }.pointerInput(entry,registry,owner) {
                    awaitPointerEventScope {while(true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        if(event.changes.any {it.isConsumed})continue
                        val blocked=!entry.presented || owner?.let {it.minimized || it.resizePhase!=ModelResizeMotion.Phase.IDLE}==true || registry.blocked(entry)
                        if(event.changes.any {it.pressed && !it.previousPressed}) {
                            registry.dismissOutside(entry.owner,entry.key)
                            if(!blocked)entry.owner?.let(registry.activateOwner)
                        }
                        if(blocked || entry.retiring)event.changes.forEach {it.consume()}
                    }}
                }) {
                    val ownerId=entry.owner
                    if(ownerId==null || !entry.receivesKeyboardInput)entry.content()
                    else ModelEditorContent(scene,ownerId,source,raster::requestFrame) {entry.content()}
                }
            }
        }
    }
}

/** Reuses PopupPositionProvider in the source attachment's coordinate space. */
@Composable
fun WorkspaceSpatialPopup(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    popupPositionProvider: androidx.compose.ui.window.PopupPositionProvider,
    cornerRadius: Dp = 12.dp,
    defaultMinWidth: Dp = Dp.Unspecified,
    defaultMinHeight: Dp = Dp.Unspecified,
    properties: androidx.compose.ui.window.PopupProperties = androidx.compose.ui.window.PopupProperties(),
    disableMaterialBackground: Boolean = false,
    motion: WorkspacePanelMotion = WorkspacePanelMotion(),
    retainedVisibility: Boolean? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val context=LocalModelPanelContext.current
    if(context==null) {
        com.pico.spatial.ui.design.windows.SpatialPopup(onDismissRequest=onDismissRequest,modifier=modifier,
            popupPositionProvider=popupPositionProvider,cornerRadius=cornerRadius,defaultMinWidth=defaultMinWidth,
            defaultMinHeight=defaultMinHeight,properties=properties,disableMaterialBackground=disableMaterialBackground,content=content)
    } else {
        val direction=LocalLayoutDirection.current
        val source=checkNotNull(context.source)
        val popup=remember(popupPositionProvider,direction,source.key,properties.clippingEnabled) {
            ModelPopupPlacement(popupPositionProvider,direction,source.key,properties.clippingEnabled)
        }
        ModelPopupAnchor(source,popup)
        ModelPanel(ModelPanelAnchor.CENTER,widthM=null,modal=properties.focusable,onDismiss=onDismissRequest,
            popup=popup,motion=motion,dismissOnBack=properties.dismissOnBackPress,dismissOnOutside=properties.dismissOnClickOutside,
            receivesKeyboardInput=properties.focusable,retainedVisibility=retainedVisibility) {
            val minWidth=defaultMinWidth.takeIf {it!=Dp.Unspecified}?:0.dp
            val minHeight=defaultMinHeight.takeIf {it!=Dp.Unspecified}?:0.dp
            Box(modifier.defaultMinSize(minWidth,minHeight).then(if(disableMaterialBackground)Modifier else
                Modifier.workspacePanelBackground(RoundedCornerShape(cornerRadius))),content=content)
        }
    }
}

/** A resized source repositions its popup without republishing the popup's business content. */
@Composable
private fun ModelPopupAnchor(source: ModelPanelSourceSpace,popup: ModelPopupPlacement) {
    var marker by remember {mutableStateOf<LayoutCoordinates?>(null)}
    fun updateAnchor(coordinates: LayoutCoordinates?) {
        val root=source.coordinates
        if(root==null || !root.isAttached || coordinates?.isAttached!=true)return
        val parent=coordinates.parentLayoutCoordinates?:coordinates
        val bounds=root.localBoundingBoxOf(parent,clipBounds=false)
        popup.anchor=IntRect(kotlin.math.floor(bounds.left).toInt(),kotlin.math.floor(bounds.top).toInt(),
            kotlin.math.ceil(bounds.right).toInt(),kotlin.math.ceil(bounds.bottom).toInt())
        popup.viewport=source.size
    }
    LaunchedEffect(popup,source.coordinates,source.size,marker) {updateAnchor(marker)}
    Box(Modifier.onGloballyPositioned {marker=it;updateAnchor(it)})
}
