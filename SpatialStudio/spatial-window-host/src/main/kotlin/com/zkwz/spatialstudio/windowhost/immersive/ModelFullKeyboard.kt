package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text

/** Same pixels/metre as the compact keyboard: extra keys enlarge the real panel. */
internal object ModelFullKeyboardLayout {
    const val UNIT=64f
    const val ROW=52f
    const val WIDTH=1192f // 15 main units + .25 gap + 3 navigation units + 24 padding
    const val HEIGHT=390f // header 56 + padding 22 + six 52dp rows
    data class Key(val label: String,val code: Int,val units: Float=1f,val upper: String="")
    private fun key(label: String,code: Int,units: Float=1f,upper: String="")=Key(label,code,units,upper)
    private fun gap(units: Float)=key("",0,units)
    private fun letters(text: String)=text.map {key(it.toString(),KeyEvent.KEYCODE_A+(it-'a'))}
    val rows=listOf(
        listOf(key("Esc",KeyEvent.KEYCODE_ESCAPE),gap(1f))+
            (0..3).map {key("F${it+1}",KeyEvent.KEYCODE_F1+it)}+gap(.5f)+
            (4..7).map {key("F${it+1}",KeyEvent.KEYCODE_F1+it)}+gap(.5f)+
            (8..11).map {key("F${it+1}",KeyEvent.KEYCODE_F1+it)},
        listOf(key("`",KeyEvent.KEYCODE_GRAVE,upper="~"))+
            "1234567890".mapIndexed {i,c -> key(c.toString(),KeyEvent.KEYCODE_0+(c-'0'),upper="!@#$%^&*()"[i].toString())}+
            listOf(key("-",KeyEvent.KEYCODE_MINUS,upper="_"),key("=",KeyEvent.KEYCODE_EQUALS,upper="+"),key("Back",KeyEvent.KEYCODE_DEL,2f)),
        listOf(key("Tab",KeyEvent.KEYCODE_TAB,1.5f))+letters("qwertyuiop")+
            listOf(key("[",KeyEvent.KEYCODE_LEFT_BRACKET,upper="{"),key("]",KeyEvent.KEYCODE_RIGHT_BRACKET,upper="}"),key("\\",KeyEvent.KEYCODE_BACKSLASH,1.5f,"|")),
        listOf(key("Caps Lock",KeyEvent.KEYCODE_CAPS_LOCK,1.75f))+letters("asdfghjkl")+
            listOf(key(";",KeyEvent.KEYCODE_SEMICOLON,upper=":"),key("'",KeyEvent.KEYCODE_APOSTROPHE,upper="\""),key("↵",KeyEvent.KEYCODE_ENTER,2.25f)),
        listOf(key("Shift",KeyEvent.KEYCODE_SHIFT_LEFT,2.25f))+letters("zxcvbnm")+
            listOf(key(",",KeyEvent.KEYCODE_COMMA,upper="<"),key(".",KeyEvent.KEYCODE_PERIOD,upper=">"),key("/",KeyEvent.KEYCODE_SLASH,upper="?"),key("Shift",KeyEvent.KEYCODE_SHIFT_RIGHT,2.75f)),
        listOf(key("Ctrl",KeyEvent.KEYCODE_CTRL_LEFT,1.25f),key("Win",KeyEvent.KEYCODE_META_LEFT,1.25f),key("Alt",KeyEvent.KEYCODE_ALT_LEFT,1.25f),
            key("Space",KeyEvent.KEYCODE_SPACE,6.25f),key("Language",LANGUAGE),key("Alt",KeyEvent.KEYCODE_ALT_RIGHT,1.25f),
            key("Win",KeyEvent.KEYCODE_META_RIGHT,1.25f),key("Ctrl",KeyEvent.KEYCODE_CTRL_RIGHT,1.5f))
    )
    val navigation=listOf(
        listOf(key("Prt Sc\nSys Rq",KeyEvent.KEYCODE_SYSRQ),key("Scroll\nLock",KeyEvent.KEYCODE_SCROLL_LOCK),key("Pause\nBreak",KeyEvent.KEYCODE_BREAK)),
        listOf(key("Insert",KeyEvent.KEYCODE_INSERT),key("Home",KeyEvent.KEYCODE_MOVE_HOME),key("Page\nUp",KeyEvent.KEYCODE_PAGE_UP)),
        listOf(key("Delete",KeyEvent.KEYCODE_FORWARD_DEL),key("End",KeyEvent.KEYCODE_MOVE_END),key("Page\nDown",KeyEvent.KEYCODE_PAGE_DOWN)),
        listOf(gap(3f)),
        listOf(gap(1f),key("↑",KeyEvent.KEYCODE_DPAD_UP),gap(1f)),
        listOf(key("←",KeyEvent.KEYCODE_DPAD_LEFT),key("↓",KeyEvent.KEYCODE_DPAD_DOWN),key("→",KeyEvent.KEYCODE_DPAD_RIGHT))
    )
    const val LANGUAGE=-1
}

@Composable
internal fun ModelFullKeyboard(keyboard: SpatialKeyboardInput) {
    ModelFullKeyboardLayout.rows.forEachIndexed {index,keys ->
        Row(Modifier.height(ModelFullKeyboardLayout.ROW.dp)) {
            keys.forEach {FullKey(it,keyboard)}
            Spacer(Modifier.width((ModelFullKeyboardLayout.UNIT*.25f).dp))
            ModelFullKeyboardLayout.navigation[index].forEach {FullKey(it,keyboard)}
        }
    }
}

@Composable
private fun FullKey(key: ModelFullKeyboardLayout.Key,keyboard: SpatialKeyboardInput) {
    val width=ModelFullKeyboardLayout.UNIT*key.units
    val modifier=Modifier.width(width.dp)
    if(key.code==0) {Spacer(modifier);return}
    if(key.code==ModelFullKeyboardLayout.LANGUAGE) {LanguageKey(keyboard,width,ModelFullKeyboardLayout.ROW);return}
    val isModifier=ModelKeyboardModifiers.modifier(key.code)
    val selected=if(key.code==KeyEvent.KEYCODE_CAPS_LOCK)keyboard.capsLock
        else if(key.code==KeyEvent.KEYCODE_SCROLL_LOCK)keyboard.scrollLock else keyboard.armed(key.code)
    val letter=key.label.singleOrNull()?.isLowerCase()==true
    val label=when {
        key.code==KeyEvent.KEYCODE_SPACE -> if(keyboard.chinese)"中文" else "English"
        letter && (keyboard.shift xor keyboard.capsLock) -> key.label.uppercase()
        else -> key.label
    }
    val sound=when(key.code) {
        KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_FORWARD_DEL -> ModelKeyboardSound.DELETE
        KeyEvent.KEYCODE_SPACE -> ModelKeyboardSound.SPACE
        else -> ModelKeyboardSound.DEFAULT
    }
    KeyboardKey("",modifier,selected=selected,height=ModelFullKeyboardLayout.ROW,functional=isModifier || key.label.length>1,
        description=key.label.replace('\n',' '),fontSize=15f,sound=sound,content={
            Column(horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                if(key.upper.isNotEmpty())Text(key.upper,color=KeyboardPalette.ink.copy(alpha=.65f),fontSize=10.sp,maxLines=1)
                Text(label,color=KeyboardPalette.ink,fontSize=if(letter)18.sp else 14.sp,maxLines=2)
            }
        }) {
        if(isModifier)keyboard.modifier(key.code)else keyboard.type(key.code)
    }
}
