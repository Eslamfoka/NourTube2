package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import androidx.annotation.StringRes

/**
 * Backs the Nova home dashboard (redesign T10): account footer facts, per-section "Last updated"
 * freshness, per-card refresh, and logout (which must also drop the catalog caches).
 */
/** Per-card refresh state for the Nova-style home animation (Round 10). */
enum class SectionRefreshState { Idle, Updating, Waiting }

@HiltViewModel
class IptvHomeViewModel @Inject constructor(
    private val credentialStore: IptvCredentialStore,
    private val repository: IptvCatalogRepository,
    private val profileNameStore: IptvProfileNameStore,
) : ViewModel() {

    val accountInfo: StateFlow<IptvAccountInfo?> = credentialStore.accountInfo
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What to greet the user as — a real name, not the portal's account id. Null until chosen. */
    val displayName: StateFlow<String?> = profileNameStore.displayName
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Pre-fills the first-run prompt from the device's Google account, when there is one. */
    fun suggestedName(): String = profileNameStore.suggestedNameFromDeviceAccount().orEmpty()

    fun setDisplayName(name: String) {
        viewModelScope.launch { profileNameStore.setDisplayName(name) }
    }

    fun skipNamePrompt() {
        viewModelScope.launch { profileNameStore.skipNamePrompt() }
    }

    /** Drives the one-time first-run prompt; false until the user answers it either way. */
    val hasBeenAskedName: StateFlow<Boolean> = profileNameStore.hasBeenAsked
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val lastUpdated: StateFlow<Map<IptvSection, Long>> = repository.lastUpdated

    private val _liveCatalog = MutableStateFlow<LiveCatalog?>(null)

    /** Live channels + categories for the Home Live section; null until loaded (or if it failed). */
    val liveCatalog: StateFlow<LiveCatalog?> = _liveCatalog.asStateFlow()

    init {
        viewModelScope.launch { _liveCatalog.value = runCatching { repository.liveCatalog() }.getOrNull() }
    }

    fun reloadLive() {
        viewModelScope.launch { _liveCatalog.value = runCatching { repository.liveCatalog() }.getOrNull() }
    }

    private val _refreshStates = MutableStateFlow(
        mapOf(
            IptvSection.Live to SectionRefreshState.Idle,
            IptvSection.Movies to SectionRefreshState.Idle,
            IptvSection.Series to SectionRefreshState.Idle,
        ),
    )

    /** Each section's live refresh state — drives the "Updating"/"Waiting" card overlays. */
    val refreshStates: StateFlow<Map<IptvSection, SectionRefreshState>> = _refreshStates.asStateFlow()

    private fun setState(section: IptvSection, state: SectionRefreshState) {
        _refreshStates.value = _refreshStates.value + (section to state)
    }

    private suspend fun forceLoad(section: IptvSection) {
        runCatching {
            when (section) {
                IptvSection.Live -> repository.liveCatalog(force = true)
                IptvSection.Movies -> repository.movieCatalog(force = true)
                IptvSection.Series -> repository.seriesCatalog(force = true)
            }
        }
    }

    /** Force-refetches one section, flipping its card into the "Updating" state until it completes. */
    fun refreshSection(section: IptvSection) {
        viewModelScope.launch {
            setState(section, SectionRefreshState.Updating)
            forceLoad(section)
            setState(section, SectionRefreshState.Idle)
        }
    }

    /**
     * Refreshes all three sections in sequence (Round 10 Nova animation): the current one shows
     * "Updating", the not-yet-started ones show "Waiting", finished ones return to Idle.
     */
    fun refreshAll() {
        viewModelScope.launch {
            val order = listOf(IptvSection.Live, IptvSection.Movies, IptvSection.Series)
            order.forEach { setState(it, SectionRefreshState.Waiting) }
            order.forEach { section ->
                setState(section, SectionRefreshState.Updating)
                forceLoad(section)
                setState(section, SectionRefreshState.Idle)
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
    onOpenQueue: () -> Unit = {},
    onPlayChannel: (IptvChannel) -> Unit = {},
) {
    val homeVm: IptvHomeViewModel = hiltViewModel()
    val iptvVm: IptvViewModel = hiltViewModel()
    val accountInfo by homeVm.accountInfo.collectAsStateWithLifecycle()
    val credentials by iptvVm.credentials.collectAsStateWithLifecycle()
    val lastUpdated by homeVm.lastUpdated.collectAsStateWithLifecycle()
    val refreshStates by homeVm.refreshStates.collectAsStateWithLifecycle()
    val liveCatalog by homeVm.liveCatalog.collectAsStateWithLifecycle()

    val displayName by homeVm.displayName.collectAsStateWithLifecycle()
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showNamePrompt by remember { mutableStateOf(false) }
    // Ask once, the first time the dashboard is opened without a name set.
    val hasBeenAskedName by homeVm.hasBeenAskedName.collectAsStateWithLifecycle()
    // Shared build only. The owner's own build greets them from their portal account as it always
    // has, and must not be interrupted by a name prompt they never asked for.
    LaunchedEffect(hasBeenAskedName) {
        if (iptvVm.isPreconfiguredAccount && !hasBeenAskedName) showNamePrompt = true
    }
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
                        Icon(Icons.Filled.Settings, stringResource(R.string.iptv_settings), tint = IptvPalette.TextPrimary)
                    }
                    DropdownMenu(expanded = settingsExpanded, onDismissRequest = { settingsExpanded = false }) {
                        if (!iptvVm.isPreconfiguredAccount) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.iptv_log_out)) },
                            onClick = {
                                settingsExpanded = false
                                showLogoutConfirm = true
                            },
                        )
                        }
                        if (iptvVm.isPreconfiguredAccount) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.iptv_change_your_name)) },
                            onClick = {
                                settingsExpanded = false
                                showNamePrompt = true
                            },
                        )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            LiveHomeSection(
                catalog = liveCatalog,
                onPlayChannel = onPlayChannel,
                onSeeAll = { onOpenSection("live") },
                onSearch = onMasterSearch,
            )

            Spacer(Modifier.height(16.dp))
            BoxWithConstraints {
                val isWide = maxWidth >= 600.dp
                if (isWide) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeSectionCard(
                            icon = Icons.Filled.Movie,
                            label = stringResource(R.string.iptv_section_movies),
                            tint = Color(0xFF3D5AFE),
                            lastUpdatedMs = lastUpdated[IptvSection.Movies], nowMs = nowMs,
                            refreshState = refreshStates[IptvSection.Movies] ?: SectionRefreshState.Idle,
                            onClick = { onOpenSection("movies") },
                            onRefresh = { homeVm.refreshAll() },
                            modifier = Modifier.weight(1f).height(220.dp),
                        )
                        HomeSectionCard(
                            icon = Icons.Filled.Theaters,
                            label = stringResource(R.string.iptv_section_series),
                            tint = Color(0xFF00BFA5),
                            lastUpdatedMs = lastUpdated[IptvSection.Series], nowMs = nowMs,
                            refreshState = refreshStates[IptvSection.Series] ?: SectionRefreshState.Idle,
                            onClick = { onOpenSection("series") },
                            onRefresh = { homeVm.refreshAll() },
                            modifier = Modifier.weight(1f).height(220.dp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HomeSectionCard(
                                icon = Icons.Filled.Movie,
                            label = stringResource(R.string.iptv_section_movies),
                            tint = Color(0xFF3D5AFE),
                                lastUpdatedMs = lastUpdated[IptvSection.Movies], nowMs = nowMs,
                                refreshState = refreshStates[IptvSection.Movies] ?: SectionRefreshState.Idle,
                                onClick = { onOpenSection("movies") },
                                onRefresh = { homeVm.refreshAll() },
                                modifier = Modifier.weight(1f).height(140.dp),
                            )
                            HomeSectionCard(
                                icon = Icons.Filled.Theaters,
                            label = stringResource(R.string.iptv_section_series),
                            tint = Color(0xFF00BFA5),
                                lastUpdatedMs = lastUpdated[IptvSection.Series], nowMs = nowMs,
                                refreshState = refreshStates[IptvSection.Series] ?: SectionRefreshState.Idle,
                                onClick = { onOpenSection("series") },
                                onRefresh = { homeVm.refreshAll() },
                                modifier = Modifier.weight(1f).height(140.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeFeaturePill(
                    Icons.Filled.MenuBook,
                    stringResource(R.string.iptv_pill_live_with_epg),
                    onEpg,
                    Modifier.weight(1f),
                )
                HomeFeaturePill(
                    Icons.Filled.GridView,
                    stringResource(R.string.iptv_pill_multi_screen),
                    onMultiScreen,
                    Modifier.weight(1f),
                )
                HomeFeaturePill(
                    Icons.Filled.History,
                    stringResource(R.string.iptv_pill_catch_up),
                    onCatchUp,
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeFeaturePill(
                    Icons.AutoMirrored.Filled.PlaylistPlay,
                    stringResource(R.string.iptv_pill_play_queue),
                    onOpenQueue,
                    Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(20.dp))
            // Hidden on the pre-configured (shared) build: the portal id and expiry are the owner's
            // account details, not the user's, and showing them just puts the line id on screen.
            if (!iptvVm.isPreconfiguredAccount) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = stringResource(
                        R.string.iptv_expiration,
                        formatExpirationDate(accountInfo?.expDateUnixSeconds),
                    ),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                )
                // Item 4f (NourTube2): the raw IPTV line username is no longer shown here.
            }
            }

            // Round 26: how many devices this subscription can stream on at once, and how many are
            // streaming right now. This is the answer to "it drops when many people use it" — the
            // portal refuses the next stream past the cap, which on the phone just looks like the
            // app failing. Hidden when the portal doesn't report the numbers.
            accountInfo?.maxConnections?.let { max ->
                val active = accountInfo?.activeConnections
                val atLimit = accountInfo?.isAtConnectionLimit == true
                Spacer(Modifier.height(6.dp))
                Text(
                    // stringResource cannot be called inside buildString (that lambda is not
                    // composable), so the pieces are resolved first and joined after.
                    text = if (active != null) {
                        stringResource(R.string.iptv_connections_in_use, active, max)
                    } else {
                        stringResource(R.string.iptv_connections_allowed, max)
                    } + if (atLimit) stringResource(R.string.iptv_connections_at_limit) else "",
                    color = if (atLimit) IptvPalette.AccentGold else IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (atLimit) FontWeight.Bold else FontWeight.Normal,
                )
            }
            // Item 4d (NourTube2): keep the last lines clear of the bottom navigation bar.
            Spacer(Modifier.height(112.dp))
        }
    }

    if (showNamePrompt) {
        // Asked once, on first open. Pre-filled from the device's Google account when there is one,
        // so most people just tap Save. Not dismissable by tapping outside — an empty greeting is
        // the thing this exists to avoid — but "Skip" is always available.
        var typedName by remember { mutableStateOf(homeVm.suggestedName()) }
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.iptv_name_prompt_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.iptv_name_prompt_note),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = typedName,
                        onValueChange = { typedName = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.iptv_name_prompt_placeholder)) },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        homeVm.setDisplayName(typedName)
                        showNamePrompt = false
                    },
                    enabled = typedName.isNotBlank(),
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    homeVm.skipNamePrompt()
                    showNamePrompt = false
                }) { Text(stringResource(R.string.action_skip)) }
            },
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text(stringResource(R.string.iptv_logout_title)) },
            text = { Text(stringResource(R.string.iptv_logout_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        homeVm.logout()
                        // Also reset the legacy VM's session state (parental unlock etc.).
                        iptvVm.logout()
                    },
                ) { Text(stringResource(R.string.iptv_log_out)) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun formatHomeClock(nowMs: Long): String =
    Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a  MMM d, yyyy"))

/** Time-of-day greeting for the Round 12 dashboard hero, as a string resource id. */
@StringRes
private fun greetingResForHour(nowMs: Long): Int =
    when (Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).hour) {
        in 5..11 -> R.string.iptv_greeting_morning
        in 12..16 -> R.string.iptv_greeting_afternoon
        in 17..21 -> R.string.iptv_greeting_evening
        else -> R.string.iptv_greeting_late_night
    }

@Composable
private fun HomeSectionCard(
    icon: ImageVector,
    label: String,
    /** Round 12 polish: each section carries its own signature glow (Live red, Movies indigo, Series teal). */
    tint: Color,
    lastUpdatedMs: Long?,
    nowMs: Long,
    refreshState: SectionRefreshState,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IptvFrostedCard(onClick = onClick, modifier = modifier) {
        // Round 14: the signature glow becomes a projector spot radiating from behind the
        // medallion (upper-center) instead of a wash from the card's foot.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(tint.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(x = 300f, y = 210f),
                        radius = 380f,
                    ),
                ),
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            // Icon medallion inside a soft glow ring — the lobby door's light.
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.15f)),
                )
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = IptvPalette.TextPrimary, modifier = Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = label,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        R.string.iptv_last_updated,
                        iptvFreshnessLabel(lastUpdatedMs, nowMs),
                    ),
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                )
                IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.iptv_refresh_section, label),
                        tint = IptvPalette.TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Round 10 Nova-style refresh animation: a dark overlay with a spinner + "Updating" while
        // this card is refreshing, or a clock + "Waiting" while it's queued behind another card.
        if (refreshState != SectionRefreshState.Idle) {
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (refreshState == SectionRefreshState.Updating) {
                        CircularProgressIndicator(
                            color = IptvPalette.AccentRed,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.iptv_updating),
                            color = IptvPalette.TextPrimary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    } else {
                        Icon(
                            Icons.Filled.Schedule,
                            contentDescription = null,
                            tint = IptvPalette.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.iptv_waiting),
                            color = IptvPalette.TextSecondary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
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
        // Round 14: gold hairline ties the pills to the marquee language.
        Box(
            Modifier
                .matchParentSize()
                .border(1.dp, IptvPalette.AccentGold.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = IptvPalette.AccentGold, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                softWrap = true,
            )
        }
    }
}


