package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "custom_phrases")
data class CustomPhraseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shortcut: String,
    val expansion: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "correction_logs")
data class CorrectionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalInput: String,
    val correctedText: String,
    val source: String, // "AI纠错" | "防误触" | "模糊音" | "颠倒纠错"
    val reason: String,
    val timestamp: Long = System.currentTimeMillis(),
)
