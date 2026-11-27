package com.netsentinel.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** How the firewall treats apps that have no explicit rule yet. */
@Serializable
enum class NewAppPolicy { ALLOW, ASK, BLOCK }

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
enum class DohProvider(val label: String, val url: String) {
    CLOUDFLARE("Cloudflare (1.1.1.1)", "https://cloudflare-dns.com/dns-query"),
    GOOGLE("Google", "https://dns.google/dns-query"),
    QUAD9("Quad9 (malware blocking)", "https://dns.quad9.net/dns-query"),
    ADGUARD("AdGuard (ad blocking)", "https://dns.adguard-dns.com/dns-query"),
    MULLVAD("Mullvad", "https://dns.mullvad.net/dns-query"),
    CUSTOM("Custom", "")
}

@Serializable
data class Settings(
    // General
    val onboardingDone: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val appLock: Boolean = false,
    val showSystemApps: Boolean = false,
    val speedNotification: Boolean = true,
    val speedInStatusBar: Boolean = true,

    // Firewall
    val firewallEnabled: Boolean = false,
    val newAppPolicy: NewAppPolicy = NewAppPolicy.ALLOW,
    val blockNewInstalls: Boolean = false,
    val lockdown: Boolean = false,
    val screenOffBlockAll: Boolean = false,
    val blockQuic: Boolean = false,
    val allowLan: Boolean = true,
    val logConnections: Boolean = true,
    val logDns: Boolean = true,
    val logRetentionDays: Int = 7,

    // Privacy
    val blockTrackers: Boolean = true,
    val blockAds: Boolean = false,
    val blockMalware: Boolean = true,
    val dohEnabled: Boolean = false,
    val dohProvider: DohProvider = DohProvider.CLOUDFLARE,
    val dohCustomUrl: String = "",
    val geoIpOnline: Boolean = false,
    val blockedCountries: Set<String> = emptySet(),

    // Advanced
    val pcapEnabled: Boolean = false,
    val socksEnabled: Boolean = false,
    val socksHost: String = "",
    val socksPort: Int = 1080,
    val socksUser: String = "",
    val socksPass: String = "",

    // Data plan
    val planEnabled: Boolean = false,
    val planLimitMb: Long = 10_240,
    val cycleStartDay: Int = 1,
    val planWarnPercent: Int = 80,
    val planAutoBlock: Boolean = false,

    // Alerts
    val alertNewApp: Boolean = true,
    val alertNewHost: Boolean = false,
    val alertDataLimit: Boolean = true,
    val alertSpike: Boolean = true,
    val spikeThresholdMb: Int = 300,
    val alertBackgroundHeavy: Boolean = true,
    val alertNetworkChange: Boolean = true,
    val alertRoaming: Boolean = true,
    val alertUnsecuredWifi: Boolean = true,
    val alertNewDevice: Boolean = true,
    val alertUnencrypted: Boolean = false,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,

    // Profiles
    val activeProfileId: Long = 0,
    val autoProfiles: Boolean = true,

    // Remote dashboard / reports
    val webDashboard: Boolean = false,
    val webDashboardPort: Int = 8787,
    val webDashboardToken: String = "",
    val weeklyReport: Boolean = true,
    val autoUpdateBlocklists: Boolean = true,
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<Settings> = _flow.asStateFlow()
    val value: Settings get() = _flow.value

    private fun load(): Settings = try {
        sp.getString("json", null)?.let { json.decodeFromString<Settings>(it) } ?: Settings()
    } catch (e: Exception) {
        Settings()
    }

    @Synchronized
    fun update(block: (Settings) -> Settings) {
        val next = block(_flow.value)
        if (next == _flow.value) return
        _flow.value = next
        sp.edit().putString("json", json.encodeToString(next)).apply()
    }

    fun export(): String = json.encodeToString(value)
    fun import(text: String) {
        val s = json.decodeFromString<Settings>(text)
        update { s.copy(onboardingDone = true) }
    }
}
