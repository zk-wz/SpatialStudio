package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/** A real resizable window with illustrative, non-interactive body content. */
@Composable
internal fun OnboardingDemoContent(title: String?=null,kind:OnboardingDemoKind?=null) {
    PicoTheme {
        if(kind==OnboardingDemoKind.CANOPY_DESKTOP_TWO || kind==OnboardingDemoKind.CANOPY_DESKTOP_THREE || kind==OnboardingDemoKind.TRACK_DEMO) {
            Box(Modifier.fillMaxSize().workspaceManagementPanelBackground().padding(24.dp),contentAlignment=Alignment.Center) {
                Text(title?:stringResource(kind.titleRes),style=PicoTheme.typography.titleLarge,color=PicoTheme.colorScheme.labelPrimary)
            }
            return@PicoTheme
        }
        Column(Modifier.fillMaxSize().workspaceManagementPanelBackground().padding(24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text(title?:stringResource(R.string.full_onboarding_demo),style=PicoTheme.typography.titleLarge,color=PicoTheme.colorScheme.labelPrimary)
            Text(stringResource(R.string.full_onboarding_demo_section),style=PicoTheme.typography.bodyMedium,color=PicoTheme.colorScheme.labelSecondary)
            repeat(3) {index ->
                Row(Modifier.fillMaxWidth().height(52.dp).background(FileManagerColors.Ink.copy(alpha=.06f),RoundedCornerShape(12.dp)).padding(horizontal=16.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_list_checks),contentDescription=null,tint=PicoTheme.colorScheme.labelSecondary,modifier=Modifier.size(24.dp))
                    Text(stringResource(R.string.full_onboarding_demo_item,index+1),style=PicoTheme.typography.bodyMedium,color=PicoTheme.colorScheme.labelPrimary)
                }
            }
        }
    }
}
