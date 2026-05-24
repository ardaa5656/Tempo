package com.example.data.database

import androidx.room.TypeConverter

class TypeConverters {
    @TypeConverter
    fun fromLongList(value: List<Long>?): String {
        if (value == null) return ""
        return value.joinToString(separator = ",")
    }

    @TypeConverter
    fun toLongList(value: String?): List<Long> {
        if (value.isNullOrEmpty()) return emptyList()
        return value.split(",").mapNotNull { it.toLongOrNull() }
    }

    @TypeConverter
    fun fromFloatList(value: List<Float>?): String {
        if (value == null) return ""
        return value.joinToString(separator = ",")
    }

    @TypeConverter
    fun toFloatList(value: String?): List<Float> {
        if (value.isNullOrEmpty()) return emptyList()
        return value.split(",").mapNotNull { it.toFloatOrNull() }
    }
}
