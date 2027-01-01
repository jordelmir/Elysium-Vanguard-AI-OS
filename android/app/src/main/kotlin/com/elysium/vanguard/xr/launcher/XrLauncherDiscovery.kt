package com.elysium.vanguard.xr.launcher

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.elysium.vanguard.xr.core.XrStereoClassification
import com.elysium.vanguard.xr.gaming.XrGameCatalog
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Play-Store-compliant discovery engine for Vanguard XR Launcher.
 * Reuses XrGameCatalog.VERIFIED_PACKAGES as the built-in Ruta A adapter registry (zero duplication).
 * Discovers ALL launchable APKs via <queries> MAIN/LAUNCHER intent (no QUERY_ALL_PACKAGES).
 */
object XrLauncherDiscovery {

    /** Map the 14 existing VR/3D/SBS catalog entries into strict XrAdapterProfile contracts. */
    fun builtInAdapterProfiles(): List<XrAdapterProfile> =
        XrGameCatalog.VERIFIED_PACKAGES.map { entry ->
            val cap = when (entry.stereoClassification) {
                XrStereoClassification.DEPTH_REPROJECTION_2_5D -> StereoCapability.DEPTH_BUFFER_25D
                XrStereoClassification.DUPLICATED_MONO_SBS -> StereoCapability.FLAT_SBS
                XrStereoClassification.SYNTHETIC_DEPTH_VIDEO -> StereoCapability.ESTIMATED_DEPTH_25D
                XrStereoClassification.EXPERIMENTAL_BRINGUP -> StereoCapability.FLAT_SBS
                XrStereoClassification.UNVERIFIED_EXTERNAL -> StereoCapability.MONO
            }
            val strategy = when (entry.stereoClassification) {
                XrStereoClassification.DEPTH_REPROJECTION_2_5D,
                XrStereoClassification.DUPLICATED_MONO_SBS,
                XrStereoClassification.EXPERIMENTAL_BRINGUP,
                -> XrAdapterStrategy.IN_PROCESS_ADAPTER
                XrStereoClassification.SYNTHETIC_DEPTH_VIDEO -> XrAdapterStrategy.IN_PROCESS_ADAPTER
                XrStereoClassification.UNVERIFIED_EXTERNAL -> XrAdapterStrategy.STANDARD_LAUNCH
            }
            XrAdapterProfile(
                adapterId = entry.id,
                packageName = entry.packageName,
                capability = cap,
                strategy = strategy,
                renderer = entry.rendererHint,
                sourceRevision = entry.releaseTagRef,
                verified = entry.stereoClassification == XrStereoClassification.DEPTH_REPROJECTION_2_5D,
                notes = entry.honestNotes,
            )
        }

    fun discoverAllApps(
        context: Context,
        sessionStore: XrLauncherSessionStore,
    ): List<XrDiscoveredApp> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        val profiles = builtInAdapterProfiles()
        val verifiedMap = XrGameCatalog.VERIFIED_PACKAGES.associateBy { it.packageName }
        val favorites = sessionStore.loadFavorites()
        val sessions = sessionStore.loadLastSessions()

        val resultByPkg = linkedMapOf<String, XrDiscoveredApp>()

        // 1) Always include all 14 verified VR/3D/SBS catalog entries (installed or not).
        XrGameCatalog.VERIFIED_PACKAGES.forEach { entry ->
            val info = getPackageInfoWithCert(pm, entry.packageName)
            val supportInfo = entry.supportPackageName?.let { getPackageInfoSafe(pm, it) }
            val launchIntent = pm.getLaunchIntentForPackage(entry.packageName)
            val fp = if (info != null) {
                buildFingerprint(info)
            } else {
                AppFingerprint(packageName = entry.packageName)
            }
            val resolved = XrCapabilityResolver.resolve(fp, profiles, deviceModel)
            val apkSize = info?.applicationInfo?.sourceDir
                ?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L

            resultByPkg[entry.packageName] = XrDiscoveredApp(
                packageName = entry.packageName,
                title = entry.title,
                fingerprint = fp,
                isVerifiedCatalogEntry = true,
                isOriginalInstalled = info != null,
                isAdaptedVariantInstalled = info != null && resolved.isAdaptedVariantInstalled,
                resolvedCapability = resolved.capability,
                resolvedStrategy = resolved.strategy,
                adapterProfile = resolved.matchedProfile,
                fingerprintMatchWarning = resolved.warning,
                rendererHint = entry.rendererHint,
                honestNotes = entry.honestNotes,
                apkSizeBytes = apkSize,
                canLaunch = launchIntent != null,
                supportPackageName = entry.supportPackageName,
                supportInstalled = entry.supportPackageName?.let { supportInfo != null },
                isFavorite = entry.packageName in favorites,
                lastSession = sessions[entry.packageName],
            )
        }

