package com.example.mania4k.data.score

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [ManiaHighScoreEntity::class], version = 1, exportSchema = false)
abstract class ManiaAppDatabase : RoomDatabase() {

    abstract fun highScoreDao(): ManiaHighScoreDao

    companion object {
        @Volatile
        private var INSTANCE: ManiaAppDatabase? = null

        fun getInstance(context: Context): ManiaAppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    ManiaAppDatabase::class.java,
                    "mania_4k_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
