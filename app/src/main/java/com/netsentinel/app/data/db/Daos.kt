package com.netsentinel.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class HostCount(val host: String?, val dstIp: String, val count: Int, val bytes: Long, val blocked: Int, val category: String?, val country: String?)
data class PackageCount(val packageName: String, val count: Int)
data class AppBytes(val packageName: String, val rx: Long, val tx: Long)
data class CountryCount(val country: String?, val count: Int)

@Dao
interface AppRuleDao {
    @Query("SELECT * FROM app_rules")
    fun observeAll(): Flow<List<AppRule>>

    @Query("SELECT * FROM app_rules")
    suspend fun all(): List<AppRule>

    @Query("SELECT * FROM app_rules WHERE packageName = :pkg")
    suspend fun get(pkg: String): AppRule?

    @Query("SELECT * FROM app_rules WHERE packageName = :pkg")
    fun observe(pkg: String): Flow<AppRule?>

    @Upsert
    suspend fun upsert(rule: AppRule)

    @Upsert
    suspend fun upsertAll(rules: List<AppRule>)

    @Query("DELETE FROM app_rules")
    suspend fun clear()

    @Query("UPDATE app_rules SET lastSeen = :time WHERE packageName = :pkg")
    suspend fun touch(pkg: String, time: Long)
}

@Dao
interface DomainRuleDao {
    @Query("SELECT * FROM domain_rules ORDER BY created DESC")
    fun observeAll(): Flow<List<DomainRule>>

    @Query("SELECT * FROM domain_rules")
    suspend fun all(): List<DomainRule>

    @Query("SELECT * FROM domain_rules WHERE packageName = :pkg OR packageName IS NULL ORDER BY created DESC")
    fun observeForApp(pkg: String): Flow<List<DomainRule>>

    @Insert
    suspend fun insert(rule: DomainRule): Long

    @Insert
    suspend fun insertAll(rules: List<DomainRule>)

    @Upsert
    suspend fun upsert(rule: DomainRule)

    @Delete
    suspend fun delete(rule: DomainRule)

    @Query("DELETE FROM domain_rules WHERE expiresAt > 0 AND expiresAt < :now")
    suspend fun deleteExpired(now: Long)

    @Query("DELETE FROM domain_rules")
    suspend fun clear()
}

@Dao
interface ConnectionDao {
    @Insert
    suspend fun insert(c: ConnectionLog): Long

    @Query("UPDATE connections SET lastSeen = :time, bytesIn = :bytesIn, bytesOut = :bytesOut, host = COALESCE(:host, host), encrypted = COALESCE(:encrypted, encrypted) WHERE id = :id")
    suspend fun update(id: Long, time: Long, bytesIn: Long, bytesOut: Long, host: String?, encrypted: Boolean?)

    @Query("UPDATE connections SET country = :country WHERE dstIp = :ip AND country IS NULL")
    suspend fun setCountry(ip: String, country: String)

