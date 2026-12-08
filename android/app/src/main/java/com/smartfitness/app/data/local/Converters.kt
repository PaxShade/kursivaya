package com.smartfitness.app.data.local

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.smartfitness.app.data.model.AthleteLevel
import com.smartfitness.app.data.model.CompletionStatus
import com.smartfitness.app.data.model.FitnessGoal
import com.smartfitness.app.data.model.Gender
import com.smartfitness.app.data.model.ProfileSyncStatus
import com.smartfitness.app.data.model.SessionState

class Converters {
    private val gson = Gson()

    @TypeConverter
    fun fromStringList(value: List<String>): String = gson.toJson(value)

    @TypeConverter
    fun toStringList(value: String): List<String> {
        val type = object : TypeToken<List<String>>() {}.type
        return gson.fromJson(value, type) ?: emptyList()
    }

    @TypeConverter fun fromCompletionStatus(v: CompletionStatus?): String? = v?.name
    @TypeConverter fun toCompletionStatus(v: String?): CompletionStatus? = v?.let { CompletionStatus.valueOf(it) }

    @TypeConverter fun fromSessionState(v: SessionState): String = v.name
    @TypeConverter fun toSessionState(v: String): SessionState = SessionState.valueOf(v)

    @TypeConverter fun fromSyncStatus(v: ProfileSyncStatus): String = v.name
    @TypeConverter fun toSyncStatus(v: String): ProfileSyncStatus = ProfileSyncStatus.valueOf(v)

    @TypeConverter fun fromAthleteLevel(v: AthleteLevel): String = v.name
    @TypeConverter fun toAthleteLevel(v: String): AthleteLevel = AthleteLevel.valueOf(v)

    @TypeConverter fun fromGoal(v: FitnessGoal): String = v.name
    @TypeConverter fun toGoal(v: String): FitnessGoal = FitnessGoal.valueOf(v)

    @TypeConverter fun fromGender(v: Gender): String = v.name
    @TypeConverter fun toGender(v: String): Gender = Gender.valueOf(v)
}