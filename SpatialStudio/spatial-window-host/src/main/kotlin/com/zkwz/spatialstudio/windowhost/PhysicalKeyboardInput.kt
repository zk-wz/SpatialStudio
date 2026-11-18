package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import android.view.KeyEvent

/** The existing Host/Guest definition of real typing, shared without treating soft keys as hardware. */
internal fun physicalKeyboardPress(action: Int,code: Int,source: Int,virtualDevice: Boolean?,flags: Int): Boolean =
    action==KeyEvent.ACTION_DOWN && code!=KeyEvent.KEYCODE_BACK && !LinuxKeycodes.isSystemKey(code) &&
        source and InputDevice.SOURCE_KEYBOARD==InputDevice.SOURCE_KEYBOARD && virtualDevice==false &&
        flags and KeyEvent.FLAG_SOFT_KEYBOARD==0

internal fun KeyEvent.isPhysicalKeyboardPress()=
    physicalKeyboardPress(action,keyCode,source,device?.isVirtual,flags)

internal fun KeyEvent.isPhysicalKeyboardKey() =
    (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) &&
        physicalKeyboardPress(KeyEvent.ACTION_DOWN, keyCode, source, device?.isVirtual, flags)
