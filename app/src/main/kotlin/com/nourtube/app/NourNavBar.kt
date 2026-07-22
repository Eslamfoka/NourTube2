package com.nourtube.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon

/**
 * Round 25 — "The NOUR Light Family" bottom nav.
 *
 * نور (nour) means *light*, so the whole bar is unified by one idea: **each tab is a source of
 * light, and selecting one turns its light on.** A glowing **NOUR** wordmark ([NourWordmark]) sits
 * across the top of the bar so the brand reads at a glance (owner request); below it the selected
 * tab's icon sits inside a rounded red "lightbox" with a soft glow bloom and a small 4-point
 * [NourSpark], while unselected tabs are calm, dim-white glyphs. That wordmark + lamp-glow language
 * + the red brand color ties all seven differently-shaped tabs together as one designed family,
 * replacing the stock Material [androidx.compose.material3.NavigationBar].
 *
 * Purely presentational: navigation wiring (the save/restore-state `navigateToTab`, the selected
 * route) stays in `NourTubeApp`, which just hands this the resolved [tabs] + [currentRoute].
 */
@Composable
fun NourNavBar(
    tabs: List<NourNavTab>,
    currentRoute: String?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        // A thin "beam of light" hairline across the top: brand accent + separation from content.
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(NavBeamBrush),
        )
        Surface(color = NourNavColors.Bar) {
            Column(Modifier.navigationBarsPadding()) {
                // The glowing NOUR wordmark — the brand spelled out on the bar (owner request), so the
                // identity reads at a glance above the (unchanged, clearly-iconed) tabs.
                NourWordmark()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        NourNavItem(
                            tab = tab,
                            selected = currentRoute == tab.route,
                            onClick = { onNavigate(tab.route) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The "NOUR" brand wordmark shown on the bar: the four letters in the brand red, widely tracked,
 * with a soft red glow (a [Shadow] blur — works on every API level, unlike Modifier.blur) and a
 * [NourSpark] flanking each side. This is the literal, always-legible expression of the brand the
 * owner asked for, sitting above the functional tab icons rather than replacing them.
 */
@Composable
private fun NourWordmark() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NourSpark(NourNavColors.Accent, Modifier.size(7.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            text = "NOUR",
            color = NourNavColors.Accent,
            fontWeight = FontWeight.Black,
            letterSpacing = 7.sp,
            style = MaterialTheme.typography.labelLarge.copy(
                // PERF (0.19.2): text-shadow blur cost scales ~radius², so a smaller radius is much
                // cheaper to draw while still reading as a soft glow on the dark bar (was 18f).
                shadow = Shadow(
                    color = NourNavColors.Accent.copy(alpha = 0.8f),
                    offset = Offset.Zero,
                    blurRadius = 7f,
                ),
            ),
        )
        // A touch more leading balance for the trailing letter-spacing after the R.
        Spacer(Modifier.width(4.dp))
        NourSpark(NourNavColors.Accent, Modifier.size(7.dp))
    }
}

/** One tab's data. [label]/[contentDescription] are resolved by the caller (it has the resources). */
data class NourNavTab(
    val route: String,
    val icon: ImageVector,
    val label: String,
    val contentDescription: String,
)

@Composable
private fun NourNavItem(
    tab: NourNavTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Single 0f..1f "how lit is this tab" value drives every visual: glow alpha, lightbox fade/scale,
    // icon/label colour, and the spark. Animating one value keeps the whole transition coherent.
    val lit by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "lit",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(role = Role.Tab, onClick = onClick)
            // Merge the icon + label into one node so TalkBack reads the tab as a single unit
            // ("Home, Tab, Selected") the way Material's NavigationBarItem did.
            .semantics(mergeDescendants = true) { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Fixed-size icon area so the lightbox fading in/out never shifts the row's layout.
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(width = 46.dp, height = 34.dp)) {
            // 1) Soft red glow bloom behind the lamp.
            if (lit > 0f) {
                Box(
                    Modifier
                        .size(width = 46.dp, height = 34.dp)
                        .graphicsLayer { alpha = lit }
                        .background(NavGlowBrush),
                )
            }
            // 2) The lamp itself — a rounded red lightbox that fades + scales up as it lights.
            if (lit > 0f) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 30.dp)
                        .graphicsLayer {
                            alpha = lit
                            val s = 0.82f + 0.18f * lit
                            scaleX = s
                            scaleY = s
                        }
                        .clip(RoundedCornerShape(13.dp))
                        .background(NavLampBrush),
                )
            }
            // 3) The glyph: white once lit (on the red lamp), dim-white when off.
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.contentDescription,
                tint = lerp(NourNavColors.Inactive, Color.White, lit),
                modifier = Modifier.size(23.dp),
            )
            // 4) The Nour spark — the shared brand token, sparks on with the lamp.
            if (lit > 0f) {
                NourSpark(
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-3).dp, y = 3.dp)
                        .size(9.dp)
                        .graphicsLayer {
                            alpha = lit
                            scaleX = lit
                            scaleY = lit
                        },
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = tab.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = lerp(NourNavColors.Inactive, NourNavColors.Accent, lit),
        )
    }
}

/**
 * The "Nour spark": a four-point light star drawn programmatically (no asset), used as the unifying
 * brand token that appears on the lit tab. Four points nods to NOUR's four letters without being a
 * literal N/O/U/R.
 */
@Composable
fun NourSpark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = minOf(size.width, size.height) / 2f
        val inner = outer * 0.34f
        val path = Path().apply {
            moveTo(cx, cy - outer)          // top point
            lineTo(cx + inner, cy - inner)
            lineTo(cx + outer, cy)          // right point
            lineTo(cx + inner, cy + inner)
            lineTo(cx, cy + outer)          // bottom point
            lineTo(cx - inner, cy + inner)
            lineTo(cx - outer, cy)          // left point
            lineTo(cx - inner, cy - inner)
            close()
        }
        drawPath(path, color)
    }
}

/** The NOUR bar's colour tokens — dark surface, brand red as "light", calm dim-white for the rest. */
object NourNavColors {
    val Bar = Color(0xFF141414)
    val Accent = Color(0xFFE53935)
    val AccentDark = Color(0xFFB71C1C)
    val Inactive = Color.White.copy(alpha = 0.62f)
}

// PERF (0.19.2): the active-tab glow + lamp gradients are constant, so build each Brush ONCE at
// file load instead of re-allocating them on every recomposition of the (always-on-screen) bar.
private val NavGlowBrush = Brush.radialGradient(
    listOf(NourNavColors.Accent.copy(alpha = 0.55f), Color.Transparent),
)
private val NavLampBrush = Brush.verticalGradient(
    listOf(NourNavColors.Accent, NourNavColors.AccentDark),
)
private val NavBeamBrush = Brush.horizontalGradient(
    listOf(Color.Transparent, NourNavColors.Accent.copy(alpha = 0.7f), Color.Transparent),
)
