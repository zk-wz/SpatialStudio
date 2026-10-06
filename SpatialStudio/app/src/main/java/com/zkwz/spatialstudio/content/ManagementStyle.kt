package com.zkwz.spatialstudio.content

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
val ManagementInk = Color(0xFF243548)
val ManagementCaption = Color(0xFF536171)
val ManagementSurface = Color(0x203E4E60)
val ManagementOutline = Color(0x243E4E60)
val ManagementSelected = Color(0xBFD5E2EF)

enum class ManagementButtonTone { SECONDARY, PRIMARY, DANGER }

@Composable
fun ManagementTopTab(label: String, isSelected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(role = Role.Tab, onClick = onClick)
        .semantics { selected = isSelected }.padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF171717),
            modifier = Modifier.padding(top = 10.dp, bottom = 12.dp))
        Box(Modifier.width(28.dp).height(2.dp).clip(RoundedCornerShape(1.dp))
            .background(if (isSelected) ManagementInk else Color.Transparent))
    }
}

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
        ManagementButtonTone.DANGER -> Color(0x24AD514C)
    }
    val ink = if (tone == ManagementButtonTone.DANGER) Color(0xFF813A35) else ManagementInk
    Button(onClick = onClick, modifier = modifier.heightIn(min = 42.dp), enabled = enabled,
        size = ButtonDefaults.Small, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink),
    ) {
        ProvideTextStyle(LocalTextStyle.current.copy(fontSize = 16.sp)) { content() }
    }
}

@Composable
fun ManagementChoice(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
) {
    val ink = if (isSelected) ManagementInk else ManagementCaption
    Row(modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(8.dp))
        .background(if (isSelected) ManagementSelected else Color.Transparent)
        .clickable(role = Role.Tab, onClick = onClick)
        .semantics { selected = isSelected }
        .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Image(painterResource(icon), contentDescription = null,
            modifier = Modifier.size(22.dp), colorFilter = ColorFilter.tint(ink))
        Text(label, fontSize = 17.sp, color = ink,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun ManagementBackButton(onClick: () -> Unit) {
    val description = androidx.compose.ui.res.stringResource(R.string.management_back_apps)
    Box(Modifier.size(48.dp).clip(CircleShape).background(ManagementSurface)
        .border(1.dp, ManagementOutline, CircleShape)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.management_back), contentDescription = null,
            modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(ManagementInk))
    }
}

@Composable
fun ManagementSectionHeading(title: String) {
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = ManagementInk)
}
