package com.nourtube.app.iptv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * Backs the Nova home dashboard (redesign T10): account footer facts, per-section "Last updated"
 * freshness, per-card refresh, and logout (which must also drop the catalog caches).
 */
@HiltViewModel
class IptvHomeViewModel @Inject constructor(
    private val credentialStore: IptvCredentialStore,
    private val repository: IptvCatalogRepository,
) : ViewModel() {

    val accountInfo: StateFlow<IptvAccountInfo?> = credentialStore.accountInfo
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val lastUpdated: StateFlow<Map<IptvSection, Long>> = repository.lastUpdated

    /** Force-refetches one section in the background; failures keep the stale cache (repo policy). */
    fun refreshSection(section: IptvSection) {
        viewModelScope.launch {
            runCatching {
                when (section) {
                    IptvSection.Live -> repository.liveCatalog(force = true)
                    IptvSection.Movies -> repository.movieCatalog(force = true)
                    IptvSection.Series -> repository.seriesCatalog(force = true)
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            credentialStore.clear()
            repository.invalidateAll()
        }
    }
}

/**
 * The Nova-style IPTV home dashboard (redesign T10, reference screenshot: home page): top bar
 * (logo, live clock, Master Search, parental lock, settings), three big section cards with
 * last-updated + refresh, three feature pills (EPG / Multi-Screen / Catch Up), and the
 * expiration/logged-in footer.
 */
@Composable
fun IptvHomeScreen(
    onOpenSection: (String) -> Unit,
    onMasterSearch: () -> Unit,
    onEpg: () -> Unit,
    onMultiScreen: () -> Unit,
    onCatchUp: () -> Unit,
) {
    val homeVm: IptvHomeViewModel = hiltViewModel()
    val iptvVm: IptvViewModel = hiltViewModel()
    val accountInfo by homeVm.accountInfo.collectAsStateWithLifecycle()
    val credentials by iptvVm.credentials.collectAsStateWithLifecycle()
    val lastUpdated by homeVm.lastUpdated.collectAsStateWithLifecycle()

    var showLogoutConfirm by remember { mutableStateOf(false) }
    var settingsExpanded by remember { mutableStateOf(false) }

    // Live clock, re-rendered every minute (Nova's top-bar "11:12 PM  Jul 17,2026").
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(60_000)
        }
    }

    IptvGradientBackground {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NourTubeLogo()
                Spacer(Modifier.width(12.dp))
                Text(
                    text = formatHomeClock(nowMs),
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.weight(1f))
                ParentalLockButton(iptvVm)
                Box {
                    IconButton(onClick = { settingsExpanded = true }) {
                        Icon(Icons.Filled.Settings, "Settings", tint = IptvPalette.TextPrimary)
                    }
                    DropdownMenu(expanded = settingsExpanded, onDismissRequest = { settingsExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Log out") },
                            onClick = {
                                settingsExpanded = false
                                showLogoutConfirm = true
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            IptvFrostedCard(onClick = onMasterSearch, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, null, tint = IptvPalette.TextPrimary)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Master Search",
                        color = IptvPalette.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            BoxWithConstraints {
                val isWide = maxWidth >= 600.dp
                if (isWide) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeSectionCard(
                            icon = Icons.Filled.LiveTv, label = "LIVE TV",
                            lastUpdatedMs = lastUpdated[IptvSection.Live], nowMs = nowMs,
                            onClick = { onOpenSection("live") },
                            onRefresh = { homeVm.refreshSection(IptvSection.Live) },
                            modifier = Modifier.weight(1.1f).height(220.dp),
                        )
                        HomeSectionCard(
                            icon = Icons.Filled.Movie, label = "MOVIES",
                            lastUpdatedMs = lastUpdated[IptvSection.Movies], nowMs = nowMs,
                            onClick = { onOpenSection("movies") },
                            onRefresh = { homeVm.refreshSection(IptvSection.Movies) },
                            modifier = Modifier.weight(1f).height(220.dp),
                        )
                        HomeSectionCard(
                            icon = Icons.Filled.Theaters, label = "SERIES",
                            lastUpdatedMs = lastUpdated[IptvSection.Series], nowMs = nowMs,
                            onClick = { onOpenSection("series") },
                            onRefresh = { homeVm.refreshSection(IptvSection.Series) },
                            modifier = Modifier.weight(1f).height(220.dp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeSectionCard(
                            icon = Icons.Filled.LiveTv, label = "LIVE TV",
                            lastUpdatedMs = lastUpdated[IptvSection.Live], nowMs = nowMs,
                            onClick = { onOpenSection("live") },
                            onRefresh = { homeVm.refreshSection(IptvSection.Live) },
                            modifier = Modifier.fillMaxWidth().height(150.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HomeSectionCard(
                                icon = Icons.Filled.Movie, label = "MOVIES",
                                lastUpdatedMs = lastUpdated[IptvSection.Movies], nowMs = nowMs,
                                onClick = { onOpenSection("movies") },
                                onRefresh = { homeVm.refreshSection(IptvSection.Movies) },
                                modifier = Modifier.weight(1f).height(140.dp),
                            )
                            HomeSectionCard(
                                icon = Icons.Filled.Theaters, label = "SERIES",
                                lastUpdatedMs = lastUpdated[IptvSection.Series], nowMs = nowMs,
                                onClick = { onOpenSection("series") },
                                onRefresh = { homeVm.refreshSection(IptvSection.Series) },
                                modifier = Modifier.weight(1f).height(140.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeFeaturePill(Icons.Filled.MenuBook, "LIVE WITH EPG", onEpg, Modifier.weight(1f))
                HomeFeaturePill(Icons.Filled.GridView, "MULTI-SCREEN", onMultiScreen, Modifier.weight(1f))
                HomeFeaturePill(Icons.Filled.History, "CATCH UP", onCatchUp, Modifier.weight(1f))
            }

            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "Expiration : ${formatExpirationDate(accountInfo?.expDateUnixSeconds)}",
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    text = "Logged in : ${accountInfo?.username ?: credentials?.username ?: ""}",
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("Log out?") },
            text = { Text("Your portal login and cached lists will be cleared.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        homeVm.logout()
                        // Also reset the legacy VM's session state (parental unlock etc.).
                        iptvVm.logout()
                    },
                ) { Text("Log out") }
            },
            dismissButton = { TextButton(onClick = { showLogoutConfirm = false }) { Text("Cancel") } },
        )
    }
}

private fun formatHomeClock(nowMs: Long): String =
    Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a  MMM d, yyyy"))

@Composable
private fun HomeSectionCard(
    icon: ImageVector,
    label: String,
    lastUpdatedMs: Long?,
    nowMs: Long,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IptvFrostedCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Icon(icon, null, tint = IptvPalette.TextPrimary, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                text = label,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Last updated: ${formatAgo(lastUpdatedMs, nowMs)}",
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "Refresh $label",
                        tint = IptvPalette.TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeFeaturePill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IptvFrostedCard(onClick = onClick, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = IptvPalette.TextPrimary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
