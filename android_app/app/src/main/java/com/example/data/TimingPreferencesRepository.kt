package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.TimeUnitOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.shutterDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shutterlink_preferences",
)

data class SavedTimingConfig(
    val onTime: String = "2.5",
    val offTime: String = "5.0",
    val unit: TimeUnitOption = TimeUnitOption.SECONDS,
)

interface TimingPreferencesRepository {
    val timingConfigFlow: Flow<SavedTimingConfig>
    suspend fun saveTimingConfig(onTime: String, offTime: String, unit: TimeUnitOption)
}

class DataStoreTimingPreferencesRepository(
    private val context: Context,
) : TimingPreferencesRepository {

    override val timingConfigFlow: Flow<SavedTimingConfig> =
        context.shutterDataStore.data.map { prefs ->
            val onTime = prefs[KEY_ON_TIME] ?: "2.5"
            val offTime = prefs[KEY_OFF_TIME] ?: "5.0"
            val unitSymbol = prefs[KEY_TIME_UNIT]
            val unit = TimeUnitOption.entries.find { it.symbol == unitSymbol }
                ?: TimeUnitOption.SECONDS
            SavedTimingConfig(onTime = onTime, offTime = offTime, unit = unit)
        }

    override suspend fun saveTimingConfig(
        onTime: String,
        offTime: String,
        unit: TimeUnitOption,
    ) {
        context.shutterDataStore.edit { prefs ->
            prefs[KEY_ON_TIME] = onTime
            prefs[KEY_OFF_TIME] = offTime
            prefs[KEY_TIME_UNIT] = unit.symbol
        }
    }

    private companion object {
        val KEY_ON_TIME = stringPreferencesKey("on_time")
        val KEY_OFF_TIME = stringPreferencesKey("off_time")
        val KEY_TIME_UNIT = stringPreferencesKey("time_unit")
    }
}
