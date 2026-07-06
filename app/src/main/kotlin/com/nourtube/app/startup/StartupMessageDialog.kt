package com.nourtube.app.startup

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun StartupMessageDialog(viewModel: StartupMessageViewModel = hiltViewModel()) {
    val shouldShow by viewModel.shouldShow.collectAsStateWithLifecycle()
    val context = LocalContext.current

    if (shouldShow) {
        AlertDialog(
            onDismissRequest = { viewModel.dismiss() },
            title = { Text("About NourTube") },
            text = {
                Column {
                    Text("This app (NourTube) was developed and customized by Eslam Mohamed.")
                    ClickableText(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                                append("Contact: $DEVELOPER_PHONE_NUMBER")
                            }
                        },
                        onClick = {
                            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$DEVELOPER_PHONE_NUMBER"))
                            context.startActivity(intent)
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismiss() }) { Text("Got it") }
            },
        )
    }
}
