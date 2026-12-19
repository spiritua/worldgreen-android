package com.worldgreen.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlantDao {
    @Query("SELECT * FROM plants ORDER BY nomCourant COLLATE NOCASE")
    fun observePlants(): Flow<List<PlantEntity>>

    @Query("SELECT * FROM plants WHERE id = :id")
    fun observePlant(id: String): Flow<PlantEntity?>

    @Query("SELECT COUNT(*) FROM plants")
    suspend fun count(): Int

    @Upsert
    suspend fun upsertPlants(plants: List<PlantEntity>)

    @Query("DELETE FROM plants WHERE id NOT IN (:keep)")
    suspend fun deleteOthers(keep: List<String>)

    @Transaction
    suspend fun replaceAll(plants: List<PlantEntity>) {
        upsertPlants(plants)
        deleteOthers(plants.map { it.id })
    }

    @Query("SELECT * FROM user_plants")
    fun observeUser(): Flow<List<UserPlantEntity>>

    @Query("SELECT * FROM user_plants WHERE plantId = :id")
    suspend fun getUser(id: String): UserPlantEntity?

    @Upsert
    suspend fun upsertUser(u: UserPlantEntity)

    // ----- Aliments -----
    @Query("SELECT * FROM foods ORDER BY nom COLLATE NOCASE")
    fun observeFoods(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM foods WHERE id = :id")
    fun observeFood(id: String): Flow<FoodEntity?>

    @Upsert
    suspend fun upsertFoods(foods: List<FoodEntity>)

    @Query("DELETE FROM foods WHERE id NOT IN (:keep)")
    suspend fun deleteOtherFoods(keep: List<String>)

    @Transaction
    suspend fun replaceAllFoods(foods: List<FoodEntity>) {
        upsertFoods(foods)
        deleteOtherFoods(foods.map { it.id })
    }
}
