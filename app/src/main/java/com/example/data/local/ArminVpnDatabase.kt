package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ServerEntity::class, SubscriptionEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ArminVpnDatabase : RoomDatabase() {
    abstract fun arminVpnDao(): ArminVpnDao

    companion object {
        private const val DB_NAME = "arminvpn_encrypted.db"

        fun create(context: Context): ArminVpnDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ArminVpnDatabase::class.java,
                DB_NAME
            ).build()
    }
}
