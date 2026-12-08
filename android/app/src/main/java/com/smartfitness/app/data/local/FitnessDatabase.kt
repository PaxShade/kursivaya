package com.smartfitness.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartfitness.app.data.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        UserProfile::class,
        Exercise::class,
        WorkoutSession::class,
        WorkoutItem::class,
        NutritionPlan::class,
        MealItem::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class FitnessDatabase : RoomDatabase() {

    abstract fun fitnessDao(): FitnessDao

    companion object {
        private val instances = mutableMapOf<String, FitnessDatabase>()

        fun getInstance(context: Context, userKey: String = "default"): FitnessDatabase {
            val safeKey = userKey.lowercase().replace(Regex("[^a-z0-9_]"), "_").ifBlank { "default" }
            return instances[safeKey] ?: synchronized(this) {
                instances[safeKey] ?: Room.databaseBuilder(
                    context.applicationContext,
                    FitnessDatabase::class.java,
                    "fitness_app_$safeKey.db"
                )
                    .addCallback(PrepopulateCallback(context.applicationContext, safeKey))
                    .build()
                    .also { instances[safeKey] = it }
            }
        }
    }

    private class PrepopulateCallback(
        private val appContext: Context,
        private val userKey: String
    ) : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            CoroutineScope(Dispatchers.IO).launch {
                getInstance(appContext, userKey).fitnessDao().insertExercises(fullExerciseCatalog())
            }
        }
    }
}

