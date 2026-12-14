package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment

/** Full uses one fixed dp-to-meter ratio for both axes, independent of the source size. */
internal const val FULL_TRANSLATION_WIDTH_DP=320f
internal const val FULL_TRANSLATION_HEIGHT_DP=600f
internal const val FULL_TRANSLATION_WIDTH_M=.46f

@Composable
internal fun FullTranslationPanel(scene: ImmersiveScene,window: ModelWindow,tool: TranslationWindow,
    model: TranslationViewModel,state: TranslationUiState,density: Density) {
    val scroll=androidx.compose.foundation.rememberScrollState()
    val selection=remember(model) {TranslationEditorSelection()}
    val context=LocalContext.current
    val size=TranslationPanelSize(state.widthDp,state.heightDp?:FULL_TRANSLATION_HEIGHT_DP)
    val meterPerPixel=window.contentGeometry.widthM/window.contentGeometry.widthPx
    val placement=ModelPanelPlacement(NormalizedPoint3D(1f,.5f,0f),AugmentContentAlignment.CenterLeft,
        Vector3(.025f/meterPerPixel,0f,0f),
        Rotation3D(translationFoldDegrees,-RotationAxis3D.Y,NormalizedPoint3D.Left))
    ModelPanel(ModelPanelAnchor.RIGHT,widthM=FULL_TRANSLATION_WIDTH_M*size.width/FULL_TRANSLATION_WIDTH_DP,
        placement=placement,semanticKey=TRANSLATION_ACCESSORY_PANEL_KEY,receivesKeyboardInput=true,
        resize=ModelPanelResizeSpec(size,tool.inputController::blur,model::resize)) {
        TranslationPanelBody(model,state,size.height.dp,shortcut=tool::key,
            modifier=Modifier.size(size.width.dp,size.height.dp),reserveResizeSpace=false,
            inputController=tool.inputController,scroll=scroll,editorSelection=selection,
            detach={height ->
                val widthPx=(model.state.value.widthDp*density.density).toInt()
                runCatching {
                    val seed=scene.accessorySeed(window.id,TRANSLATION_ACCESSORY_PANEL_KEY,widthPx)
                    val id=scene.host.detachTranslation(window.id,height,seed)
                    // The real attachment's measured pose remains the first independent frame.
                    scene.windows[id]?.releaseWhenPrepared(shellReleasePose(checkNotNull(seed).pose,scene.smallContainerViewer()))
                }
                    .onFailure {android.widget.Toast.makeText(context,R.string.translation_detach_failed,android.widget.Toast.LENGTH_SHORT).show()}
            })
    }
}
