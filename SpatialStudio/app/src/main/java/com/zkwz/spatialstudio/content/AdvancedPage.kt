package com.zkwz.spatialstudio.content

import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.R

/** Read-only guidance; opening this page never starts or changes the Linux runtime. */
@Composable
fun AdvancedPage() {
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().workspaceScrollMotion(scroll).managementScrollbar(scroll).verticalScroll(scroll).padding(end = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementBody(stringResource(R.string.management_advanced_intro))
        }
        AdvancedSection(R.string.management_advanced_architecture) {
            AdvancedParagraph(R.string.management_advanced_architecture_body)
            AdvancedParagraph(R.string.management_advanced_shared_kernel)
        }
        AdvancedSection(R.string.management_advanced_capabilities) {
            AdvancedNumberedItem(1, R.string.management_advanced_capability_apps)
            AdvancedNumberedItem(2, R.string.management_advanced_capability_tools)
            AdvancedNumberedItem(3, R.string.management_advanced_capability_files)
        }
        AdvancedSection(R.string.management_advanced_limits) {
            AdvancedNumberedItem(1, R.string.management_advanced_limit_compatibility)
            AdvancedNumberedItem(2, R.string.management_advanced_limit_privileges)
            AdvancedNumberedItem(3, R.string.management_advanced_limit_isolation)
        }
        AdvancedSection(R.string.management_subprocess_limit_title) {
            AdvancedParagraph(R.string.management_subprocess_limit_intro)
            AdvancedNumberedItem(1, R.string.management_subprocess_limit_entry)
            AdvancedNumberedItem(2, R.string.management_subprocess_limit_find_developer)
            AdvancedNumberedItem(3, R.string.management_subprocess_limit_change)
            AdvancedParagraph(R.string.management_subprocess_limit_scope)
        }
        AdvancedSection(R.string.management_advanced_root) {
            AdvancedParagraph(R.string.management_advanced_root_intro)
            Box(Modifier.fillMaxWidth().background(managementContentFill(), RoundedCornerShape(8.dp)).padding(16.dp)) {
                ManagementBody("su -", fontFamily = FontFamily.Monospace)
            }
            AdvancedParagraph(R.string.management_advanced_root_password)
            AdvancedParagraph(R.string.management_advanced_root_commands)
            AdvancedParagraph(R.string.management_advanced_root_scope)
        }
        AdvancedSection(R.string.management_advanced_contact) {
            AdvancedParagraph(R.string.management_advanced_contact_apps)
            AdvancedParagraph(R.string.management_advanced_contact_contribute)
            AdvancedParagraph(R.string.management_advanced_contact_email)
            AdvancedParagraph(R.string.management_advanced_contact_github)
        }
    }
}

@Composable
private fun AdvancedSection(@StringRes title: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementSectionHeading(stringResource(title))
        content()
    }
}

@Composable
private fun AdvancedParagraph(@StringRes text: Int) {
    ManagementBody(stringResource(text))
}

@Composable
private fun AdvancedNumberedItem(number: Int, @StringRes text: Int) {
    Row(Modifier.fillMaxWidth()) {
        ManagementBody("$number.", modifier = Modifier.width(28.dp))
        ManagementBody(stringResource(text), modifier = Modifier.weight(1f))
    }
}
