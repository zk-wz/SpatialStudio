package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect

/** PICO reference layout with the user's compact rectangular key faces and click feedback. */
internal object KeyboardPalette {
    val ink=Color(0xff303536) // design-style: fixed-figma-color user PICO keyboard photo, small dark legends
    val board=Color(0xffbdc3c4) // design-style: fixed-figma-color user PICO keyboard photo, lower panel
    val boardTop=Color(0xffcdd1d3) // design-style: fixed-figma-color user PICO keyboard photo, upper panel
    val header=Color(0xffdadddf) // design-style: fixed-figma-color user PICO keyboard photo, top strip
    val face=Color(0xffdee1e2) // design-style: fixed-figma-color user PICO keyboard photo, light key faces
    val function=Color(0xffc2c7c9) // design-style: fixed-figma-color user PICO keyboard photo, function key faces
    val pressed=Color(0xffc4def3) // design-style: fixed-figma-color user-requested distinct pressed-key color
    val selected=Color(0xffe9efde) // design-style: fixed-figma-color user PICO keyboard photo, selected language
    val edge=Color(0xffb0b8bb) // design-style: fixed-figma-color user PICO keyboard photo, flat key contours
    val litEdge=Color(0xffffffff) // design-style: fixed-figma-color user-requested pressed key rim
    val language=Color(0xffbad77d) // design-style: fixed-figma-color user PICO keyboard photo, language underline
    const val WIDTH=744f
    const val HEIGHT=404f
    const val CELL=68f
    const val ROW=62f
    const val KEY_RADIUS=8f
    const val KEY_INSET=1f
}
internal enum class KeyboardGlyph { SHIFT, DELETE, ENTER, SYMBOLS, SMILE, CLOSE, BACK, LAYOUT }

@Composable
internal fun ModelKeyboardPanel(scene: ImmersiveScene) {
    val keyboard=scene.keyboard
    if(!keyboard.visible || !keyboard.placed)return
    val width=if(keyboard.full)ModelFullKeyboardLayout.WIDTH else KeyboardPalette.WIDTH
    val height=if(keyboard.full)ModelFullKeyboardLayout.HEIGHT else KeyboardPalette.HEIGHT
    val handleY=-ModelKeyboard.WIDTH*height/(2f*KeyboardPalette.WIDTH)-.018f

    PicoTheme {
        CompositionLocalProvider(LocalModelPanelContext provides ModelPanelContext(scene.panels,null)) {
            ModelPanel(ModelPanelAnchor.CENTER,widthM=ModelKeyboard.WIDTH*width/KeyboardPalette.WIDTH,pose=ShellPose(Vector3.ZERO),
                semanticKey=ModelKeyboard.BODY,dismissOnBack=true,onDismiss=keyboard::close,
                motion=WorkspacePanelMotion(0,0,1f,0f)) {SpatialKeyboardBody(keyboard.input)}
            // Only the thin line is painted. Its larger transparent contact area owns drag capture.
            ModelPanel(ModelPanelAnchor.CENTER,widthM=.12f,pose=ShellPose(Vector3(0f,handleY,0f)),
                semanticKey=ModelKeyboard.HANDLE,dismissOnBack=false,motion=WorkspacePanelMotion(0,0,1f,0f)) {
                val raster=LocalModelHoverRaster.current
                val highlighted=raster?.hoverPosition!=null || raster?.gazePosition!=null
                ModelPresentationFrame(highlighted,keyboard.dragging)
                Canvas(Modifier.width(180.dp).height(48.dp).spatialHoverEffect()) {
                    val w=126.dp.toPx();val h=6.dp.toPx()
                    drawRoundRect(if(keyboard.dragging || highlighted)KeyboardPalette.litEdge else KeyboardPalette.face,
                        topLeft=Offset((size.width-w)/2f,(size.height-h)/2f),
                        size=androidx.compose.ui.geometry.Size(w,h),cornerRadius=CornerRadius(h/2f))
                }
            }
        }
    }
}