fun fullExerciseCatalog(): List<Exercise> = listOf(
    // Грудь
    Exercise(
        title = "Жим штанги лёжа",
        targetMuscleGroup = "Грудь",
        requiredEquipment = "Штанга",
        contraindicationTags = listOf("Плечи", "Локти"),
        techniqueDescription = "Сведите лопатки, опускайте гриф к нижней части груди на вдохе, выжимайте на выдохе.",
        defaultSets = 4, defaultReps = 8, defaultWeightKg = 50f
    ),
    Exercise(
        title = "Жим гантелей на наклонной скамье",
        targetMuscleGroup = "Грудь",
        requiredEquipment = "Гантели",
        contraindicationTags = listOf("Плечи"),
        techniqueDescription = "Угол скамьи 30 градусов, опускайте гантели плавно без провала локтей.",
        defaultSets = 3, defaultReps = 10, defaultWeightKg = 16f
    ),
    Exercise(
        title = "Отжимания от пола",
        targetMuscleGroup = "Грудь",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = listOf("Запястья"),
        techniqueDescription = "Корпус прямой в одну линию, локти под углом 45 градусов к телу.",
        defaultSets = 3, defaultReps = 15, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Отжимания на брусьях",
        targetMuscleGroup = "Грудь",
        requiredEquipment = "Брусья",
        contraindicationTags = listOf("Плечи", "Локти"),
        techniqueDescription = "Слегка наклоните корпус вперёд, опускайтесь до прямого угла в локтях.",
        defaultSets = 3, defaultReps = 10, defaultWeightKg = 0f
    ),
    // Ноги
    Exercise(
        title = "Приседания со штангой",
        targetMuscleGroup = "Ноги",
        requiredEquipment = "Штанга",
        contraindicationTags = listOf("Поясница", "Колени"),
        techniqueDescription = "Спина ровная, колени движутся по линии носков, глубина до параллели бёдер с полом.",
        defaultSets = 4, defaultReps = 8, defaultWeightKg = 60f
    ),
    Exercise(
        title = "Жим ногами в тренажёре",
        targetMuscleGroup = "Ноги",
        requiredEquipment = "Жим ногами",
        contraindicationTags = listOf("Колени"),
        techniqueDescription = "Стопы на ширине плеч, не отрывайте поясницу от спинки тренажёра.",
        defaultSets = 4, defaultReps = 12, defaultWeightKg = 80f
    ),
    Exercise(
        title = "Приседания в тренажёре Смита",
        targetMuscleGroup = "Ноги",
        requiredEquipment = "Тренажёр Смита",
        contraindicationTags = listOf("Колени", "Поясница"),
        techniqueDescription = "Выведите стопы чуть вперёд относительно линии грифа, спина прямая.",
        defaultSets = 3, defaultReps = 10, defaultWeightKg = 45f
    ),
    Exercise(
        title = "Выпады с гантелями",
        targetMuscleGroup = "Ноги",
        requiredEquipment = "Гантели",
        contraindicationTags = listOf("Колени"),
        techniqueDescription = "Шаг вперёд с переносом веса на переднюю пятку, корпус вертикальный.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 12f
    ),
    Exercise(
        title = "Ягодичный мостик",
        targetMuscleGroup = "Ноги",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = emptyList(),
        techniqueDescription = "Лёжа на спине, поднимайте таз до прямой линии от плеч до колен, фиксируя верхнюю точку.",
        defaultSets = 3, defaultReps = 15, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Приседания с собственным весом",
        targetMuscleGroup = "Ноги",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = listOf("Колени"),
        techniqueDescription = "Отводите таз назад, удерживая вес на пятках и прямую спину.",
        defaultSets = 3, defaultReps = 20, defaultWeightKg = 0f
    ),
    // Спина
    Exercise(
        title = "Подтягивания на турнике",
        targetMuscleGroup = "Спина",
        requiredEquipment = "Турник",
        contraindicationTags = listOf("Плечи", "Локти"),
        techniqueDescription = "Хват чуть шире плеч, тянитесь грудью к перекладине без рывков.",
        defaultSets = 3, defaultReps = 8, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Тяга гантели в наклоне",
        targetMuscleGroup = "Спина",
        requiredEquipment = "Гантели",
        contraindicationTags = listOf("Поясница"),
        techniqueDescription = "Упор рукой и коленом в скамью, тяните гантель к поясу, сводя лопатку.",
        defaultSets = 3, defaultReps = 10, defaultWeightKg = 18f
    ),
    Exercise(
        title = "Тяга верхнего блока",
        targetMuscleGroup = "Спина",
        requiredEquipment = "Тренажёры",
        contraindicationTags = emptyList(),
        techniqueDescription = "Тяните рукоять к верхней части груди, слегка отклонив корпус назад.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 40f
    ),
    Exercise(
        title = "Тяга горизонтального блока",
        targetMuscleGroup = "Спина",
        requiredEquipment = "Тренажёры",
        contraindicationTags = listOf("Поясница"),
        techniqueDescription = "Тяните рукоять к нижней части живота, сводя лопатки без раскачки корпуса.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 35f
    ),
    Exercise(
        title = "Лодочка на спину (гиперэкстензия на полу)",
        targetMuscleGroup = "Спина",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = emptyList(),
        techniqueDescription = "Лёжа на животе, плавно поднимайте грудь и ноги, задерживаясь на 1–2 секунды.",
        defaultSets = 3, defaultReps = 15, defaultWeightKg = 0f
    ),
    // Плечи и Руки
    Exercise(
        title = "Жим гантелей сидя на плечи",
        targetMuscleGroup = "Плечи",
        requiredEquipment = "Гантели",
        contraindicationTags = listOf("Плечи", "Поясница"),
        techniqueDescription = "Выжимайте гантели вверх по дуге, не сводя их полностью в верхней точке.",
        defaultSets = 3, defaultReps = 10, defaultWeightKg = 12f
    ),
    Exercise(
        title = "Сгибания рук с гантелями на бицепс",
        targetMuscleGroup = "Руки",
        requiredEquipment = "Гантели",
        contraindicationTags = listOf("Локти", "Запястья"),
        techniqueDescription = "Локти прижаты к корпусу, поднимайте гантели плавно без раскачки спиной.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 10f
    ),
    // Кор и Кардио
    Exercise(
        title = "Планка на предплечьях",
        targetMuscleGroup = "Кор",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = listOf("Поясница"),
        techniqueDescription = "Напрягите пресс и ягодицы, избегайте прогиба в поясничном отделе.",
        defaultSets = 3, defaultReps = 45, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Скручивания на скамье",
        targetMuscleGroup = "Кор",
        requiredEquipment = "Скамья",
        contraindicationTags = listOf("Поясница"),
        techniqueDescription = "Поднимайте верхнюю часть корпуса за счёт мышц пресса без рывков шеей.",
        defaultSets = 3, defaultReps = 15, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Интервальный бег / эллипс (15 мин)",
        targetMuscleGroup = "Кардио",
        requiredEquipment = "Кардиозона",
        contraindicationTags = listOf("Колени"),
        techniqueDescription = "Чередуйте 2 минуты спокойного темпа и 1 минуту ускорения.",
        defaultSets = 1, defaultReps = 15, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Отжимания с широкой постановкой рук",
        targetMuscleGroup = "Грудь",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = listOf("Плечи", "Запястья"),
        techniqueDescription = "Ладони шире плеч, опускайте грудь ближе к полу, сохраняя ровный корпус.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Сведение рук в тренажёре «Бабочка»",
        targetMuscleGroup = "Грудь",
        requiredEquipment = "Тренажёры",
        contraindicationTags = listOf("Плечи"),
        techniqueDescription = "Локти слегка согнуты, сводите рукояти перед грудью без рывков.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 30f
    ),
    Exercise(
        title = "Пайк-отжимания на плечи",
        targetMuscleGroup = "Плечи",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = listOf("Плечи", "Запястья"),
        techniqueDescription = "Примите положение «домиком» (таз высоко вверх) и опускайте голову к полу.",
        defaultSets = 3, defaultReps = 10, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Обратные отжимания на трицепс",
        targetMuscleGroup = "Руки",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = listOf("Плечи", "Локти"),
        techniqueDescription = "Упор руками в край скамьи или стула сзади, сгибайте локти до прямого угла.",
        defaultSets = 3, defaultReps = 12, defaultWeightKg = 0f
    ),
    Exercise(
        title = "Скручивания на полу",
        targetMuscleGroup = "Кор",
        requiredEquipment = "Без инвентаря",
        contraindicationTags = emptyList(),
        techniqueDescription = "Лёжа на спине с согнутыми коленями, плавно отрывайте лопатки от пола.",
        defaultSets = 3, defaultReps = 20, defaultWeightKg = 0f
    )
)