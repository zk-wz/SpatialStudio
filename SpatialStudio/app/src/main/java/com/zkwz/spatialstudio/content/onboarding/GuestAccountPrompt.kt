package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.rootfs.NewGuestAccount

/** The first-run account form is a full page of the existing transparent tour. */
@Composable
internal fun GuestAccountPage(
    onBack: () -> Unit,
    onConfirm: (NewGuestAccount) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.guest_account_title),
            fontSize = 52.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        GuestAccountForm(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            labelColor = ink.copy(alpha = 0.82f),
            labelSize = 22.sp,
            onConfirm = onConfirm,
        ) { enabled, submit ->
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
                Button(onClick = onBack, size = ButtonDefaults.Regular, modifier = Modifier.height(56.dp).widthIn(min = 180.dp)) {
                    Text(stringResource(R.string.guest_account_back), fontSize = 24.sp)
                }
                OnboardingActionButton(stringResource(R.string.guest_account_next), enabled = enabled, onClick = submit)
            }
        }
    }
}

/** Only the non-onboarding environment recovery entry uses a dialog. */
@Composable
fun GuestAccountPrompt(onDismiss: () -> Unit, onConfirm: (NewGuestAccount) -> Unit) {
    BasicAlertDialog(onDismissRequest = onDismiss, dialogContent = {
        Column(Modifier.widthIn(max = 540.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.guest_account_title))
            GuestAccountForm(onConfirm = onConfirm) { enabled, submit ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onDismiss) { Text(stringResource(R.string.guest_account_cancel)) }
                    Button(enabled = enabled, onClick = submit) { Text(stringResource(R.string.guest_account_create)) }
                }
            }
        }
    })
}

/** Passwords are never saveable Compose state or part of persisted preferences. */
@Composable
private fun GuestAccountForm(
    onConfirm: (NewGuestAccount) -> Unit,
    modifier: Modifier = Modifier,
    labelColor: Color = Color.Unspecified,
    labelSize: TextUnit = TextUnit.Unspecified,
    actions: @Composable (Boolean, () -> Unit) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    val valid = NewGuestAccount.validName(name)
    val matches = password == repeated
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.guest_account_name), color = labelColor, fontSize = labelSize)
            TextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, isError = name.isNotEmpty() && !valid)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.guest_account_password), color = labelColor, fontSize = labelSize)
            TextField(value = password, onValueChange = { password = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, clearable = false, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.guest_account_confirm_password), color = labelColor, fontSize = labelSize)
            TextField(value = repeated, onValueChange = { repeated = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, clearable = false, isError = !matches, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        }
        actions(valid && matches) {
            val account = NewGuestAccount.create(name, password)
            password = ""; repeated = ""
            onConfirm(account)
        }
    }
}
