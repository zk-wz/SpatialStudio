package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class ModelKeyboardModifiersTest {
    @Test fun modifiersCanBePreselectedBeforeTheEditorBecomesReady() {
        val (ctrl,first)=ModelKeyboardModifiers().click(KeyEvent.KEYCODE_CTRL_LEFT,canSend=false)
        val (both,second)=ctrl.click(KeyEvent.KEYCODE_SHIFT_LEFT,canSend=false)
        assertTrue(first.isEmpty());assertTrue(second.isEmpty())
        assertEquals(listOf(KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.KEYCODE_SHIFT_LEFT),both.armed)
        val events=both.key(KeyEvent.KEYCODE_A)
        assertEquals(listOf(113,59,29,29,59,113),events.map {it.code})
        assertEquals(listOf(true,true,true,false,false,false),events.map {it.pressed})
        assertEquals(0,events.last().meta)
    }
    @Test fun secondClickCancelsAnUnreadySelectionWithoutSendingAnEvent() {
        val pending=ModelKeyboardModifiers().click(KeyEvent.KEYCODE_SHIFT_LEFT,canSend=false).first
        val (cancelled,none)=pending.click(KeyEvent.KEYCODE_SHIFT_LEFT,canSend=false)
        assertTrue(cancelled.armed.isEmpty());assertTrue(none.isEmpty())
        val (selected,first)=cancelled.click(KeyEvent.KEYCODE_SHIFT_LEFT,canSend=true)
        assertTrue(first.isEmpty())
        val (cleared,tap)=selected.click(KeyEvent.KEYCODE_SHIFT_LEFT,canSend=true)
        assertTrue(cleared.armed.isEmpty())
        assertEquals(listOf(59,59),tap.map {it.code})
        assertEquals(listOf(true,false),tap.map {it.pressed})
    }
    @Test fun selectingCtrlAndShiftSendsNothingUntilTheLetter() {
        val (ctrl,first)=ModelKeyboardModifiers().click(KeyEvent.KEYCODE_CTRL_LEFT)
        val (both,second)=ctrl.click(KeyEvent.KEYCODE_SHIFT_LEFT)
        assertTrue(first.isEmpty());assertTrue(second.isEmpty())
        val events=both.key(KeyEvent.KEYCODE_A)
        assertEquals(listOf(113,59,29,29,59,113),events.map {it.code})
        assertEquals(listOf(true,true,true,false,false,false),events.map {it.pressed})
        assertEquals(KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON,
            events[2].meta and (KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON))
        assertEquals(0,events.last().meta)
    }
    @Test fun secondClickSendsOneModifierTapAndRetainsOtherUnsentSelections() {
        val pending=ModelKeyboardModifiers(listOf(KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.KEYCODE_SHIFT_LEFT))
        val (next,events)=pending.click(KeyEvent.KEYCODE_SHIFT_LEFT)
        assertEquals(listOf(KeyEvent.KEYCODE_CTRL_LEFT),next.armed)
        assertEquals(listOf(59,59),events.map {it.code})
        assertEquals(listOf(true,false),events.map {it.pressed})
        assertEquals(0,events.first().meta and KeyEvent.META_CTRL_ON)
    }
    @Test fun implicitSymbolShiftDoesNotDuplicateAnArmedRightShift() {
        val events=ModelKeyboardModifiers(listOf(KeyEvent.KEYCODE_SHIFT_RIGHT)).key(KeyEvent.KEYCODE_2,true)
        assertEquals(listOf(60,9,9,60),events.map {it.code})
    }
    @Test fun releasingOneShiftDoesNotClearTheOtherSidesMetaEarly() {
        val events=ModelKeyboardModifiers(listOf(59,60)).key(KeyEvent.KEYCODE_A)
        assertTrue(events[4].meta and KeyEvent.META_SHIFT_LEFT_ON!=0)
        assertEquals(0,events[4].meta and KeyEvent.META_SHIFT_RIGHT_ON)
        assertEquals(0,events.last().meta)
    }
    @Test fun pcFunctionAndNavigationKeysHaveTheirActualEvdevCodes() {
        assertEquals(68,LinuxKeycodes.fromKeyCode(KeyEvent.KEYCODE_F10))
        assertEquals(87,LinuxKeycodes.fromKeyCode(KeyEvent.KEYCODE_F11))
        assertEquals(88,LinuxKeycodes.fromKeyCode(KeyEvent.KEYCODE_F12))
        assertEquals(70,LinuxKeycodes.fromKeyCode(KeyEvent.KEYCODE_SCROLL_LOCK))
        assertEquals(119,LinuxKeycodes.fromKeyCode(KeyEvent.KEYCODE_BREAK))
    }
}
