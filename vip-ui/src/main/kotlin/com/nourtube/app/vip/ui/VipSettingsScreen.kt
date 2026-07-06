package com.nourtube.app.vip.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun VipSettingsScreen(viewModel: VipViewModel = hiltViewModel()) {
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text("Tier: ${entitlement.tier}")
        Text("Source: ${entitlement.source}")
        Text("Expires: ${entitlement.expiresAt ?: "never"}")
        Text("Unlocked features: ${entitlement.features.joinToString()}")
    }
}
