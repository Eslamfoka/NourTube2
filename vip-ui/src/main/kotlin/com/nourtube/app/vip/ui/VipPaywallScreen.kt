package com.nourtube.app.vip.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun VipPaywallScreen(onDone: () -> Unit, viewModel: VipViewModel = hiltViewModel()) {
    var code by remember { mutableStateOf("") }
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text("Unlock NourTube VIP")
        Text("Current tier: ${entitlement.tier}")
        OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Promo code") })
        Button(onClick = { viewModel.redeemPromoCode(code) }) { Text("Redeem") }
        Button(onClick = onDone) { Text("Close") }
    }
}
