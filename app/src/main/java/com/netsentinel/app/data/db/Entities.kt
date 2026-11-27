package com.netsentinel.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "app_rules")
data class AppRule(
    @PrimaryKey val packageName: String,
    val uid: Int,
    val blockWifi: Boolean = false,
    val blockMobile: Boolean = false,
    val blockRoaming: Boolean = false,
    val blockScreenOff: Boolean = false,
    val lockdownAllowed: Boolean = false,
    val bypassVpn: Boolean = false,
    val tempAllowUntil: Long = 0,
    val speedLimitKbps: Int = 0,
    val notify: Boolean = true,
    /** True once the user (or a policy) has made an explicit decision for this app. */
    val decided: Boolean = false,
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = 0,
)

object RuleType {
    const val DOMAIN = 0
    const val IP = 1
    const val CIDR = 2
    const val PORT = 3
    const val COUNTRY = 4
    fun label(t: Int) = when (t) {
        DOMAIN -> "Domain"; IP -> "IP"; CIDR -> "IP range"; PORT -> "Port"; COUNTRY -> "Country"; else -> "?"
    }
}

object NetScope {
    const val ANY = 0
    const val WIFI = 1
    const val MOBILE = 2
    fun label(s: Int) = when (s) { WIFI -> "Wi-Fi only"; MOBILE -> "Mobile only"; else -> "All networks" }
}

@Serializable
@Entity(tableName = "domain_rules", indices = [Index("packageName")])
data class DomainRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** null = applies to every app */
    val packageName: String? = null,
    val type: Int = RuleType.DOMAIN,
    val value: String,
    val allow: Boolean = false,
    val netScope: Int = NetScope.ANY,
    val ssid: String? = null,
    val enabled: Boolean = true,
    val expiresAt: Long = 0,
    val created: Long = System.currentTimeMillis(),
)

@Entity(tableName = "connections", indices = [Index("time"), Index("packageName")])
data class ConnectionLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val lastSeen: Long = time,
    val uid: Int,
    val packageName: String,
    val protocol: Int,
    val dstIp: String,
    val dstPort: Int,
    val host: String? = null,
    val country: String? = null,
    val allowed: Boolean,
    val reason: String = "",
    val category: String? = null,
    val encrypted: Boolean? = null,
    val network: Int = 0,
    val bytesIn: Long = 0,
    val bytesOut: Long = 0,
)

@Entity(tableName = "dns_log", indices = [Index("time"), Index("packageName")])
data class DnsLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val uid: Int,
    val packageName: String,
    val qname: String,
    val qtype: Int,
    val answers: String = "",
    val blocked: Boolean = false,
    val category: String? = null,
    val viaDoh: Boolean = false,
)

@Entity(tableName = "known_hosts", primaryKeys = ["packageName", "host"])
data class KnownHost(
    val packageName: String,
    val host: String,
    val firstSeen: Long = System.currentTimeMillis(),
)

/** One row per minute of total device traffic, used for the live graph history. */
@Entity(tableName = "traffic_minute")
data class TrafficMinute(
    @PrimaryKey val minute: Long,
    val rx: Long,
    val tx: Long,
    val network: Int,
)

/** Per-app traffic per minute, as measured by the VPN engine. Enables graph drill-down. */
@Entity(tableName = "app_traffic", primaryKeys = ["minute", "packageName"], indices = [Index("packageName")])
data class AppTraffic(
    val minute: Long,
    val packageName: String,
    val rx: Long,
    val tx: Long,
)

/** Daily totals per network type measured from TrafficStats (works without Usage Access). */
@Entity(tableName = "daily_usage", primaryKeys = ["day", "network"])
data class DailyUsage(
    val day: Long,
    val network: Int,
    val rx: Long,
    val tx: Long,
)

/** Daily totals per Wi-Fi network name. */
@Entity(tableName = "wifi_usage", primaryKeys = ["day", "ssid"])
data class WifiUsage(
    val day: Long,
    val ssid: String,
    val rx: Long,
    val tx: Long,
)

@Entity(tableName = "wifi_networks")
data class WifiNetwork(
    @PrimaryKey val ssid: String,
    val security: Int,
    val bssids: String = "",
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = System.currentTimeMillis(),
    val trusted: Boolean = false,
)

object AlertType {
    const val NEW_APP = "new_app"
    const val NEW_HOST = "new_host"
    const val DATA_LIMIT = "data_limit"
    const val SPIKE = "spike"
    const val BACKGROUND = "background"
    const val NETWORK = "network"
    const val ROAMING = "roaming"
    const val WIFI_SECURITY = "wifi_security"
    const val NEW_DEVICE = "new_device"
    const val UNENCRYPTED = "unencrypted"
    const val BLOCKED = "blocked"
    const val SYSTEM = "system"
    const val INSTALL = "install"
}

@Entity(tableName = "alerts", indices = [Index("time")])
data class AlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long = System.currentTimeMillis(),
    val type: String,
    val title: String,
    val message: String,
    val packageName: String? = null,
    val read: Boolean = false,
)

@Entity(tableName = "lan_devices")
data class LanDevice(
    @PrimaryKey val ip: String,
    val hostname: String? = null,
    val name: String? = null,
    val kind: String? = null,
    val openPorts: String = "",
    val ssid: String? = null,
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = System.currentTimeMillis(),
    val online: Boolean = true,
)

@Entity(tableName = "geo_cache")
data class GeoInfo(
    @PrimaryKey val ip: String,
    val countryCode: String?,
    val country: String?,
    val city: String?,
    val lat: Double,
    val lon: Double,
    val org: String?,
    val time: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(tableName = "blocklists")
data class Blocklist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val category: String,
    val enabled: Boolean = false,
    val entries: Int = 0,
    val updatedAt: Long = 0,
    val builtin: Boolean = false,
)

@Serializable
@Entity(tableName = "profiles")
data class Profile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String = "shield",
    /** JSON snapshot of app rules */
    val rulesJson: String = "[]",
    val lockdown: Boolean = false,
    val blockTrackers: Boolean = true,
    val blockAds: Boolean = false,
    val screenOffBlockAll: Boolean = false,
    val newAppPolicy: String = "ALLOW",
    /** Switch to this profile automatically when connected to this Wi-Fi */
    val autoSsid: String? = null,
)
