package com.morbify.app.history.data

import android.content.Context
import androidx.room.Room

object MorbifyDatabaseProvider {
    @Volatile
    private var instance: MorbifyDatabase? = null

    fun get(context: Context): MorbifyDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext,
            MorbifyDatabase::class.java,
            "morbify.db",
        )
            .addMigrations(MorbifyDatabase.MIGRATION_1_2)
            .build()
            .also { instance = it }
    }
}
