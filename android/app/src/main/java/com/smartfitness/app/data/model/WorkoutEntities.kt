package com.smartfitness.app.data.model

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlin.math.roundToInt

@Entity(tableName = "workout_sessions")
data class WorkoutSession(
    @PrimaryKey(autoGenerate = true)
    override val id: Int = 0,
    override val createdAt: String = nowIso(),
    val sessionDate: String,
    val perceivedFatigue: Int = 5, // 1..10
    val aiLoadFactor: Float = 1.0f,
    val aiAdvice: String = "",
    val state: SessionState = SessionState.PLANNED,
    val totalTonnage: Float = 0f,
    val maxEstimated1RM: Float = 0f
) : BaseEntity() {

    override fun validateEntity(): Boolean = perceivedFatigue in 1..10 && aiLoadFactor > 0f
}

@Entity(
    tableName = "workout_items",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSession::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Exercise::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("sessionId"), Index("exerciseId")]
)
data class WorkoutItem(
    @PrimaryKey(autoGenerate = true)
    override val id: Int = 0,
    override val createdAt: String = nowIso(),
    val sessionId: Int,
    val exerciseId: Int,
    val exerciseTitle: String,
    val plannedSets: Int,
    val plannedReps: Int,
    val plannedWeightKg: Float,
    val actualSets: Int = 0,
    val actualReps: Int = 0,
    val actualWeightKg: Float = 0f,
    val status: CompletionStatus? = null, // null = Запланирован
    val skipReason: String = "",          // Обязателен при PARTIAL / SKIPPED (UC6)
    val estimatedOneRepMax: Float = 0f
) : BaseEntity() {

    override fun validateEntity(): Boolean {
        return plannedSets >= 1 && plannedReps >= 1 && actualWeightKg >= 0f
    }

    // Тоннаж по упражнению = вес * повторения * подходы
    fun calculateItemVolume(): Float {
        if (status == CompletionStatus.SKIPPED || status == null) return 0f
        val effectiveWeight = if (actualWeightKg > 0f) actualWeightKg else 1f
        return effectiveWeight * actualReps * actualSets
    }

    // Расчёт 1ПМ по формуле Эпли
    fun calculateEpleyOneRepMax(): Float {
        if (actualWeightKg <= 0f || actualReps <= 0) return 0f
        if (actualReps == 1) return actualWeightKg
        return ((actualWeightKg * (1f + actualReps / 30f)) * 10).roundToInt() / 10f
    }
}

// Связанная модель для чтения сессии вместе со всеми упражнениями
data class WorkoutSessionWithItems(
    @Embedded val session: WorkoutSession,
    @Relation(
        parentColumn = "id",
        entityColumn = "sessionId"
    )
    val items: List<WorkoutItem>
) {
    fun calculateTotalTonnage(): Float = items.sumOf { it.calculateItemVolume().toDouble() }.toFloat()

    fun getCompletionPercentage(): Float {
        if (items.isEmpty()) return 0f
        val done = items.count { it.status == CompletionStatus.COMPLETED }
        return (done.toFloat() / items.size) * 100f
    }
}