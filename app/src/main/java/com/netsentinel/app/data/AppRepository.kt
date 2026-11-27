package com.netsentinel.app.data

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.LruCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

/** One firewall-able entity. Apps sharing a UID are merged into a single entry. */
data class AppInfo(
    val packageName: String,
    val uid: Int,
    val label: String,
    val system: Boolean,
    val hasInternet: Boolean,
    val installTime: Long,
    val sharedPackages: List<String> = emptyList(),
)

class AppRepository(private val context: Context) {
    private val pm = context.packageManager
    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps
    private val byUid = ConcurrentHashMap<Int, AppInfo>()
    private val byPkg = ConcurrentHashMap<String, AppInfo>()
    private val iconCache = LruCache<String, Drawable>(300)

    @Synchronized
    fun refresh() {
        val installed = try {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        } catch (e: Exception) {
            emptyList()
        }
        val groups = installed.groupBy { it.uid }
        val list = ArrayList<AppInfo>()
        for ((uid, infos) in groups) {
            val sorted = infos.sortedWith(compareBy({ it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }, { it.packageName }))
            val primary = if (uid == Process.SYSTEM_UID) infos.firstOrNull { it.packageName == "android" } ?: sorted.first() else sorted.first()
            val hasInternet = infos.any { hasPermission(it.packageName, Manifest.permission.INTERNET) }
            val label = when {
                uid == Process.SYSTEM_UID -> "Android System"
                infos.size > 1 && specialName(uid) != null -> specialName(uid)!!
                else -> primary.loadLabel(pm).toString()
            }
            val installTime = try { pm.getPackageInfo(primary.packageName, 0).firstInstallTime } catch (e: Exception) { 0L }
            list += AppInfo(
                packageName = primary.packageName,
                uid = uid,
                label = label,
                system = primary.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
                hasInternet = hasInternet,
                installTime = installTime,
                sharedPackages = sorted.map { it.packageName }.filter { it != primary.packageName },
            )
        }
        // Pseudo entries for kernel/root and well known system UIDs without a package.
        for ((uid, name) in SPECIAL_UIDS) {
            if (list.none { it.uid == uid }) list += AppInfo(pseudoPackage(uid), uid, name, true, true, 0)
        }
        list.sortBy { it.label.lowercase() }
        byUid.clear(); byPkg.clear()
        list.forEach { byUid[it.uid] = it; byPkg[it.packageName] = it; it.sharedPackages.forEach { p -> byPkg[p] = it } }
        _apps.value = list
    }

    private fun hasPermission(pkg: String, perm: String) =
        pm.checkPermission(perm, pkg) == PackageManager.PERMISSION_GRANTED

    fun forUid(uid: Int): AppInfo {
        byUid[uid]?.let { return it }
        // Unknown UID (e.g. newly installed); try to resolve directly.
        val pkgs = pm.getPackagesForUid(uid)
        if (pkgs != null && pkgs.isNotEmpty()) {
            refresh()
            byUid[uid]?.let { return it }
        }
        return AppInfo(pseudoPackage(uid), uid, specialName(uid) ?: "UID $uid", uid < Process.FIRST_APPLICATION_UID, true, 0)
    }

    fun forPackage(pkg: String): AppInfo? = byPkg[pkg]

    fun label(pkg: String): String = byPkg[pkg]?.label ?: pkg

    fun icon(pkg: String): Drawable? {
        iconCache.get(pkg)?.let { return it }
        if (pkg.startsWith("uid.")) return null
        return try {
            pm.getApplicationIcon(pkg).also { iconCache.put(pkg, it) }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        val SPECIAL_UIDS = mapOf(
            0 to "Root / Kernel",
            1013 to "Media Server",
            1020 to "Multicast DNS",
            1021 to "GPS",
            1051 to "DNS Resolver",
            1052 to "Network Stack",
            1073 to "Network Stack",
            9999 to "Nobody",
            -1 to "Unknown",
        )

        fun specialName(uid: Int) = SPECIAL_UIDS[uid]
        fun pseudoPackage(uid: Int) = "uid.$uid"
    }
}
