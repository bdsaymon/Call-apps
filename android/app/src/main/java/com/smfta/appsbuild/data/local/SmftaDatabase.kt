package com.smfta.appsbuild.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        BuildEntity::class,
        ArtifactEntity::class,
        NotificationEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SmftaDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun buildDao(): BuildDao
    abstract fun artifactDao(): ArtifactDao
    abstract fun notificationDao(): NotificationDao

    companion object {
        @Volatile
        private var INSTANCE: SmftaDatabase? = null

        fun getInstance(context: Context): SmftaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmftaDatabase::class.java,
                    "smfta_apps_build.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
