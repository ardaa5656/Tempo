package com.example.data.database

import androidx.room.*
import com.example.data.model.EqualizerPreset
import kotlinx.coroutines.flow.Flow

@Dao
interface EqualizerPresetDao {
    @Query("SELECT * FROM equalizer_presets ORDER BY name ASC")
    fun getAllPresets(): Flow<List<EqualizerPreset>>

    @Query("SELECT * FROM equalizer_presets WHERE name = :name LIMIT 1")
    suspend fun getPresetByName(name: String): EqualizerPreset?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(preset: EqualizerPreset)

    @Delete
    suspend fun delete(preset: EqualizerPreset)
}
