package com.nourtube.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One feature block on the welcome screen: an emoji + title line and a short description. */
private data class WelcomeFeature(val emoji: String, val title: String, val body: String)

private val FEATURES_EN = listOf(
    WelcomeFeature("🎬", "YouTube — no ads, ever",
        "Any YouTube video, zero ads, no sign-in. Download video or audio in any quality, play in the background or a pop-up, screenshot, trim clips, subtitles. Your subscriptions newest-first, with new-video notifications."),
    WelcomeFeature("🌐", "Browser — the whole web, with a download button",
        "A real browser with tabs and pull-to-refresh. On almost any site, one tap saves the video you're watching to your gallery."),
    WelcomeFeature("🎵", "TikTok & Reels",
        "Scroll TikTok in the app, and paste any public link — TikTok, Facebook, Instagram, X — to watch or save it."),
    WelcomeFeature("⬇️", "Downloads — all in one place",
        "Every download — YouTube, web videos, live TV — in one manager with progress and your files."),
    WelcomeFeature("📺", "Live TV",
        "Live channels, movies, and full series, with a TV guide, catch-up, and multi-screen. Notifications for new episodes and match kick-offs."),
    WelcomeFeature("💬", "WhatsApp saver",
        "Save the WhatsApp statuses you've viewed, and chat photos and videos, to your gallery in one tap."),
    WelcomeFeature("🔒", "Built-in VPN", "Browse privately with a VPN built right in."),
)

private val FEATURES_AR = listOf(
    WelcomeFeature("🎬", "يوتيوب — بدون إعلانات نهائيًا",
        "أي فيديو على يوتيوب بلا إعلانات وبدون تسجيل دخول. حمّل الفيديو أو الصوت بأي جودة، وشغّل في الخلفية أو نافذة عائمة، والتقط لقطات، وقص المقاطع، وشغّل الترجمة. اشتراكاتك بالأحدث أولًا مع إشعارات الفيديوهات الجديدة."),
    WelcomeFeature("🌐", "المتصفّح — كل الإنترنت مع زر تحميل",
        "متصفّح كامل بتبويبات وسحب للتحديث. في أغلب المواقع، ضغطة واحدة تحفظ الفيديو الذي تشاهده إلى المعرض."),
    WelcomeFeature("🎵", "تيك توك و Reels",
        "تصفّح تيك توك داخل التطبيق، والصق أي رابط عام — تيك توك، فيسبوك، إنستغرام، X — لمشاهدته أو حفظه."),
    WelcomeFeature("⬇️", "التنزيلات — كلها في مكان واحد",
        "كل ما تُنزّله — يوتيوب، فيديوهات المواقع، البث المباشر — في مدير واحد مع التقدّم وملفاتك."),
    WelcomeFeature("📺", "البث المباشر",
        "قنوات وأفلام ومسلسلات كاملة، مع دليل القنوات وإعادة المشاهدة وشاشة متعددة. إشعارات للحلقات الجديدة وبدء المباريات."),
    WelcomeFeature("💬", "حافظ حالات واتساب",
        "احفظ حالات واتساب التي شاهدتها وصور وفيديوهات محادثاتك إلى معرضك بضغطة واحدة."),
    WelcomeFeature("🔒", "VPN مدمج", "تصفّح بخصوصية عبر VPN مدمج داخل التطبيق."),
)

/**
 * The first-run welcome screen (0.23.x) — a full-screen scroll of what the app does, shown once. The
 * owner is launching to friends, so the first thing a new user sees is a clear tour of every feature.
 * Language follows the app's current language ([isArabic]); the content is the bilingual copy in
 * `docs/welcome_message.md`.
 */
@Composable
fun WelcomeScreen(isArabic: Boolean, onStart: () -> Unit) {
    val features = if (isArabic) FEATURES_AR else FEATURES_EN
    val title = if (isArabic) "أهلًا بك في NourTube" else "Welcome to NourTube"
    val subtitle = if (isArabic) {
        "كل ما تشاهده في تطبيق واحد — بدون إعلانات، بدون حسابات."
    } else {
        "Everything you watch, in one app — no ads, no accounts."
    }
    val cta = if (isArabic) "ابدأ" else "Get started"

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                features.forEach { feature ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
                        Text(feature.emoji, fontSize = 24.sp, modifier = Modifier.padding(end = 12.dp))
                        Column {
                            Text(feature.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Text(feature.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().padding(24.dp).height(52.dp),
            ) {
                Text(cta, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