@Composable
internal fun SpatialKeyboardBody(keyboard: SpatialKeyboardInput) {
    ModelPresentationFrame(keyboard.shift,keyboard.symbols,keyboard.emoji,keyboard.chinese,keyboard.full)
    val width=if(keyboard.full)ModelFullKeyboardLayout.WIDTH else KeyboardPalette.WIDTH
    val height=if(keyboard.full)ModelFullKeyboardLayout.HEIGHT else KeyboardPalette.HEIGHT
    CompositionLocalProvider(LocalKeyboardSounds provides keyboard.sounds) {
        // design-style: opaque-root Same flat key face; Stage has no glass and Shared Augment explicitly disables it.
        Column(Modifier.width(width.dp).height(height.dp)
            .clip(RoundedCornerShape(ShellControlAppearance.RootCorner)).drawBehind {
                drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(KeyboardPalette.boardTop,KeyboardPalette.board)))
            }) {
            Row(Modifier.fillMaxWidth().height((if(keyboard.full)56 else 72).dp).drawBehind {drawRect(KeyboardPalette.header)}.padding(horizontal=24.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
                    KeyboardHeaderIcon(if(keyboard.emoji)KeyboardGlyph.BACK else KeyboardGlyph.LAYOUT,
                        stringResource(if(keyboard.emoji)R.string.spatial_keyboard_letters else if(keyboard.full)R.string.spatial_keyboard_compact else R.string.open_full_keyboard)) {
                        if(keyboard.emoji)keyboard.letters()else keyboard.toggleLayout()
                    }
                }
                KeyboardHeaderIcon(KeyboardGlyph.CLOSE,stringResource(R.string.spatial_keyboard_close),keyboard::dismiss)
            }
            Column(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=8.dp,bottom=14.dp)) {
                when {
                    keyboard.full -> ModelFullKeyboard(keyboard)
                    keyboard.emoji -> EmojiKeys(keyboard)
                    else -> AlphabetKeys(keyboard)
                }
            }
        }
    }
}

private val LocalKeyboardSounds=staticCompositionLocalOf<ModelKeyboardSounds?> {null}

@Composable
private fun KeyboardHeaderIcon(icon: KeyboardGlyph,description: String,onClick: () -> Unit) {
    val sounds=LocalKeyboardSounds.current
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).spatialHoverEffect()
        .semantics {contentDescription=description}.clickable(role=Role.Button,onClick={sounds?.play(ModelKeyboardSound.DEFAULT);onClick()}),contentAlignment=Alignment.Center) {
        KeyboardIcon(icon,Modifier.size(22.dp))
    }
}

@Composable
private fun AlphabetKeys(keyboard: SpatialKeyboardInput) {
    KeyRow("1234567890",keyboard)
    KeyRow(if(keyboard.symbols)"@#$%&*()-_" else "qwertyuiop",keyboard,KeyboardPalette.CELL/2f)
    Row(Modifier.height(KeyboardPalette.ROW.dp)) {
        Spacer(Modifier.width(KeyboardPalette.CELL.dp))
        (if(keyboard.symbols)"=+[]/\\:;!" else "asdfghjkl").forEach {LetterKey(it,keyboard,Modifier.width(KeyboardPalette.CELL.dp))}
    }
    Row(Modifier.height(KeyboardPalette.ROW.dp)) {
        KeyboardKey("",Modifier.width((KeyboardPalette.CELL*1.5f).dp),selected=keyboard.shift,icon=KeyboardGlyph.SHIFT,functional=true,
            description=stringResource(R.string.spatial_keyboard_shift)) {keyboard.toggleShift()}
        (if(keyboard.symbols)".,?!'\"%" else "zxcvbnm").forEach {LetterKey(it,keyboard,Modifier.width(KeyboardPalette.CELL.dp))}
        KeyboardKey("",Modifier.width((KeyboardPalette.CELL*2f).dp),icon=KeyboardGlyph.DELETE,functional=true,sound=ModelKeyboardSound.DELETE,
            description=stringResource(R.string.spatial_keyboard_delete)) {keyboard.type(KeyEvent.KEYCODE_DEL)}
    }
    Row(Modifier.height(KeyboardPalette.ROW.dp)) {
        KeyboardKey(if(keyboard.symbols)"ABC" else "",Modifier.width(108.dp),functional=true,
            icon=if(keyboard.symbols)null else KeyboardGlyph.SYMBOLS,
            description=stringResource(R.string.spatial_keyboard_symbols)) {keyboard.toggleSymbols()}
        KeyboardKey("",Modifier.width(72.dp),icon=KeyboardGlyph.SMILE,functional=true,
            description=stringResource(R.string.spatial_keyboard_emoji)) {keyboard.toggleEmoji()}
        KeyboardKey(",",Modifier.width(72.dp),functional=true) {keyboard.type(KeyEvent.KEYCODE_COMMA)}
        KeyboardKey(if(keyboard.chinese)"中文" else "English",Modifier.width(216.dp),
            description=stringResource(R.string.spatial_keyboard_space),sound=ModelKeyboardSound.SPACE) {keyboard.type(KeyEvent.KEYCODE_SPACE)}
        KeyboardKey(".",Modifier.width(72.dp),functional=true) {keyboard.type(KeyEvent.KEYCODE_PERIOD)}
        LanguageKey(keyboard)
        KeyboardKey("",Modifier.width(108.dp),icon=KeyboardGlyph.ENTER,functional=true,
            description=stringResource(R.string.spatial_keyboard_enter)) {keyboard.type(KeyEvent.KEYCODE_ENTER)}
    }
}

