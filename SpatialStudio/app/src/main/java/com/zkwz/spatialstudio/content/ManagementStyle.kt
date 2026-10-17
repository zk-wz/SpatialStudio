package com.zkwz.spatialstudio.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.LocalTextStyle
import com.pico.spatial.ui.design.ProvideTextStyle
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R

/** One palette for the management window; PICO retains interaction and disabled-state handling. */
val ManagementInk = Color(0xFF243548) // design-style: fixed-figma-color management-ink
val ManagementCaption = Color(0xFF536171) // design-style: fixed-figma-color management-caption
val ManagementSurface = Color(0x203E4E60) // design-style: fixed-figma-color management-surface
val ManagementOutline = Color(0x243E4E60) // design-style: fixed-figma-color management-outline
val ManagementSelected = Color(0xBFD5E2EF) // design-style: fixed-figma-color management-selected

enum class ManagementButtonTone { SECONDARY, PRIMARY, DANGER }

@Composable
fun ManagementButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: ManagementButtonTone = ManagementButtonTone.SECONDARY,
    content: @Composable RowScope.() -> Unit,
) {
    val fill = when (tone) {
        ManagementButtonTone.PRIMARY -> ManagementSelected
        ManagementButtonTone.SECONDARY -> ManagementSurface
        ManagementButtonTone.DANGER -> Color(0x24AD514C) // design-style: fixed-figma-color danger-surface
    }
    val ink = if (tone == ManagementButtonTone.DANGER) Color(0xFF813A35) else ManagementInk // design-style: fixed-figma-color danger-ink
    val colors = when (tone) {
        ManagementButtonTone.PRIMARY -> ButtonDefaults.buttonColors()
        ManagementButtonTone.SECONDARY -> ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)
        ManagementButtonTone.DANGER -> ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)
    }
    Button(onClick = onClick, modifier = modifier.heightIn(min = 42.dp), enabled = enabled,
        size = ButtonDefaults.Small, shape = RoundedCornerShape(10.dp),
        colors = colors,
    ) {
        ProvideTextStyle(LocalTextStyle.current.copy(fontSize = 16.sp)) { content() }
    }
}

@Composable
fun ManagementSectionHeading(title: String) {
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = ManagementInk)
}