/** Live TV home: search box, category chips, "now showing" card and a 3-column channel grid. */
@Composable
private fun LiveHomeSection(
    catalog: LiveCatalog?,
    onPlayChannel: (IptvChannel) -> Unit,
    onSeeAll: () -> Unit,
    onSearch: () -> Unit,
) {
    var selectedCat by remember { mutableStateOf<String?>(null) }
    // Search box: opens Master Search (the real search lives there).
    IptvFrostedCard(onClick = onSearch, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = IptvPalette.TextSecondary)
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.iptv_master_search),
                color = IptvPalette.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    if (catalog == null) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = IptvPalette.AccentRed)
        }
        return
    }
    val chips = catalog.categories.take(8)
    androidx.compose.foundation.lazy.LazyRow(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { LiveChip("\u0627\u0644\u0643\u0644", selectedCat == null) { selectedCat = null } }
        items(chips.size) { i ->
            val c = chips[i]
            LiveChip(c.name, selectedCat == c.id) { selectedCat = c.id }
        }
    }
    val channels = remember(catalog, selectedCat) {
        (if (selectedCat == null) catalog.channels else catalog.channels.filter { it.categoryId == selectedCat }).take(24)
    }
    val featured = channels.firstOrNull()
    if (featured != null) {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "\u064a\u064f\u0639\u0631\u0636 \u0627\u0644\u0622\u0646",
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF5E0F14), IptvPalette.AccentRed)))
                .clickable { onPlayChannel(featured) },
        ) {
            Box(
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color.White)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) { Text("\u25cf LIVE", color = IptvPalette.AccentRed, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            ChannelLogo(featured, Modifier.align(Alignment.Center).size(72.dp))
            Text(
                featured.name,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "\u0627\u0644\u0642\u0646\u0648\u0627\u062a",
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSeeAll) { Text("See all", color = IptvPalette.AccentRed) }
    }
    channels.drop(1).chunked(3).forEach { rowItems ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rowItems.forEach { ch ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(IptvPalette.CardWhite)
                        .clickable { onPlayChannel(ch) }
                        .padding(vertical = 12.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ChannelLogo(ch, Modifier.size(52.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        ch.name,
                        color = IptvPalette.TextPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        "\u25cf \u0645\u0628\u0627\u0634\u0631",
                        color = IptvPalette.AccentRed,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun LiveChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) IptvPalette.AccentRed.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, if (selected) IptvPalette.AccentRed else IptvPalette.CardStroke, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (selected) IptvPalette.AccentRed else IptvPalette.TextPrimary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/** The channel's own logo from the stream data, with a coloured letter tile when it is missing or fails to load. */
@Composable
private fun ChannelLogo(channel: IptvChannel, modifier: Modifier = Modifier) {
    val url = channel.iconUrl
    var loaded by remember(url) { mutableStateOf(false) }
    val tiles = listOf(0xFFE53935, 0xFF1E88E5, 0xFF8E24AA, 0xFF43A047, 0xFFFB8C00, 0xFF546E7A)
    val tile = Color(tiles[(channel.name.hashCode() and 0x7fffffff) % tiles.size])
    Box(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).background(if (loaded) Color.White.copy(alpha = 0.92f) else tile),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                channel.name.trim().take(1).uppercase(),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
            )
        }
        if (!url.isNullOrBlank()) {
            coil3.compose.AsyncImage(
                model = url,
                contentDescription = channel.name,
                modifier = Modifier.fillMaxSize().padding(if (loaded) 4.dp else 0.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                onSuccess = { loaded = true },
            )
        }
    }
}
