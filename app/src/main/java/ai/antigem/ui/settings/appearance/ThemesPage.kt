// Preview cards adapted from Mangi-11/Eta 0fbbd4b, AppearanceSettingsScreen.kt (GPL-3.0).
package ai.antigem.ui.settings.appearance

import ai.antigem.i18n.L
import ai.antigem.theme.AppTheme
import ai.antigem.theme.BuiltInThemes
import ai.antigem.theme.ThemeManager
import ai.antigem.theme.baseScheme
import ai.antigem.theme.isAppInDarkTheme
import ai.antigem.ui.settings.SettingsSection
import ai.antigem.ui.settings.ThemeGallery
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.home.landscape
import ai.antigem.ui.settings.search.SearchableSetting
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun modeSummary(mode: String): String {
    val resolved = if (isAppInDarkTheme()) L.settings.themeQuick.dark else L.settings.themeQuick.light
    return if (mode.equals("SYSTEM", ignoreCase = true)) L.settings.eta.follows(resolved) else resolved
}

@Composable
internal fun ThemesPage(mode: String, select: (String) -> Unit) {
    val dark = isAppInDarkTheme()
    SettingsForm {
        part("mode", "choice", "settings.dialog.colorTheme") {
            SettingsCardRow {
            Row(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(false, true).forEach { night ->
                    val scheme = baseScheme(ThemeManager.appearance, night, false).material
                    val selected = dark == night && !mode.equals("SYSTEM", ignoreCase = true)
                    val highlight by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        tween(180), label = "modeBorder")
                    val shape = RoundedCornerShape(26.dp)
                    Column(Modifier.weight(1f).clip(shape).settingsFocusRing()
                        .selectable(selected, role = Role.RadioButton) { select(if (night) "DARK" else "LIGHT") }
                        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        BoxWithConstraints(Modifier.fillMaxWidth().border(3.dp, highlight, shape).padding(6.dp)) {
                            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
                            Box(Modifier.fillMaxWidth().height((maxWidth * .62f).coerceIn(76.dp, 128.dp))
                                .clip(RoundedCornerShape(20.dp)).landscape(scheme.surface, scheme.primary, night, widthPx))
                        }
                        Text(if (night) L.settings.themeQuick.dark else L.settings.themeQuick.light,
                            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
                SettingsRule()
                SearchableSetting(SettingsSection.THEMES, L.settings.dialog.colorTheme,
                    keywords = "dark light night mode system", jarvis = "theme_mode") {
                    SettingsChoice(L.settings.dialog.colorTheme, mode.uppercase(), listOf(
                        "SYSTEM" to L.settings.eta.system, "LIGHT" to L.settings.themeQuick.light,
                        "DARK" to L.settings.themeQuick.dark
                    ), select)
                }
                val c = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                    .background(c.surface, RoundedCornerShape(14.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(modeSummary(mode), Modifier.weight(1f), color = c.onSurface, style = MaterialTheme.typography.bodyMedium)
                    listOf(c.primary, c.primaryContainer, c.secondaryContainer, c.onSurface).forEach {
                        Spacer(Modifier.size(20.dp).background(it, CircleShape))
                    }
                }
            }
        }
        part("monet", "palette", "settings.eta.monet", "settings.eta.palette", "settings.eta.accent", "settings.eta.black") {
            ThemeGallery(settingsCardColor())
        }
        // fork (lyla360/antigem): built-in theme picker restored — upstream v3 kept only the Monet
        // controls above and dropped the grids, although the 44 built-in themes still ship in
        // BuiltInThemes (wallpapers/defaults). Picking one stores its id per side in EtaAppearance;
        // GeminiTheme then publishes it instead of the Eta scheme on that side. Monet above still
        // drives the other side.
        val builtInsLight = BuiltInThemes.all.filter { !it.dark }
        part("builtin_light", "themes", "settings.themeGallery.lightTheme") {
            Column {
                Text(
                    L.settings.themeGallery.lightTheme, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                Text(
                    L.settings.themeGallery.usedInLightModeAndBy, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
        }
        // Each grid row is its own lazy part, so switching a theme only recomposes
        // the visible rows instead of all 44 preview cards at once.
        builtInsLight.chunked(2).forEachIndexed { index, row ->
            part("builtin_light_$index", "themes") {
                ThemeRowFork(row, ThemeManager.lightId) { t ->
                    ThemeManager.update(ThemeManager.appearance.copy(lightThemeId = t.id))
                    if (ThemeManager.mode() != "SYSTEM") ThemeManager.setMode("LIGHT")
                }
            }
        }
        val builtInsDark = BuiltInThemes.all.filter { it.dark }
        part("builtin_dark", "themes", "settings.themeGallery.darkTheme") {
            Column {
                Text(
                    L.settings.themeGallery.darkTheme, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                Text(
                    L.settings.themeGallery.usedInDarkModeAndBy, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
        }
        builtInsDark.chunked(2).forEachIndexed { index, row ->
            part("builtin_dark_$index", "themes") {
                ThemeRowFork(row, ThemeManager.darkId) { t ->
                    ThemeManager.update(ThemeManager.appearance.copy(darkThemeId = t.id))
                    if (ThemeManager.mode() != "SYSTEM") ThemeManager.setMode("DARK")
                }
            }
        }
        part("builtin_dark_note", "themes") {
            Column {
                Text(
                    L.settings.themeGallery.makeYourOwnAddTheTheme,
                    fontSize = 11.5.sp, lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
    }
}

// fork: one 2-column row of built-in theme preview cards (adapted from the v2 ThemeGallery
// grid). Rows are separate SettingsForm parts so the lazy list only composes visible rows.
@Composable
private fun ThemeRowFork(row: List<AppTheme>, selectedId: String, onPick: (AppTheme) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        row.forEach { t ->
            BuiltInThemeCard(t, t.id == selectedId, Modifier.weight(1f)) { onPick(t) }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun BuiltInThemeCard(t: AppTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = remember(t) { ThemeManager.resolvedColors(t).mapValues { Color(it.value.toInt()) } }
    fun col(k: String, d: Color = Color.Gray) = c[k] ?: d
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(14.dp)
    val cardBg = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(
        modifier
            .clip(shape)
            .background(cardBg)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), shape
            )
            .clickable { onClick() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp))
                .background(col("background")).padding(7.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(0.72f).clip(RoundedCornerShape(8.dp))
                    .background(col("card", col("surface"))).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(Modifier.fillMaxWidth(0.8f).height(5.dp).clip(RoundedCornerShape(50)).background(col("on_background")))
                Box(Modifier.fillMaxWidth(0.55f).height(5.dp).clip(RoundedCornerShape(50)).background(col("primary")))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                t.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, modifier = Modifier.weight(1f)
            )
            if (BuiltInThemes.recommendedRank(t) != null) Text("★", color = accent, fontSize = 13.sp)
        }
        if (t.about.isNotBlank()) {
            Text(
                t.about, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), maxLines = 2
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("primary", "secondary", "tertiary", "success", "warning", "danger").forEach { k ->
                Spacer(Modifier.size(10.dp).clip(CircleShape).background(col(k)))
            }
        }
    }
}