    @Query("SELECT * FROM connections ORDER BY time DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ConnectionLog>>

    @Query("SELECT * FROM connections WHERE packageName = :pkg ORDER BY time DESC LIMIT :limit")
    fun observeForApp(pkg: String, limit: Int): Flow<List<ConnectionLog>>

    @Query("SELECT * FROM connections WHERE time >= :since ORDER BY time DESC")
    suspend fun since(since: Long): List<ConnectionLog>

    @Query("SELECT host, dstIp, COUNT(*) AS count, SUM(bytesIn + bytesOut) AS bytes, SUM(CASE WHEN allowed THEN 0 ELSE 1 END) AS blocked, category, country FROM connections WHERE packageName = :pkg GROUP BY COALESCE(host, dstIp) ORDER BY count DESC LIMIT 200")
    fun hostsForApp(pkg: String): Flow<List<HostCount>>

    @Query("SELECT host, dstIp, COUNT(*) AS count, SUM(bytesIn + bytesOut) AS bytes, SUM(CASE WHEN allowed THEN 0 ELSE 1 END) AS blocked, category, country FROM connections WHERE time >= :since GROUP BY COALESCE(host, dstIp) ORDER BY count DESC LIMIT :limit")
    fun topHosts(since: Long, limit: Int): Flow<List<HostCount>>

    @Query("SELECT country, COUNT(*) AS count FROM connections WHERE time >= :since AND country IS NOT NULL GROUP BY country ORDER BY count DESC")
    fun topCountries(since: Long): Flow<List<CountryCount>>

    @Query("SELECT COUNT(*) FROM connections WHERE allowed = 0 AND time >= :since")
    fun blockedCount(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM connections WHERE allowed = 0 AND time >= :since")
    suspend fun blockedCountNow(since: Long): Int

    @Query("SELECT COUNT(*) FROM connections WHERE time >= :since")
    fun totalCount(since: Long): Flow<Int>

    @Query("SELECT DISTINCT dstIp FROM connections WHERE country IS NULL AND time >= :since LIMIT 50")
    suspend fun ipsWithoutCountry(since: Long): List<String>

    @Query("SELECT DISTINCT dstIp FROM connections WHERE time >= :since")
    suspend fun distinctIps(since: Long): List<String>

    @Query("SELECT COUNT(*) FROM connections WHERE packageName = :pkg AND category IS NOT NULL")
    suspend fun trackerHits(pkg: String): Int

    @Query("SELECT COUNT(DISTINCT COALESCE(host, dstIp)) FROM connections WHERE packageName = :pkg AND category IS NOT NULL")
    suspend fun distinctTrackers(pkg: String): Int

    @Query("SELECT COUNT(*) FROM connections WHERE packageName = :pkg AND encrypted = 0")
    suspend fun unencryptedCount(pkg: String): Int

    @Query("SELECT COUNT(*) FROM connections WHERE packageName = :pkg")
    suspend fun countForApp(pkg: String): Int

    @Query("SELECT COUNT(DISTINCT country) FROM connections WHERE packageName = :pkg AND country IS NOT NULL")
    suspend fun countriesForApp(pkg: String): Int

    @Query("SELECT packageName, COUNT(*) AS count FROM connections WHERE allowed = 0 AND time >= :since GROUP BY packageName ORDER BY count DESC LIMIT 5")
    suspend fun topBlockedApps(since: Long): List<PackageCount>

    @Query("DELETE FROM connections WHERE time < :before")
    suspend fun prune(before: Long)

    @Query("DELETE FROM connections")
    suspend fun clear()
}

@Dao
interface DnsDao {
    @Insert
    suspend fun insert(d: DnsLog): Long

    @Query("SELECT * FROM dns_log ORDER BY time DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DnsLog>>

    @Query("SELECT * FROM dns_log WHERE packageName = :pkg ORDER BY time DESC LIMIT :limit")
    fun observeForApp(pkg: String, limit: Int): Flow<List<DnsLog>>

    @Query("SELECT COUNT(*) FROM dns_log WHERE blocked = 1 AND time >= :since")
    fun blockedCount(since: Long): Flow<Int>

    @Query("SELECT * FROM dns_log WHERE time >= :since ORDER BY time DESC")
    suspend fun since(since: Long): List<DnsLog>

    @Query("DELETE FROM dns_log WHERE time < :before")
    suspend fun prune(before: Long)

    @Query("DELETE FROM dns_log")
    suspend fun clear()
}

@Dao
interface KnownHostDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(h: KnownHost): Long

    @Query("SELECT COUNT(*) FROM known_hosts WHERE packageName = :pkg")
    suspend fun countForApp(pkg: String): Int
}

@Dao
interface TrafficDao {
    @Upsert
    suspend fun upsertMinute(t: TrafficMinute)

    @Query("SELECT * FROM traffic_minute WHERE minute >= :since ORDER BY minute")
    fun observeMinutes(since: Long): Flow<List<TrafficMinute>>

    @Query("SELECT * FROM traffic_minute WHERE minute >= :since ORDER BY minute")
    suspend fun minutes(since: Long): List<TrafficMinute>

    @Query("SELECT * FROM app_traffic WHERE minute = :minute AND packageName = :pkg")
    suspend fun appMinute(minute: Long, pkg: String): AppTraffic?

    @Upsert
    suspend fun upsertApp(t: AppTraffic)

    @Query("SELECT packageName, SUM(rx) AS rx, SUM(tx) AS tx FROM app_traffic WHERE minute >= :from AND minute < :to GROUP BY packageName ORDER BY SUM(rx + tx) DESC")
    suspend fun appsBetween(from: Long, to: Long): List<AppBytes>

    @Query("SELECT packageName, SUM(rx) AS rx, SUM(tx) AS tx FROM app_traffic WHERE minute >= :from AND minute < :to GROUP BY packageName ORDER BY SUM(rx + tx) DESC")
    fun observeAppsBetween(from: Long, to: Long): Flow<List<AppBytes>>

    @Query("SELECT * FROM app_traffic WHERE packageName = :pkg AND minute >= :since ORDER BY minute")
    fun observeAppMinutes(pkg: String, since: Long): Flow<List<AppTraffic>>

    @Upsert
    suspend fun upsertDaily(d: DailyUsage)

    @Query("SELECT * FROM daily_usage WHERE day = :day AND network = :network")
    suspend fun daily(day: Long, network: Int): DailyUsage?

    @Query("SELECT * FROM daily_usage WHERE day >= :since ORDER BY day")
    fun observeDaily(since: Long): Flow<List<DailyUsage>>

    @Query("SELECT * FROM daily_usage WHERE day >= :since ORDER BY day")
    suspend fun dailySince(since: Long): List<DailyUsage>

    @Upsert
    suspend fun upsertWifi(w: WifiUsage)

    @Query("SELECT * FROM wifi_usage WHERE day = :day AND ssid = :ssid")
    suspend fun wifiDay(day: Long, ssid: String): WifiUsage?

    @Query("SELECT day, ssid, SUM(rx) AS rx, SUM(tx) AS tx FROM wifi_usage WHERE day >= :since GROUP BY ssid ORDER BY SUM(rx + tx) DESC")
    fun observeWifiTotals(since: Long): Flow<List<WifiUsage>>

    @Query("DELETE FROM traffic_minute WHERE minute < :before")
    suspend fun pruneMinutes(before: Long)

    @Query("DELETE FROM app_traffic WHERE minute < :before")
    suspend fun pruneApp(before: Long)

    @Query("DELETE FROM daily_usage")
    suspend fun clearDaily()
}

@Dao
interface AlertDao {
    @Insert
    suspend fun insert(a: AlertEntity): Long

    @Query("SELECT * FROM alerts ORDER BY time DESC LIMIT 500")
    fun observeAll(): Flow<List<AlertEntity>>

    @Query("SELECT COUNT(*) FROM alerts WHERE read = 0")
    fun unreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM alerts WHERE time >= :since")
    suspend fun countSince(since: Long): Int

    @Query("SELECT * FROM alerts WHERE time >= :since ORDER BY time DESC LIMIT :limit")
    suspend fun recent(since: Long, limit: Int): List<AlertEntity>

    @Query("SELECT COUNT(*) FROM alerts WHERE type = :type AND packageName IS :pkg AND time >= :since")
    suspend fun countRecent(type: String, pkg: String?, since: Long): Int

    @Query("UPDATE alerts SET read = 1")
    suspend fun markAllRead()

    @Query("DELETE FROM alerts WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM alerts")
    suspend fun clear()
}

@Dao
interface LanDeviceDao {
    @Query("SELECT * FROM lan_devices ORDER BY online DESC, lastSeen DESC")
    fun observeAll(): Flow<List<LanDevice>>

    @Query("SELECT * FROM lan_devices WHERE ip = :ip")
    suspend fun get(ip: String): LanDevice?

    @Upsert
    suspend fun upsert(d: LanDevice)

    @Query("UPDATE lan_devices SET online = 0")
    suspend fun markAllOffline()

    @Query("UPDATE lan_devices SET name = :name WHERE ip = :ip")
    suspend fun rename(ip: String, name: String)

    @Query("DELETE FROM lan_devices")
    suspend fun clear()
}

@Dao
interface GeoDao {
    @Query("SELECT * FROM geo_cache WHERE ip = :ip")
    suspend fun get(ip: String): GeoInfo?

    @Query("SELECT * FROM geo_cache")
    fun observeAll(): Flow<List<GeoInfo>>

    @Query("SELECT * FROM geo_cache")
    suspend fun all(): List<GeoInfo>

    @Upsert
    suspend fun upsert(g: GeoInfo)
}

@Dao
interface WifiNetworkDao {
    @Query("SELECT * FROM wifi_networks WHERE ssid = :ssid")
    suspend fun get(ssid: String): WifiNetwork?

    @Upsert
    suspend fun upsert(w: WifiNetwork)

    @Query("SELECT * FROM wifi_networks ORDER BY lastSeen DESC")
    fun observeAll(): Flow<List<WifiNetwork>>
}

@Dao
interface BlocklistDao {
    @Query("SELECT * FROM blocklists ORDER BY builtin DESC, name")
    fun observeAll(): Flow<List<Blocklist>>

    @Query("SELECT * FROM blocklists")
    suspend fun all(): List<Blocklist>

    @Upsert
    suspend fun upsert(b: Blocklist)

    @Insert
    suspend fun insert(b: Blocklist): Long

    @Delete
    suspend fun delete(b: Blocklist)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY id")
    fun observeAll(): Flow<List<Profile>>

    @Query("SELECT * FROM profiles")
    suspend fun all(): List<Profile>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun get(id: Long): Profile?

    @Insert
    suspend fun insert(p: Profile): Long

    @Upsert
    suspend fun upsert(p: Profile)

    @Delete
    suspend fun delete(p: Profile)
}