        // 2) Discover all other installed launchable apps via Play-Store-safe <queries> intent.
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        }.getOrDefault(emptyList())

        resolveInfos
            .asSequence()
            .mapNotNull { it.activityInfo?.packageName?.let { pkg -> pkg to it } }
            .distinctBy { it.first }
            .filter { (pkg, _) -> pkg != selfPkg && pkg !in verifiedMap }
            .forEach { (pkg, ri) ->
                val info = getPackageInfoWithCert(pm, pkg) ?: return@forEach
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                val fp = buildFingerprint(info)
                val resolved = XrCapabilityResolver.resolve(fp, profiles, deviceModel)
                val apkSize = info.applicationInfo?.sourceDir
                    ?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L

                resultByPkg[pkg] = XrDiscoveredApp(
                    packageName = pkg,
                    title = label,
                    fingerprint = fp,
                    isVerifiedCatalogEntry = false,
                    isOriginalInstalled = true,
                    isAdaptedVariantInstalled = false,
                    resolvedCapability = resolved.capability,
                    resolvedStrategy = resolved.strategy,
                    adapterProfile = resolved.matchedProfile,
                    fingerprintMatchWarning = resolved.warning,
                    rendererHint = "APK externa sin adaptador XR verificado",
                    honestNotes = "Sin perfil Ruta A registrado. Se abre de forma estándar; la captura MediaProjection (Ruta B) sigue siendo experimental.",
                    apkSizeBytes = apkSize,
                    canLaunch = pm.getLaunchIntentForPackage(pkg) != null,
                    isFavorite = pkg in favorites,
                    lastSession = sessions[pkg],
                )
            }

        return resultByPkg.values.sortedWith(
            compareByDescending<XrDiscoveredApp> { it.isFavorite }
                .thenByDescending { it.isVerifiedCatalogEntry }
                .thenByDescending { it.isOriginalInstalled }
                .thenBy { it.title.lowercase() }
        )
    }

    /** Honest ROLE_HOME check (Android 10+). Never forces or hijacks the user's launcher. */
    fun isDefaultHomeRoleHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java) ?: return false
            return rm.isRoleHeld(RoleManager.ROLE_HOME)
        }
        return false
    }

    private fun buildFingerprint(info: PackageInfo): AppFingerprint {
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION") info.versionCode.toLong()
        }
        val certSha = extractCertSha256(info)
        val abis = extractSupportedAbis(info)
        return AppFingerprint(
            packageName = info.packageName,
            versionCode = versionCode,
            versionName = info.versionName,
            signingCertificateSha256 = certSha,
            supportedAbis = abis,
        )
    }

    private fun extractCertSha256(info: PackageInfo): String = runCatching {
        val sigBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            val sig = signingInfo?.apkContentsSigners?.firstOrNull()
                ?: signingInfo?.signingCertificateHistory?.firstOrNull()
            sig?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        }
        if (sigBytes == null) return@runCatching ""
        val digest = MessageDigest.getInstance("SHA-256").digest(sigBytes)
        digest.joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun extractSupportedAbis(info: PackageInfo): Set<String> {
        val out = linkedSetOf<String>()
        val nativeDir = info.applicationInfo?.nativeLibraryDir
        if (!nativeDir.isNullOrBlank()) {
            val name = File(nativeDir).name
            when (name) {
                "arm64" -> out += "arm64-v8a"
                "arm" -> out += "armeabi-v7a"
                "x86_64" -> out += "x86_64"
                "x86" -> out += "x86"
            }
        }
        return out
    }

    private fun getPackageInfoWithCert(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, flags)
        }
    }.getOrNull()

    private fun getPackageInfoSafe(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
    }.getOrNull()
}

/** Local-only persistence for Launcher XR favorites and honest session evidence logs. */
class XrLauncherSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun loadFavorites(): Set<String> = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty()

    fun toggleFavorite(packageName: String): Set<String> {
        val next = loadFavorites().toMutableSet()
        if (!next.add(packageName)) next.remove(packageName)
        prefs.edit().putStringSet(KEY_FAVORITES, next).apply()
        return next
    }

    fun loadLastSessions(): Map<String, XrSessionRecord> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, XrSessionRecord>>(raw) }
            .getOrDefault(emptyMap())
    }

    fun recordSession(record: XrSessionRecord) {
        val next = loadLastSessions().toMutableMap()
        next[record.packageName] = record
        prefs.edit().putString(KEY_SESSIONS, json.encodeToString(next)).apply()
    }

    fun togglePhysicalVerification(app: XrDiscoveredApp, opticalProfileId: String, deviceModel: String): XrSessionRecord {
        val current = app.lastSession
        val updated = (current ?: XrSessionRecord(
            packageName = app.packageName,
            versionCode = app.fingerprint.versionCode,
            capabilityUsed = app.resolvedCapability,
            strategyUsed = app.resolvedStrategy,
            launchedAtEpochMs = System.currentTimeMillis(),
            deviceModel = deviceModel,
            opticalProfileId = opticalProfileId,
            physicallyVerifiedInHeadset = false,
        )).copy(
            physicallyVerifiedInHeadset = !(current?.physicallyVerifiedInHeadset ?: false),
            opticalProfileId = opticalProfileId,
        )
        recordSession(updated)
        return updated
    }

    companion object {
        private const val PREFS_NAME = "vanguard_xr_launcher_prefs"
        private const val KEY_FAVORITES = "launcher_favorites"
        private const val KEY_SESSIONS = "launcher_last_sessions_json"
    }
}
