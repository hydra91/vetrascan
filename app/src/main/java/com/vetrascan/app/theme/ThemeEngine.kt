package com.vetrascan.app.theme

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.themeDataStore by preferencesDataStore(name = "vetrascan_prefs")

enum class AppThemeType(val displayName: String, val tagline: String) {
    LIQUID_GLASS("Liquid Glass", "Efek kaca bening terang ala iOS"),
    DARK_GLASS("iOS Dark Glass", "Kaca gelap transparan elegan & nyaman di mata"),
    PURE_AMOLED("Pure AMOLED", "Hitam pekat & hemat baterai OLED"),
    CYBER_NEON("Cyber Neon", "Gelap futuristik dengan aksen neon"),
    NOTHING_MATRIX("Nothing Minimal", "Monokrom bersih dengan aksen merah ikonik"),
    TACTILE_LIGHT("Tactile Light", "Terang bersih & efek kertas halus")
}

enum class DocViewMode(val label: String, val desc: String) {
    DETAILS("Detail", "Kartu lengkap dengan tanggal & ukuran"),
    COMPACT("Ringkas", "Daftar tipis padat, muat banyak file"),
    GRID_2("Grid 2 Kolom", "Pratinjau halaman 1 besar (2 kolom)"),
    GRID_3("Grid 3 Kolom", "Pratinjau mini super hemat ruang (3 kolom)")
}

enum class DocSortMode(val label: String) {
    NEWEST("Terbaru"),
    NAME_ASC("Nama A–Z"),
    SIZE_DESC("Ukuran Terbesar")
}

object ThemePreference {
    private val THEME_KEY = stringPreferencesKey("selected_theme")
    private val WALLPAPER_KEY = stringPreferencesKey("custom_wallpaper_path")
    private val APP_LOCK_KEY = booleanPreferencesKey("app_lock_enabled")
    private val DOC_VIEW_MODE_KEY = stringPreferencesKey("doc_view_mode")
    private val MAX_REFRESH_RATE_KEY = booleanPreferencesKey("max_refresh_rate_enabled")
    private val AUTO_CHECK_UPDATE_KEY = booleanPreferencesKey("auto_check_update_enabled")
    private val DEFAULT_COMPRESS_QUALITY_KEY = intPreferencesKey("default_compress_quality")
    private val DEFAULT_SCAN_PREFIX_KEY = stringPreferencesKey("default_scan_prefix")

    fun getTheme(context: Context): Flow<AppThemeType> =
        context.themeDataStore.data.map { prefs ->
            val saved = prefs[THEME_KEY]
            AppThemeType.entries.find { it.name == saved } ?: AppThemeType.LIQUID_GLASS
        }

    suspend fun saveTheme(context: Context, theme: AppThemeType) {
        context.themeDataStore.edit { prefs ->
            prefs[THEME_KEY] = theme.name
        }
    }

    fun getWallpaperPath(context: Context): Flow<String?> =
        context.themeDataStore.data.map { prefs ->
            prefs[WALLPAPER_KEY]?.takeIf { it.isNotBlank() }
        }

    suspend fun saveWallpaperPath(context: Context, path: String?) {
        context.themeDataStore.edit { prefs ->
            if (path.isNullOrBlank()) {
                prefs.remove(WALLPAPER_KEY)
            } else {
                prefs[WALLPAPER_KEY] = path
            }
        }
    }

    fun isAppLockEnabled(context: Context): Flow<Boolean> =
        context.themeDataStore.data.map { prefs ->
            prefs[APP_LOCK_KEY] ?: false
        }

    suspend fun setAppLockEnabled(context: Context, enabled: Boolean) {
        context.themeDataStore.edit { prefs ->
            prefs[APP_LOCK_KEY] = enabled
        }
    }

    fun getDocViewMode(context: Context): Flow<DocViewMode> =
        context.themeDataStore.data.map { prefs ->
            val saved = prefs[DOC_VIEW_MODE_KEY]
            DocViewMode.entries.find { it.name == saved } ?: DocViewMode.DETAILS
        }

    suspend fun saveDocViewMode(context: Context, mode: DocViewMode) {
        context.themeDataStore.edit { prefs ->
            prefs[DOC_VIEW_MODE_KEY] = mode.name
        }
    }

    fun isMaxRefreshRateEnabled(context: Context): Flow<Boolean> =
        context.themeDataStore.data.map { prefs ->
            prefs[MAX_REFRESH_RATE_KEY] ?: true
        }

