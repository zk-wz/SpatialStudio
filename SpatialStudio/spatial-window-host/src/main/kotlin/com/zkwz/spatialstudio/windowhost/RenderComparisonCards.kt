package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.launch
import kotlin.math.sin

/** UI-only fixed fixture: no application catalog, launches, storage or repository. */
@Composable
internal fun RenderComparisonDashboard(phase: State<Float>,pulse: State<Float>,paused: Boolean,fast: Boolean,
    onPulse: ()->Unit,onPause: ()->Unit,onSpeed: ()->Unit) {
    var category by rememberSaveable {mutableIntStateOf(0)}
    var selected by rememberSaveable {mutableIntStateOf(-1)}
    val grid=rememberLazyGridState()
    val scope=rememberCoroutineScope()
    val cards=remember(category) {(0 until 48).filter {category==0 || it%3==category-1}}
    ModelPresentationFrame(category,selected,grid.firstVisibleItemIndex,grid.firstVisibleItemScrollOffset)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sx=maxWidth.value/880f;val sy=maxHeight.value/600f
        // design-style: opaque-root the existing diagnostic container disables system glass.
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width/880f,size.height/600f,pivot=Offset.Zero) {
                val t=phase.value
                drawRect(ComparisonColors.Background,size=Size(880f,600f))
                drawRoundRect(ComparisonColors.Panel,Offset(24f,84f),Size(832f,108f),CornerRadius(12f))
                repeat(13) {i ->
                    val x=48f+i*62f
                    drawLine(ComparisonColors.Grid,Offset(x,96f),Offset(x,180f),1f)
                    val height=8f+32f*(.5f+.5f*sin(t*1.4f+i*.6f))
                    drawRect(ComparisonColors.Blue.copy(alpha=.55f),Offset(x,178f-height),Size(24f,height))
                }
                val sweep=24f+(t%4f)/4f*832f
                drawLine(ComparisonColors.Mint,Offset(sweep,96f),Offset(sweep,180f),2f)
                drawCircle(ComparisonColors.Mint,9f,Offset(440f+350f*sin(t*1.5707963f),138f+22f*sin(t*3.1415926f)))
                if(pulse.value>0f)drawCircle(ComparisonColors.Blue.copy(alpha=pulse.value),10f+(1f-pulse.value)*42f,
                    Offset(440f,138f),style=Stroke(3f))
            }
        }
        Text("HOST UI",Modifier.offset((24*sx).dp,(20*sy).dp),color=ComparisonColors.Ink,fontSize=(24*sx).sp)
        Text("APPLICATION MOTION AND HOVER",Modifier.offset((24*sx).dp,(54*sy).dp),color=ComparisonColors.Ink,fontSize=(11*sx).sp)
        listOf("PULSE",if(paused)"PLAY" else "PAUSE",if(fast)"SPEED 2X" else "SPEED 1X").forEachIndexed {i,label ->
            WorkspaceButton(onClick=when(i){0->onPulse;1->onPause;else->onSpeed},
                modifier=Modifier.offset(((520+i*112)*sx).dp,(24*sy).dp).size((104*sx).dp,(36*sy).dp),
                size=ButtonDefaults.Small,contentPadding=PaddingValues(0.dp),
                colors=ButtonDefaults.buttonColors(containerColor=ComparisonColors.Blue,contentColor=ComparisonColors.White)) {
                Text(label,fontSize=(12*sx).sp)
            }
        }
        listOf("ALL","WORK","MEDIA","TOOLS").forEachIndexed {i,label ->
            WorkspaceButton(onClick={category=i;scope.launch {grid.scrollToItem(0)}},
                modifier=Modifier.offset(((24+i*112)*sx).dp,(208*sy).dp).size((104*sx).dp,(32*sy).dp),
                size=ButtonDefaults.Small,contentPadding=PaddingValues(0.dp),
                colors=ButtonDefaults.buttonColors(containerColor=if(category==i)ComparisonColors.Mint else ComparisonColors.White,
                    contentColor=ComparisonColors.Ink)) {Text(label,fontSize=(12*sx).sp)}
        }
        Text("${cards.size} APPLICATION PANES",Modifier.offset((548*sx).dp,(216*sy).dp),color=ComparisonColors.Ink,fontSize=(12*sx).sp)
        LazyVerticalGrid(columns=GridCells.Fixed(4),state=grid,
            modifier=Modifier.offset((24*sx).dp,(252*sy).dp).size((832*sx).dp,(324*sy).dp).clipToBounds(),
            horizontalArrangement=Arrangement.spacedBy((12*sx).dp),verticalArrangement=Arrangement.spacedBy((12*sy).dp)) {
            items(cards,key={it}) {index ->
                RenderComparisonCard(index,selected==index,phase,pulse,sx,sy) {selected=index;onPulse()}
            }
        }
    }
}

@Composable
private fun RenderComparisonCard(index: Int,selected: Boolean,phase: State<Float>,pulse: State<Float>,sx: Float,sy: Float,onClick: ()->Unit) {
    val region=rememberModelHoverRegion()
    val hover by animateFloatAsState(if(region.hovered)1f else 0f,tween(120),label="comparison-card-hover")
    val fill by animateColorAsState(if(selected)ComparisonColors.Mint.copy(alpha=.28f) else ComparisonColors.White,
        tween(180),label="comparison-card-selection")
    ModelPresentationFrame(hover,fill)
    val accent=when(index%3){0->ComparisonColors.Blue;1->ComparisonColors.Mint;else->ComparisonColors.Orange}
    WorkspaceButton(onClick=onClick,
        modifier=Modifier.fillMaxWidth().height((120*sy).dp).onGloballyPositioned(region::update),
        colors=ButtonDefaults.buttonColors(containerColor=fill,contentColor=ComparisonColors.Ink),
        shape=RoundedCornerShape((12*sx).dp),contentPadding=PaddingValues((12*sx).dp)) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.SpaceBetween) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy((12*sx).dp)) {
                Canvas(Modifier.size((36*sx).dp)) {
                    scale(1f+.08f*hover) {
                        drawRoundRect(accent,cornerRadius=CornerRadius(8*sx))
                        repeat(4) {cell ->drawRoundRect(ComparisonColors.White.copy(alpha=.9f),
                            Offset(size.width*(.22f+(cell%2)*.32f),size.height*(.22f+(cell/2)*.32f)),
                            Size(size.width*.22f,size.height*.22f),CornerRadius(2*sx))}
                        if(selected && pulse.value>0f)drawCircle(ComparisonColors.White.copy(alpha=pulse.value),
                            size.minDimension*(.2f+(1-pulse.value)*.3f),style=Stroke(2*sx))
                    }
                }
                Column {
                    Text("APP ${(index+1).toString().padStart(2,'0')}",fontSize=(15*sx).sp)
                    Text(when(index%3){0->"WORK";1->"MEDIA";else->"TOOLS"},fontSize=(10*sx).sp)
                }
            }
            Canvas(Modifier.fillMaxWidth().height((18*sy).dp)) {
                val amount=.15f+.75f*(.5f+.5f*sin(phase.value*1.4f+index*.6f))
                drawRoundRect(accent.copy(alpha=.12f),Offset(0f,size.height*.3f),Size(size.width,size.height*.4f),CornerRadius(4*sx))
                drawRoundRect(accent,Offset.Zero,Size(size.width*amount,size.height),CornerRadius(4*sx))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("ANIMATED PREVIEW",fontSize=(9*sx).sp)
                Text("OPEN",fontSize=(10*sx).sp)
            }
        }
    }
}
