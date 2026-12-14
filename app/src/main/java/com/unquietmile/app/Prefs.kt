package com.unquietmile.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small settings store. Distances are kept in metres; the UI shows miles. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _dailyGoalM = MutableStateFlow(sp.getFloat("dailyGoalM", 3218.7f)) // 2 mi
    val dailyGoalM: StateFlow<Float> = _dailyGoalM
    fun setDailyGoalM(v: Float) { sp.edit().putFloat("dailyGoalM", v).apply(); _dailyGoalM.value = v }

    private val _weeklyGoalM = MutableStateFlow(sp.getFloat("weeklyGoalM", 16093.4f)) // 10 mi
    val weeklyGoalM: StateFlow<Float> = _weeklyGoalM
    fun setWeeklyGoalM(v: Float) { sp.edit().putFloat("weeklyGoalM", v).apply(); _weeklyGoalM.value = v }

    /** Developer mode: shows simulation tools. Simulated distance never counts as real walking. */
    private val _devMode = MutableStateFlow(sp.getBoolean("devMode", false))
    val devMode: StateFlow<Boolean> = _devMode
    fun setDevMode(v: Boolean) { sp.edit().putBoolean("devMode", v).apply(); _devMode.value = v }

    private fun str(key: String, def: String) = MutableStateFlow(sp.getString(key, def) ?: def)

    /** "expedition" (story comes to you while walking) or "detective" (conversations and puzzles by hand). */
    private val _playMode = str("playMode", "expedition")
    val playMode: StateFlow<String> = _playMode
    fun setPlayMode(v: String) { sp.edit().putString("playMode", v).apply(); _playMode.value = v }

    private val _intensity = str("intensity", "standard")
    val intensity: StateFlow<String> = _intensity
    fun setIntensity(v: String) { sp.edit().putString("intensity", v).apply(); _intensity.value = v }

    private val _investigatorName = str("investigatorName", "")
    val investigatorName: StateFlow<String> = _investigatorName
    fun setInvestigatorName(v: String) { sp.edit().putString("investigatorName", v).apply(); _investigatorName.value = v }

    private val _investigatorAddress = str("investigatorAddress", "Detective")
    val investigatorAddress: StateFlow<String> = _investigatorAddress
    fun setInvestigatorAddress(v: String) { sp.edit().putString("investigatorAddress", v).apply(); _investigatorAddress.value = v }

    /** Read story lines aloud as they arrive. */
    private val _narration = MutableStateFlow(sp.getBoolean("narration", true))
    val narration: StateFlow<Boolean> = _narration
    fun setNarration(v: Boolean) { sp.edit().putBoolean("narration", v).apply(); _narration.value = v }
}
