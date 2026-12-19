package com.worldgreen.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * v2 : ajout de la table « foods » (fiches aliments). Prototype : migration destructive
 * (la base est recréée et réimportée depuis les assets ; favoris et collection sont remis à zéro).
 */
@Database(entities = [PlantEntity::class, UserPlantEntity::class, FoodEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun plantDao(): PlantDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "worldgreen.db")
                // Prototype : pas encore de migrations écrites. TODO : Migration(1, 2) avant la 1re mise à jour publique.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
