package dev.sqrn.android.engine

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap

data class InstalledAppMeta(
    val packageName: String,
    val appId: String,
    val label: String,
)

/**
 * Thread-safe cache wrapping Android PackageManager for official app icons and friendly labels.
 * Safely degrades when packages are uninstalled or inaccessible.
 */
class AppInfoCache(context: Context) {
    private val appContext: Context = context.applicationContext
    private val pm: PackageManager = appContext.packageManager

    private val labelCache = ConcurrentHashMap<String, String>()
    private val canonicalToPackage = ConcurrentHashMap<String, String>()
    private val missingPackages = ConcurrentHashMap.newKeySet<String>()
    private val iconCache = LruCache<String, Bitmap>(128)

    fun isPackageInstalled(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || pkg in missingPackages) return false
        return try {
            getAppInfoCompat(pkg)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            missingPackages.add(pkg)
            false
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    /**
     * Reverse lookup from canonical SQRN appId (or hint packageName) to an installed Android package.
     */
    fun resolveInstalledPackageName(appId: String, hintPackageName: String? = null): String? {
        if (!hintPackageName.isNullOrBlank() && isPackageInstalled(hintPackageName)) {
            return hintPackageName
        }

        val normalizedId = appId.trim().lowercase()
        canonicalToPackage[normalizedId]?.let { cached ->
            if (isPackageInstalled(cached)) return cached
            canonicalToPackage.remove(normalizedId)
        }

        val candidates = CANONICAL_APP_ID_TO_PACKAGES[normalizedId].orEmpty()
        for (candidate in candidates) {
            if (isPackageInstalled(candidate)) {
                canonicalToPackage[normalizedId] = candidate
                return candidate
            }
        }

        if (normalizedId.contains('.') && isPackageInstalled(normalizedId)) {
            canonicalToPackage[normalizedId] = normalizedId
            return normalizedId
        }

        return null
    }

    fun getLabel(packageName: String): String {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return "Unknown"
        labelCache[pkg]?.let { return it }

        val resolved = try {
            val info = getAppInfoCompat(pkg)
            pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
        } catch (_: PackageManager.NameNotFoundException) {
            missingPackages.add(pkg)
            null
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }

        val finalLabel = resolved ?: prettifyIdentifier(pkg)
        labelCache[pkg] = finalLabel
        return finalLabel
    }

    fun getAppLabel(packageName: String?, fallback: String): String =
        getLabelForApp(appId = packageName ?: fallback, packageName = packageName, fallbackName = fallback)

    fun getAppIconBitmap(packageName: String?, appId: String, sizePx: Int = 72): Bitmap? =
        getIconBitmapForApp(appId = appId, packageName = packageName, sizePx = sizePx)

    fun getLabelForApp(
        appId: String,
        packageName: String? = null,
        fallbackName: String? = null,
    ): String {
        val installedPkg = resolveInstalledPackageName(appId, packageName)
        if (installedPkg != null) {
            return getLabel(installedPkg)
        }
        return fallbackName?.trim()?.takeIf { it.isNotEmpty() } ?: prettifyIdentifier(appId)
    }

    fun getIconBitmap(packageName: String, sizePx: Int = 72): Bitmap? {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || pkg in missingPackages) return null

        val clampedSize = sizePx.coerceIn(48, 96)
        val cacheKey = "$pkg:$clampedSize"
        synchronized(iconCache) {
            iconCache.get(cacheKey)?.let { cached ->
                if (!cached.isRecycled) return cached
            }
        }

        val drawable: Drawable = try {
            pm.getApplicationIcon(pkg)
        } catch (_: PackageManager.NameNotFoundException) {
            missingPackages.add(pkg)
            return null
        } catch (_: SecurityException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }

        val bitmap = try {
            renderDrawableToBitmap(drawable, clampedSize)
        } catch (_: OutOfMemoryError) {
            return null
        } catch (_: RuntimeException) {
            return null
        }

        synchronized(iconCache) {
            iconCache.put(cacheKey, bitmap)
        }
        return bitmap
    }

    fun getIconBitmapForApp(
        appId: String,
        packageName: String? = null,
        sizePx: Int = 72,
    ): Bitmap? {
        val installedPkg = resolveInstalledPackageName(appId, packageName) ?: return null
        return getIconBitmap(installedPkg, sizePx)
    }

    fun listLaunchableApps(): List<InstalledAppMeta> {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            queryLauncherActivitiesCompat(intent)
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }

        val seenPackages = HashSet<String>(resolved.size)
        val out = ArrayList<InstalledAppMeta>(resolved.size)

        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName?.trim().orEmpty()
            if (pkg.isEmpty() || !seenPackages.add(pkg)) continue
            if (isSystemNoisePackage(pkg)) continue

            val label = try {
                ri.loadLabel(pm).toString().trim().takeIf { it.isNotEmpty() } ?: getLabel(pkg)
            } catch (_: RuntimeException) {
                getLabel(pkg)
            }
            labelCache[pkg] = label
            val appId = normalizeAndroidPackageToAppId(pkg)
            canonicalToPackage.putIfAbsent(appId, pkg)
            out.add(InstalledAppMeta(packageName = pkg, appId = appId, label = label))
        }

        out.sortBy { it.label.lowercase() }
        return out
    }

    fun invalidate() {
        missingPackages.clear()
        canonicalToPackage.clear()
        labelCache.clear()
        synchronized(iconCache) {
            iconCache.evictAll()
        }
    }

    private fun getAppInfoCompat(packageName: String): ApplicationInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }

    private fun queryLauncherActivitiesCompat(intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

    private fun renderDrawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }

    private fun prettifyIdentifier(raw: String): String {
        val parts = raw.split('.', '_', '-').filter { it.isNotBlank() }
        val genericTokens = setOf("com", "org", "net", "io", "dev", "app", "android", "desktop", "mobile")
        val meaningful = parts.lastOrNull { it.lowercase() !in genericTokens } ?: parts.lastOrNull() ?: raw
        return meaningful.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase() else ch.toString()
        }
    }
}
