package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

internal object FullSideControlHintKey
internal const val SIDE_HINT_WIDTH_DP=240
internal const val SIDE_HINT_HEIGHT_DP=42
internal const val SIDE_HINT_GAP_DP=8f

internal data class SideControlHintItem(val tag:String,val label:Int,val active:Boolean)
internal data class SideControlHintTarget(val panelKey:Any,val item:SideControlHintItem,val index:Int,val count:Int)

internal fun NativeSideControl.hintItem()=SideControlHintItem(tag,when(tag) {
    "window-hand-lock" -> R.string.side_control_lock_hint
    "window-drag-scroll" -> R.string.side_control_scroll_name
    "full-keyboard-shortcut" -> R.string.side_control_keyboard_name
    "window-translation" -> R.string.side_control_translation_name
    "window-snap" -> R.string.side_control_snap_name
    "window-focus" -> R.string.side_control_focus_name
    else -> description
},active)

/** Same button slots as the recorded side-panel composition (not its enclosing capsule). */
internal fun sideHintTarget(panelKey:Any,items:List<SideControlHintItem>,xDp:Float,yDp:Float):SideControlHintTarget? {
    if(items.isEmpty() || xDp !in 8f..56f)return null
    val index=((yDp-8f)/56f).toInt()
    val rowTop=8f+56f*index
    if(index !in items.indices || yDp<rowTop || yDp>=rowTop+48f)return null
    return SideControlHintTarget(panelKey,items[index],index,items.size)
}

/** Dwell follows the real hover identity, while the label always reflects committed state. */
internal class SideControlHintDwell {
    private var candidate:SideControlHintTarget?=null
    private var started=0L
    fun update(target:SideControlHintTarget?,time:Long):SideControlHintTarget? {
        if(target==null) {candidate=null;return null}
        if(candidate?.panelKey!=target.panelKey || candidate?.item?.tag!=target.item.tag)started=time
        candidate=target
        return target.takeIf {time-started>=1_500_000_000L}
    }
    fun clear() {candidate=null}
}

/** Input-free tooltip, rendered on the real side-control plane rather than enlarging its hitbox. */
@Composable
internal fun FullSideControlHintSurface(scene:ImmersiveScene) {
    val raster=rememberModelHostRaster(scene,FullSideControlHintKey,null,inputEnabled=false)
    val visual=remember {ModelOcclusionVisual()}
    val target=scene.sideControlHint
    ModelRasterScope(raster) {
        ModelPresentationFrame(target)
        // design-style: transparent-root The status text follows the existing navigation tooltip.
        Box(Modifier.fillMaxSize().modelOcclusionLayer(visual,raster) {if(scene.sideControlHint!=null)1f else 0f}
            .padding(horizontal=4.dp),contentAlignment=Alignment.CenterStart) {
            if(target!=null) {
                val status=stringResource(if(target.item.active)R.string.side_control_status_on else R.string.side_control_status_off)
                Text(stringResource(R.string.side_control_status_format,stringResource(target.item.label),status),
                    color=Color.White,maxLines=2,overflow=TextOverflow.Ellipsis,
                    style=PicoTheme.typography.bodyMedium.copy(shadow=Shadow(Color.Black,Offset(0f,1f),2f)))
            }
        }
    }
}