    suspend fun setMaxRefreshRateEnabled(context: Context, enabled: Boolean) {
        context.themeDataStore.edit { prefs ->
            prefs[MAX_REFRESH_RATE_KEY] = enabled
        }
    }

    fun isAutoCheckUpdateEnabled(context: Context): Flow<Boolean> =
        context.themeDataStore.data.map { prefs ->
            prefs[AUTO_CHECK_UPDATE_KEY] ?: true
        }

    suspend fun setAutoCheckUpdateEnabled(context: Context, enabled: Boolean) {
        context.themeDataStore.edit { prefs ->
            prefs[AUTO_CHECK_UPDATE_KEY] = enabled
        }
    }

    fun getDefaultCompressQuality(context: Context): Flow<Int> =
        context.themeDataStore.data.map { prefs ->
            (prefs[DEFAULT_COMPRESS_QUALITY_KEY] ?: 60).coerceIn(10, 95)
        }

    suspend fun saveDefaultCompressQuality(context: Context, qualityPercent: Int) {
        context.themeDataStore.edit { prefs ->
            prefs[DEFAULT_COMPRESS_QUALITY_KEY] = qualityPercent.coerceIn(10, 95)
        }
    }

    fun getDefaultScanPrefix(context: Context): Flow<String> =
        context.themeDataStore.data.map { prefs ->
            prefs[DEFAULT_SCAN_PREFIX_KEY]?.trim()?.ifBlank { "VetraScan" } ?: "VetraScan"
        }

    suspend fun saveDefaultScanPrefix(context: Context, prefix: String) {
        val cleaned = prefix.trim()
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .take(24)
            .ifBlank { "VetraScan" }
        context.themeDataStore.edit { prefs ->
            prefs[DEFAULT_SCAN_PREFIX_KEY] = cleaned
        }
    }
}

@Immutable
data class VetraColors(
    val themeType: AppThemeType,
    val isDark: Boolean,
    val useRealGlassBlur: Boolean,
    val bgPrimary: Color,
    val bgMeshOne: Color,
    val bgMeshTwo: Color,
    val bgMeshThree: Color,
    val surfaceCard: Color,
    val glassTint: Color,
    val borderTop: Color,
    val borderBottom: Color,
    val accent: Color,
    val accentSecondary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val cornerRadius: Dp
)

