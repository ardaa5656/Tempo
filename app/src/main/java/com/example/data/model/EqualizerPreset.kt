package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "equalizer_presets")
data class EqualizerPreset(
    @PrimaryKey val name: String,
    val bandGains: List<Float> = listOf(0.0f, 0.0f, 0.0f, 0.0f, 0.0f) // 5 bands
)
