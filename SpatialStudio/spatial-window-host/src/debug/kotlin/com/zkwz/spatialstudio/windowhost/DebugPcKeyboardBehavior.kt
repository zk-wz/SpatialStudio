package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/** Runs native Host delivery checks without attaching a window or invoking the system IME. */
object DebugPcKeyboardBehavior {
    fun run(context: Context): Map<String, Boolean> {
        val checks = linkedMapOf<String, Boolean>()
        val view = object : View(context) {
            override fun hasFocus() = true
            override fun hasWindowFocus() = true
        }
        val owner = HostPcKeyboardController({}, {})
        owner.setMode(true)
        var deliveryAccepted = true
        val delivered = mutableListOf<KeyEvent>()
        fun connect(): HostPcInputConnection {
            val target = object : BaseInputConnection(view, false) {
                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    if (deliveryAccepted) delivered.add(event)
                    return deliveryAccepted
                }
            }
            return owner.wrap(owner.begin(view), target, EditorInfo()) as HostPcInputConnection
        }
        fun send(connection: InputConnection, key: Int, event: Int) = connection.performPrivateCommand(PcKeyboard.ACTION,
            Bundle().apply { putInt("keyCode", key); putInt("keyEvent", event) })
        val first = connect()
        checks["host_pc_initially_unverified"] = !first.pcKeyPairVerified
        checks["host_pc_unpaired_up_unverified"] = send(first, 112, 1) && !first.pcKeyPairVerified && delivered.isEmpty()
        checks["host_pc_down_alone_unverified"] = send(first, 112, 0) && !first.pcKeyPairVerified
        checks["host_pc_pair_delivered_verified"] = send(first, 112, 1) && first.pcKeyPairVerified &&
            delivered.map { it.action } == listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP) &&
            delivered.all { it.keyCode == KeyEvent.KEYCODE_F1 }
        val fresh = connect()
        checks["host_pc_new_connection_unverified"] = !fresh.pcKeyPairVerified && !send(first, 112, 0)
        deliveryAccepted = false
        checks["host_pc_failed_down_unverified"] = !send(fresh, 112, 0) && !fresh.pcKeyPairVerified
        deliveryAccepted = true
        send(fresh, 112, 0)
        deliveryAccepted = false
        checks["host_pc_failed_up_unverified"] = !send(fresh, 112, 1) && !fresh.pcKeyPairVerified
        // Failed CapsLock must not alter the metadata of a later accepted key.
        send(fresh, 20, 0)
        deliveryAccepted = true
        send(fresh, 112, 0)
        checks["host_pc_failed_caps_lock_rolled_back"] = delivered.last().metaState and KeyEvent.META_CAPS_LOCK_ON == 0
        send(fresh, 112, 1)
        owner.dispose()
        return checks
    }
}
