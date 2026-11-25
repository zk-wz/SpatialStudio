package com.zkwz.spatialstudio.content.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.windows.BasicAlertDialog
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.rootfs.NewGuestAccount

/** Passwords are never saveable Compose state or part of persisted preferences. */
@Composable
fun GuestAccountPrompt(onDismiss: () -> Unit, onConfirm: (NewGuestAccount) -> Unit) {
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    val valid = NewGuestAccount.validName(name)
    val matches = password == repeated
    BasicAlertDialog(onDismissRequest = onDismiss, dialogContent = {
        Column(Modifier.widthIn(max = 540.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.guest_account_title))
            Text(stringResource(R.string.guest_account_name))
            TextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, isError = name.isNotEmpty() && !valid)
            Text(stringResource(R.string.guest_account_password))
            TextField(value = password, onValueChange = { password = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, clearable = false, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Text(stringResource(R.string.guest_account_confirm_password))
            TextField(value = repeated, onValueChange = { repeated = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, clearable = false, isError = !matches, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onDismiss) { Text(stringResource(R.string.guest_account_cancel)) }
                Button(enabled = valid && matches, onClick = {
                    val account = NewGuestAccount.create(name, password)
                    password = ""; repeated = ""
                    onConfirm(account)
                }) { Text(stringResource(R.string.guest_account_create)) }
            }
        }
    })
}
