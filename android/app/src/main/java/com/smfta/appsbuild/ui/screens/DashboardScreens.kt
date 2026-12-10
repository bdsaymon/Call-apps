package com.smfta.appsbuild.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

@Composable
fun OverviewDashboardScreen(
    vm: MainViewModel,
    onNavigate: (String) -> Unit
) {
    val projects by vm.projects.collectAsState()
    val builds by vm.builds.collectAsState()
    val artifacts by vm.artifacts.collectAsState()
    val settings by vm.settings.collectAsState()

    val quickTabs = listOf(
        Triple("Overview", Icons.Default.Home, "overview"),
        Triple("Build Studio", Icons.Default.RocketLaunch, "build_apk"),
        Triple("Projects", Icons.Default.Folder, "project_library"),
        Triple("AI Repair", Icons.Default.AutoFixHigh, "ai_fixer"),
        Triple("Security", Icons.Default.Security, "security_center")
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(GraphiteBlack)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF1E1712), Color(0xFF10131C))))
                        .border(1.dp, NeonOrange.copy(alpha = 0.65f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.ExtraBold)) { append("SMFTA ") }
                            withStyle(SpanStyle(color = NeonOrange, fontWeight = FontWeight.ExtraBold)) { append("APPS ") }
                            withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.ExtraBold)) { append("BUILD") }
                        },
                        fontSize = 18.sp
                    )
                    Text("Build • Deploy • Grow", fontSize = 12.sp, color = TextSecondary)
                }
                IconButton(
                    onClick = { onNavigate("notifications") },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(CardDark)
                        .border(1.dp, BorderSubtle, CircleShape)
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = "Notifications", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = { onNavigate("settings") },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(CardDark)
                        .border(1.dp, BorderSubtle, CircleShape)
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(quickTabs) { (label, icon, route) ->
                    val active = route == "overview"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (active) Brush.horizontalGradient(listOf(NeonOrange, NeonOrangeGlow))
                                else Brush.horizontalGradient(listOf(CardDark, CardDark))
                            )
                            .border(1.dp, if (active) NeonOrangeGlow else BorderSubtle, RoundedCornerShape(50))
                            .clickable { onNavigate(route) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, contentDescription = null, tint = if (active) TextPrimary else TextSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(label, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = if (active) TextPrimary else TextSecondary)
                        }
                    }
                }
            }
        }

        // Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF171412), Color(0xFF2B1306), Color(0xFF121015)),
                            start = Offset(0f, 0f),
                            end = Offset(900f, 500f)
                        )
                    )
                    .border(
                        1.5.dp,
                        Brush.linearGradient(listOf(NeonOrange.copy(alpha = 0.7f), BorderSubtle, NeonOrange)),
                        RoundedCornerShape(22.dp)
                    )
                    .padding(18.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1.35f)) {
                        Text("Build Android Apps.", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = TextPrimary)
                        Text("Smarter.", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = NeonOrange)
                        Spacer(Modifier.height(6.dp))
                        Text("Cloud Gradle builds, AI-assisted fixes, and verified APK downloads.", fontSize = 12.sp, color = TextSecondary, lineHeight = 16.sp)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Brush.horizontalGradient(listOf(Color(0xFFFF9F1C), NeonOrange)))
                                    .clickable { onNavigate("import_project") }
                                    .padding(horizontal = 14.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Import Project", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GraphiteBlack)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = GraphiteBlack, modifier = Modifier.size(14.dp))
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xAA161B26))
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(50))
                                    .clickable { onNavigate("github_connect") }
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    if (settings.githubUsername.isNotBlank()) "@${settings.githubUsername}" else "GitHub Manager",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    AndroidMascotHero(modifier = Modifier.size(104.dp))
                }
            }
        }

        // 1. Project Summary
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatCard("Projects", projects.size.toString(), Icons.Default.Folder, NeonOrange, Modifier.weight(1f)) {
                    onNavigate("project_library")
                }
                StatCard("Builds", builds.size.toString(), Icons.Default.RocketLaunch, ElectricPurple, Modifier.weight(1f)) {
                    onNavigate("build_history")
                }
                StatCard("Verified APKs", artifacts.size.toString(), Icons.Default.Inventory2, EmeraldGreen, Modifier.weight(1f)) {
                    onNavigate("apk_library")
                }
            }
        }

        // 2. Quick Actions (Organized Sections, not cluttered)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FeatureTile("Build Studio", "APK • AAB • Queue • Logs", Icons.Default.RocketLaunch, NeonOrange, Modifier.weight(1f)) {
                        onNavigate("build_apk")
                    }
                    FeatureTile("Branding Studio", "Icon • Splash • Identity", Icons.Default.Palette, CyanBlue, Modifier.weight(1f)) {
                        onNavigate("branding_studio")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FeatureTile("AI Repair Assistant", "Diagnose • Safe Patch • Rebuild", Icons.Default.AutoFixHigh, ElectricPurple, Modifier.weight(1f)) {
                        onNavigate("ai_fixer")
                    }
                    FeatureTile("Security Center", "Scanner • Signing • SHA-256", Icons.Default.Security, EmeraldGreen, Modifier.weight(1f)) {
                        onNavigate("security_center")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FeatureTile("Website to APK", "HTTPS • WebView • Gradle ZIP", Icons.Default.Language, EmeraldGreen, Modifier.weight(1f)) {
                        onNavigate("website_to_apk")
                    }
                    FeatureTile("APK Tools", "Manifest • Permissions • AAB", Icons.Default.Android, CyanBlue, Modifier.weight(1f)) {
                        onNavigate("apk_tools")
                    }
                }
            }
        }

        // 3. System Health & Build Status
        item {
            NeonGlowCard(
                glowColor = CyanBlue,
                onClick = { onNavigate("system_diagnostics") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = CyanBlue, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("System Health & Diagnostics", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (settings.backendBaseUrl.isBlank()) "Backend URL not configured • Tap to inspect"
                            else "Backend URL saved • Tap to run live diagnostics",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    CircularArrowButton(CyanBlue)
                }
            }
        }

        // 4. Recent Builds & Activity
        item {
            NeonGlowCard(
                glowColor = NeonOrange,
                onClick = { onNavigate("build_history") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.History, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Recent Builds & Activity", style = MaterialTheme.typography.titleMedium)
                        val latest = builds.firstOrNull()
                        Text(
                            latest?.let { "${it.projectName} • ${it.buildType} • ${it.status}" }
                                ?: "No recent builds yet. Start by importing a project.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF1D2230),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text("View All →", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun AndroidMascotHero(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(
            brush = Brush.radialGradient(listOf(NeonOrange.copy(alpha = 0.45f), Color.Transparent)),
            radius = w * 0.55f,
            center = Offset(w * 0.5f, h * 0.52f)
        )
        val headColor = Brush.verticalGradient(listOf(Color(0xFFA4E01A), Color(0xFF4D8800)))
        drawArc(brush = headColor, startAngle = 180f, sweepAngle = 180f, useCenter = true, topLeft = Offset(w * 0.24f, h * 0.14f), size = Size(w * 0.52f, h * 0.42f))
        drawLine(Color(0xFFA4E01A), Offset(w * 0.36f, h * 0.18f), Offset(w * 0.30f, h * 0.08f), strokeWidth = 4f, cap = StrokeCap.Round)
        drawLine(Color(0xFFA4E01A), Offset(w * 0.64f, h * 0.18f), Offset(w * 0.70f, h * 0.08f), strokeWidth = 4f, cap = StrokeCap.Round)
        drawCircle(Color(0xFFFFF5D6), radius = 4.5f, center = Offset(w * 0.40f, h * 0.27f))
        drawCircle(Color(0xFFFFF5D6), radius = 4.5f, center = Offset(w * 0.60f, h * 0.27f))
        drawRoundRect(brush = headColor, topLeft = Offset(w * 0.24f, h * 0.38f), size = Size(w * 0.52f, h * 0.44f), cornerRadius = CornerRadius(18f, 18f))
        drawOval(color = NeonOrange.copy(alpha = 0.85f), topLeft = Offset(w * 0.06f, h * 0.44f), size = Size(w * 0.88f, h * 0.26f), style = Stroke(width = 3.5f))
        drawOval(color = NeonOrangeGlow.copy(alpha = 0.55f), topLeft = Offset(w * 0.12f, h * 0.56f), size = Size(w * 0.76f, h * 0.22f), style = Stroke(width = 2.5f))
    }
}

@Composable
private fun StatCard(label: String, value: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    NeonGlowCard(glowColor = color, onClick = onClick, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(label, fontSize = 10.sp, color = TextSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FeatureTile(title: String, subtitle: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    NeonGlowCard(glowColor = color, onClick = onClick, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1)
                Text(subtitle, fontSize = 10.sp, color = TextSecondary, maxLines = 2, lineHeight = 13.sp)
            }
            Spacer(Modifier.width(6.dp))
            CircularArrowButton(color)
        }
    }
}
