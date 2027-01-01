package com.elysium.vanguard.xr.core

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Local-only persistence for ALL Vanguard XR preferences, optical profiles, player settings,
 * and SAF URI library. Original video files are NEVER copied or modified.
 */
class XrPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun loadActiveProfile(): XrOpticalProfile {
        val raw = prefs.getString(KEY_ACTIVE_PROFILE, null) ?: return XrOpticalProfile.SAFE_SHINECON
        return runCatching { json.decodeFromString<XrOpticalProfile>(raw) }
            .getOrDefault(XrOpticalProfile.SAFE_SHINECON)
    }

    fun saveActiveProfile(profile: XrOpticalProfile) {
        prefs.edit().putString(KEY_ACTIVE_PROFILE, json.encodeToString(profile)).apply()
    }

    fun loadCustomProfiles(): List<XrOpticalProfile> {
        val raw = prefs.getString(KEY_CUSTOM_PROFILES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<XrOpticalProfile>>(raw) }.getOrDefault(emptyList())
    }

    fun saveCustomProfile(profile: XrOpticalProfile) {
        val updated = (loadCustomProfiles().filterNot { it.id == profile.id } + profile)
            .takeLast(MAX_CUSTOM_PROFILES)
        prefs.edit().putString(KEY_CUSTOM_PROFILES, json.encodeToString(updated)).apply()
    }

    fun loadLibrary(): List<XrMediaItem> {
        val raw = prefs.getString(KEY_LIBRARY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<XrMediaItem>>(raw) }.getOrDefault(emptyList())
    }

    fun upsertLibraryItem(item: XrMediaItem) {
        val updated = (listOf(item) + loadLibrary().filterNot { it.uriString == item.uriString })
            .take(MAX_LIBRARY_ITEMS)
        prefs.edit().putString(KEY_LIBRARY, json.encodeToString(updated)).apply()
    }

    fun removeLibraryItem(uriString: String) {
        val updated = loadLibrary().filterNot { it.uriString == uriString }
        prefs.edit().putString(KEY_LIBRARY, json.encodeToString(updated)).apply()
        if (loadLastMediaUri() == uriString) {
            saveLastMediaUri(null)
        }
    }

    fun loadLastMediaUri(): String? = prefs.getString(KEY_LAST_MEDIA_URI, null)

    fun saveLastMediaUri(uriString: String?) {
        if (uriString.isNullOrBlank()) {
            prefs.edit().remove(KEY_LAST_MEDIA_URI).apply()
        } else {
            prefs.edit().putString(KEY_LAST_MEDIA_URI, uriString).apply()
        }
    }

    fun loadPerformanceProfile(): XrPerformanceProfile = loadEnum(KEY_PERF_PROFILE, XrPerformanceProfile.BALANCED)
    fun savePerformanceProfile(profile: XrPerformanceProfile) = saveEnum(KEY_PERF_PROFILE, profile)

    fun loadLastLayout(): XrInputStereoLayout = loadEnum(KEY_LAST_LAYOUT, XrInputStereoLayout.MONO_2D)
    fun saveLastLayout(layout: XrInputStereoLayout) = saveEnum(KEY_LAST_LAYOUT, layout)

    fun loadLastOutputMode(): XrOutputMode = loadEnum(KEY_LAST_OUTPUT_MODE, XrOutputMode.SBS_DUAL_EYE)
    fun saveLastOutputMode(mode: XrOutputMode) = saveEnum(KEY_LAST_OUTPUT_MODE, mode)

    fun loadLastAspect(): XrCinemaAspectMode = loadEnum(KEY_LAST_ASPECT, XrCinemaAspectMode.FIT)
    fun saveLastAspect(mode: XrCinemaAspectMode) = saveEnum(KEY_LAST_ASPECT, mode)

    fun loadLastEnvironment(): XrCinemaEnvironment = loadEnum(KEY_LAST_ENV, XrCinemaEnvironment.DEEP_SPACE)
    fun saveLastEnvironment(env: XrCinemaEnvironment) = saveEnum(KEY_LAST_ENV, env)

    fun loadLastScreenSize(): XrCinemaScreenSize = loadEnum(KEY_LAST_SCREEN_SIZE, XrCinemaScreenSize.GIANT_300)
    fun saveLastScreenSize(size: XrCinemaScreenSize) = saveEnum(KEY_LAST_SCREEN_SIZE, size)

    fun loadVirtualDistanceMeters(): Float =
        prefs.getFloat(KEY_VIRTUAL_DISTANCE_M, XrCinemaScreenSize.GIANT_300.defaultDistanceMeters)
            .coerceIn(3.5f, 12.0f)

    fun saveVirtualDistanceMeters(meters: Float) {
        prefs.edit().putFloat(KEY_VIRTUAL_DISTANCE_M, meters.coerceIn(3.5f, 12.0f)).apply()
    }

    fun loadHeadTracking3Dof(): Boolean = prefs.getBoolean(KEY_HEAD_TRACKING, false)
    fun saveHeadTracking3Dof(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HEAD_TRACKING, enabled).apply()
    }

    fun loadPlaybackSpeed(): Float = prefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
    fun savePlaybackSpeed(speed: Float) {
        prefs.edit().putFloat(KEY_PLAYBACK_SPEED, speed.coerceIn(0.5f, 2.0f)).apply()
    }

    fun loadDepthPreset(): XrDepthPreset = loadEnum(KEY_DEPTH_PRESET, XrDepthPreset.EQUILIBRADO)
    fun saveDepthPreset(preset: XrDepthPreset) = saveEnum(KEY_DEPTH_PRESET, preset)

    fun loadYtVrConfig(): XrYtVrConfig {
        val raw = prefs.getString(KEY_YTVR_CONFIG, null) ?: return XrYtVrConfig()
        return runCatching { json.decodeFromString<XrYtVrConfig>(raw) }.getOrDefault(XrYtVrConfig())
    }

    fun saveYtVrConfig(config: XrYtVrConfig) {
        prefs.edit().putString(KEY_YTVR_CONFIG, json.encodeToString(config)).apply()
    }

    fun loadImaxConfig(): XrImaxConfig {
        val raw = prefs.getString(KEY_IMAX_CONFIG, null) ?: return XrImaxConfig()
        return runCatching { json.decodeFromString<XrImaxConfig>(raw) }.getOrDefault(XrImaxConfig())
    }

    fun saveImaxConfig(config: XrImaxConfig) {
        prefs.edit().putString(KEY_IMAX_CONFIG, json.encodeToString(config)).apply()
    }

    fun loadGiantScreenConfig(): XrGiantScreenConfig {
        val raw = prefs.getString(KEY_GIANT_SCREEN_CONFIG, null) ?: return XrGiantScreenConfig()
        return runCatching { json.decodeFromString<XrGiantScreenConfig>(raw) }.getOrDefault(XrGiantScreenConfig())
    }

    fun saveGiantScreenConfig(config: XrGiantScreenConfig) {
        prefs.edit().putString(KEY_GIANT_SCREEN_CONFIG, json.encodeToString(config)).apply()
    }

    private inline fun <reified T : Enum<T>> loadEnum(key: String, default: T): T {
        val raw = prefs.getString(key, null) ?: return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }

    private fun <T : Enum<T>> saveEnum(key: String, value: T) {
        prefs.edit().putString(key, value.name).apply()
    }

    companion object {
        private const val PREFS_NAME = "vanguard_xr_prefs"
        private const val KEY_ACTIVE_PROFILE = "active_optical_profile_json"
        private const val KEY_CUSTOM_PROFILES = "custom_optical_profiles_json"
        private const val KEY_LIBRARY = "local_media_library_json"
        private const val KEY_LAST_MEDIA_URI = "last_media_uri"
        private const val KEY_PERF_PROFILE = "performance_profile"
        private const val KEY_LAST_LAYOUT = "last_input_layout"
        private const val KEY_LAST_OUTPUT_MODE = "last_output_mode"
        private const val KEY_LAST_ASPECT = "last_aspect_mode"
        private const val KEY_LAST_ENV = "last_cinema_environment"
        private const val KEY_LAST_SCREEN_SIZE = "last_cinema_screen_size"
        private const val KEY_VIRTUAL_DISTANCE_M = "last_virtual_distance_meters"
        private const val KEY_HEAD_TRACKING = "last_head_tracking_3dof"
        private const val KEY_PLAYBACK_SPEED = "last_playback_speed"
        private const val KEY_DEPTH_PRESET = "last_depth_preset"
        private const val KEY_YTVR_CONFIG = "yt_vr_config_json"
        private const val KEY_IMAX_CONFIG = "imax_config_json"
        private const val KEY_GIANT_SCREEN_CONFIG = "giant_screen_config_json"
        private const val MAX_CUSTOM_PROFILES = 12
        private const val MAX_LIBRARY_ITEMS = 40
    }
}