private fun rawColorsFor(type: AppThemeType): VetraColors = when (type) {
    AppThemeType.LIQUID_GLASS -> VetraColors(
        themeType = type,
        isDark = false,
        useRealGlassBlur = true,
        bgPrimary = Color(0xFFEAF2FF),
        bgMeshOne = Color(0xFF8CC5FF),
        bgMeshTwo = Color(0xFFD2B4FF),
        bgMeshThree = Color(0xFF9EE6E2),
        surfaceCard = Color(0xAAFFFFFF),
        glassTint = Color(0x78FFFFFF),
        borderTop = Color(0xECFFFFFF),
        borderBottom = Color(0x52FFFFFF),
        accent = Color(0xFF007AFF),
        accentSecondary = Color(0xFF5856D6),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        cornerRadius = 24.dp
    )
    AppThemeType.DARK_GLASS -> VetraColors(
        themeType = type,
        isDark = true,
        useRealGlassBlur = true,
        bgPrimary = Color(0xFF0B1020),
        bgMeshOne = Color(0xFF1E3A8A).copy(alpha = 0.55f),
        bgMeshTwo = Color(0xFF581C87).copy(alpha = 0.45f),
        bgMeshThree = Color(0xFF0F766E).copy(alpha = 0.40f),
        surfaceCard = Color(0x661E293B),
        glassTint = Color(0x7A0F172A),
        borderTop = Color(0x55FFFFFF),
        borderBottom = Color(0x14FFFFFF),
        accent = Color(0xFF38BDF8),
        accentSecondary = Color(0xFF818CF8),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFFCBD5E1),
        cornerRadius = 24.dp
    )
    AppThemeType.PURE_AMOLED -> VetraColors(
        themeType = type,
        isDark = true,
        useRealGlassBlur = false,
        bgPrimary = Color(0xFF000000),
        bgMeshOne = Color(0xFF000000),
        bgMeshTwo = Color(0xFF000000),
        bgMeshThree = Color(0xFF000000),
        surfaceCard = Color(0xFF121214),
        glassTint = Color(0xE8101012),
        borderTop = Color(0xFF2B2B30),
        borderBottom = Color(0xFF18181B),
        accent = Color(0xFF3B82F6),
        accentSecondary = Color(0xFF60A5FA),
        textPrimary = Color(0xFFFAFAFA),
        textSecondary = Color(0xFFA1A1AA),
        cornerRadius = 18.dp
    )
    AppThemeType.CYBER_NEON -> VetraColors(
        themeType = type,
        isDark = true,
        useRealGlassBlur = true,
        bgPrimary = Color(0xFF060914),
        bgMeshOne = Color(0xFF00F0FF).copy(alpha = 0.25f),
        bgMeshTwo = Color(0xFFFF00A8).copy(alpha = 0.22f),
        bgMeshThree = Color(0xFF4C1D95).copy(alpha = 0.30f),
        surfaceCard = Color(0xB80F172A),
        glassTint = Color(0x880B1120),
        borderTop = Color(0x9900F0FF),
        borderBottom = Color(0x55FF00A8),
        accent = Color(0xFF00F0FF),
        accentSecondary = Color(0xFFFF2A85),
        textPrimary = Color(0xFFF1F5F9),
        textSecondary = Color(0xFF94A3B8),
        cornerRadius = 16.dp
    )
    AppThemeType.NOTHING_MATRIX -> VetraColors(
        themeType = type,
        isDark = true,
        useRealGlassBlur = false,
        bgPrimary = Color(0xFF0D0D0F),
        bgMeshOne = Color(0xFF0D0D0F),
        bgMeshTwo = Color(0xFF0D0D0F),
        bgMeshThree = Color(0xFF0D0D0F),
        surfaceCard = Color(0xFF18181B),
        glassTint = Color(0xF0141417),
        borderTop = Color(0xFF3F3F46),
        borderBottom = Color(0xFF27272A),
        accent = Color(0xFFD71921),
        accentSecondary = Color(0xFFFF4D54),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFA1A1AA),
        cornerRadius = 14.dp
    )
    AppThemeType.TACTILE_LIGHT -> VetraColors(
        themeType = type,
        isDark = false,
        useRealGlassBlur = false,
        bgPrimary = Color(0xFFF3F5F9),
        bgMeshOne = Color(0xFFF3F5F9),
        bgMeshTwo = Color(0xFFE8EEF7),
        bgMeshThree = Color(0xFFF3F5F9),
        surfaceCard = Color(0xFFFFFFFF),
        glassTint = Color(0xF2FFFFFF),
        borderTop = Color(0xFFFFFFFF),
        borderBottom = Color(0xFFDDE3EE),
        accent = Color(0xFF2563EB),
        accentSecondary = Color(0xFF0EA5E9),
        textPrimary = Color(0xFF111827),
        textSecondary = Color(0xFF6B7280),
        cornerRadius = 20.dp
    )
}

val LocalVetraColors = staticCompositionLocalOf { rawColorsFor(AppThemeType.LIQUID_GLASS) }

@Composable
fun VetraScanTheme(
    themeType: AppThemeType,
    content: @Composable () -> Unit
) {
    val target = rawColorsFor(themeType)
    val animSpec = tween<Color>(durationMillis = 320)

    val animatedColors = target.copy(
        bgPrimary = animateColorAsState(target.bgPrimary, animSpec, label = "bg").value,
        surfaceCard = animateColorAsState(target.surfaceCard, animSpec, label = "card").value,
        glassTint = animateColorAsState(target.glassTint, animSpec, label = "glass").value,
        accent = animateColorAsState(target.accent, animSpec, label = "accent").value,
        textPrimary = animateColorAsState(target.textPrimary, animSpec, label = "txt1").value,
        textSecondary = animateColorAsState(target.textSecondary, animSpec, label = "txt2").value
    )

    val m3Scheme = if (animatedColors.isDark) {
        darkColorScheme(
            primary = animatedColors.accent,
            background = animatedColors.bgPrimary,
            surface = animatedColors.surfaceCard,
            onBackground = animatedColors.textPrimary,
            onSurface = animatedColors.textPrimary
        )
    } else {
        lightColorScheme(
            primary = animatedColors.accent,
            background = animatedColors.bgPrimary,
            surface = animatedColors.surfaceCard,
            onBackground = animatedColors.textPrimary,
            onSurface = animatedColors.textPrimary
        )
    }

    CompositionLocalProvider(LocalVetraColors provides animatedColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content
        )
    }
}