@Composable
internal fun LanguageKey(keyboard: SpatialKeyboardInput,width: Float=72f,height: Float=KeyboardPalette.ROW) {
    val description=stringResource(R.string.spatial_keyboard_language)
    KeyboardKey("",Modifier.width(width.dp),height=height,functional=true,description=description,content={
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("中",color=KeyboardPalette.ink,fontSize=18.sp)
                Spacer(Modifier.width(3.dp))
                Text("En",color=KeyboardPalette.ink.copy(alpha=.6f),fontSize=11.sp)
            }
            Canvas(Modifier.width(42.dp).height(4.dp)) {
                val w=16.dp.toPx()
                drawRoundRect(KeyboardPalette.language,Offset(if(keyboard.chinese)0f else size.width-w,0f),
                    androidx.compose.ui.geometry.Size(w,size.height),CornerRadius(size.height/2f))
            }
        }
    },onClick=keyboard::switchLanguage)
}

@Composable
private fun KeyRow(text: String,keyboard: SpatialKeyboardInput,offset: Float=0f) {
    Row(Modifier.height(KeyboardPalette.ROW.dp)) {
        Spacer(Modifier.width(offset.dp))
        text.forEach {LetterKey(it,keyboard,Modifier.width(KeyboardPalette.CELL.dp))}
    }
}

@Composable
private fun EmojiKeys(keyboard: SpatialKeyboardInput) {
    listOf("😀 😃 😄 😁 😆 😅 😂 🙂","😊 😍 🥰 😎 🤔 😴 😢 😭","👍 👎 👏 🙏 💪 🎉 ❤️ 💯").forEach {row ->
        Row(Modifier.height(KeyboardPalette.ROW.dp)) {row.split(" ").forEach {emoji ->KeyboardKey(emoji,Modifier.width(90.dp)) {keyboard.commitLiteral(emoji)}}}
    }
    Spacer(Modifier.height(KeyboardPalette.ROW.dp))
    KeyboardKey(stringResource(R.string.spatial_keyboard_letters),Modifier.width(720.dp)) {keyboard.letters()}
}

@Composable
private fun LetterKey(letter: Char,keyboard: SpatialKeyboardInput,modifier: Modifier) {
    val (code,shifted)=when(letter) {
        in 'a'..'z' -> KeyEvent.KEYCODE_A+(letter-'a') to false
        in '0'..'9' -> KeyEvent.KEYCODE_0+(letter-'0') to false
        else -> when(letter) {
            '@' -> KeyEvent.KEYCODE_2 to true
            '#' -> KeyEvent.KEYCODE_3 to true
            '$' -> KeyEvent.KEYCODE_4 to true
            '%' -> KeyEvent.KEYCODE_5 to true
            '&' -> KeyEvent.KEYCODE_7 to true
            '*' -> KeyEvent.KEYCODE_8 to true
            '(' -> KeyEvent.KEYCODE_9 to true
            ')' -> KeyEvent.KEYCODE_0 to true
            '-' -> KeyEvent.KEYCODE_MINUS to false
            '_' -> KeyEvent.KEYCODE_MINUS to true
            '=' -> KeyEvent.KEYCODE_EQUALS to false
            '+' -> KeyEvent.KEYCODE_EQUALS to true
            '[' -> KeyEvent.KEYCODE_LEFT_BRACKET to false
            ']' -> KeyEvent.KEYCODE_RIGHT_BRACKET to false
            '{' -> KeyEvent.KEYCODE_LEFT_BRACKET to true
            '}' -> KeyEvent.KEYCODE_RIGHT_BRACKET to true
            '/' -> KeyEvent.KEYCODE_SLASH to false
            '?' -> KeyEvent.KEYCODE_SLASH to true
            '\\' -> KeyEvent.KEYCODE_BACKSLASH to false
            ':' -> KeyEvent.KEYCODE_SEMICOLON to true
            ';' -> KeyEvent.KEYCODE_SEMICOLON to false
            '!' -> KeyEvent.KEYCODE_1 to true
            '\'' -> KeyEvent.KEYCODE_APOSTROPHE to false
            '"' -> KeyEvent.KEYCODE_APOSTROPHE to true
            ',' -> KeyEvent.KEYCODE_COMMA to false
            else -> KeyEvent.KEYCODE_PERIOD to false
        }
    }
    KeyboardKey(if(keyboard.shift xor keyboard.capsLock)letter.uppercase()else letter.toString(),modifier) {keyboard.type(code,shifted)}
}

