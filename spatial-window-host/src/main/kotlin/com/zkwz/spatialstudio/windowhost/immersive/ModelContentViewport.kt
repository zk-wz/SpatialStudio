package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntRect

/** The compositor reports an origin and a size; IntRect takes two opposite corners. */
internal fun modelContentViewport(left: Int,top: Int,width: Int,height: Int): IntRect =
    IntRect(left,top,left+width,top+height)
