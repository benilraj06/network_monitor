package com.netsentinel.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AppRule::class, DomainRule::class, ConnectionLog::class, DnsLog::class, KnownHost::class,
        TrafficMinute::class, AppTraffic::class, DailyUsage::class, WifiUsage::class, WifiNetwork::class,
        AlertEntity::class, LanDevice::class, GeoInfo::class, Blocklist::class, Profile::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appRules(): AppRuleDao
    abstract fun domainRules(): DomainRuleDao
    abstract fun connections(): ConnectionDao
    abstract fun dns(): DnsDao
    abstract fun knownHosts(): KnownHostDao
    abstract fun traffic(): TrafficDao
    abstract fun alerts(): AlertDao
    abstract fun lanDevices(): LanDeviceDao
    abstract fun geo(): GeoDao
    abstract fun wifiNetworks(): WifiNetworkDao
    abstract fun blocklists(): BlocklistDao
    abstract fun profiles(): ProfileDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "netsentinel.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