@Composable
internal fun KeyboardKey(label: String,modifier: Modifier,selected: Boolean=false,height: Float=KeyboardPalette.ROW,
    icon: KeyboardGlyph?=null,functional: Boolean=false,description: String=label,fontSize: Float=18f,sound: ModelKeyboardSound=ModelKeyboardSound.DEFAULT,content: (@Composable ()->Unit)?=null,onClick: ()->Unit) {
    val interaction=remember {MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val sounds=LocalKeyboardSounds.current
    ModelPresentationFrame(pressed,selected)
    Row(modifier.height(height.dp).padding(KeyboardPalette.KEY_INSET.dp).clip(RoundedCornerShape(KeyboardPalette.KEY_RADIUS.dp)).spatialHoverEffect()
        .semantics {contentDescription=description}.clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick={
            sounds?.play(sound)
            onClick()
        })
        .drawBehind {
            val radius=CornerRadius(KeyboardPalette.KEY_RADIUS.dp.toPx())
            drawRoundRect(if(pressed)KeyboardPalette.pressed else if(selected)KeyboardPalette.selected else if(functional)KeyboardPalette.function else KeyboardPalette.face,cornerRadius=radius)
            // User-requested flat rim lighting; no zOffset, shadow or travel animation.
            val stroke=if(pressed)1.5.dp.toPx()else 1.dp.toPx()
            val inset=stroke/2f
            drawRoundRect(if(pressed)KeyboardPalette.litEdge else KeyboardPalette.edge,topLeft=Offset(inset,inset),
                size=androidx.compose.ui.geometry.Size(size.width-inset*2,size.height-inset*2),cornerRadius=radius,
                style=Stroke(stroke))
        },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
        if(content!=null)content()
        if(icon!=null)KeyboardIcon(icon,Modifier.size(22.dp))
        if(icon!=null && label.isNotEmpty())Spacer(Modifier.width(6.dp))
        if(label.isNotEmpty())Text(label,color=KeyboardPalette.ink,fontSize=fontSize.sp,
            fontWeight=FontWeight.Normal,fontFamily=FontFamily.SansSerif,maxLines=1)
    }
}

@Composable
private fun KeyboardIcon(icon: KeyboardGlyph,modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width/24f,size.height/24f,pivot=Offset.Zero) {
            val ink=KeyboardPalette.ink
            fun line(x: Float,y: Float,x2: Float,y2: Float)=drawLine(ink,Offset(x,y),Offset(x2,y2),1.7f,StrokeCap.Round)
            when(icon) {
                KeyboardGlyph.SHIFT -> {
                    val p=Path().apply {moveTo(12f,3f);lineTo(21f,12f);lineTo(16f,12f);lineTo(16f,21f);lineTo(8f,21f);lineTo(8f,12f);lineTo(3f,12f);close()}
                    drawPath(p,ink,style=Stroke(1.7f))
                }
                KeyboardGlyph.DELETE -> {
                    val p=Path().apply {moveTo(9f,5f);lineTo(21f,5f);lineTo(21f,19f);lineTo(9f,19f);lineTo(3f,12f);close()}
                    drawPath(p,ink,style=Stroke(1.7f));line(12f,9f,17f,15f);line(17f,9f,12f,15f)
                }
                KeyboardGlyph.ENTER -> {line(21f,5f,21f,15f);line(21f,15f,4f,15f);line(4f,15f,9f,10f);line(4f,15f,9f,20f)}
                KeyboardGlyph.CLOSE -> {line(6f,6f,18f,18f);line(18f,6f,6f,18f)}
                KeyboardGlyph.BACK -> {line(20f,12f,4f,12f);line(4f,12f,10f,6f);line(4f,12f,10f,18f)}
                KeyboardGlyph.SMILE -> {
                    drawCircle(ink,9f,Offset(12f,12f),style=Stroke(1.7f));drawCircle(ink,1f,Offset(9f,9f));drawCircle(ink,1f,Offset(15f,9f))
                    drawArc(ink,20f,140f,false,Offset(7f,9f),androidx.compose.ui.geometry.Size(10f,9f),style=Stroke(1.7f))
                }
                KeyboardGlyph.SYMBOLS -> {
                    line(4f,4f,4f,10f);line(1f,7f,7f,7f);line(12f,5f,19f,5f);line(12f,9f,19f,9f)
                    line(4f,14f,2f,22f);line(8f,14f,6f,22f);line(1f,17f,10f,17f);line(0f,20f,9f,20f)
                    line(14f,16f,20f,22f);line(20f,16f,14f,22f)
                }
                KeyboardGlyph.LAYOUT -> {
                    drawRoundRect(ink,Offset(2f,5f),androidx.compose.ui.geometry.Size(20f,14f),CornerRadius(2f),style=Stroke(1.6f))
                    for(y in listOf(9f,12f))for(x in listOf(6f,10f,14f,18f))drawCircle(ink,.8f,Offset(x,y))
                    line(7f,16f,17f,16f)
                }

            }
        }
    }
}
