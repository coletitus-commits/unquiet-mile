package com.unquietmile.app.ui

import com.unquietmile.app.data.DailyTotal
import com.unquietmile.app.data.Expedition
import com.unquietmile.app.data.ExpeditionStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class Stats(
    val todayM: Double,
    val weekM: Double,
    val lifetimeM: Double,
    val lifetimeSteps: Long,
    val completed: Int,
    val streakDays: Int,
    val activeDays30: Int,
    val bestDayM: Double,
    val bestDay: String,
    val longestM: Double,
    val simulatedM: Double,
) {
    companion object {
        fun compute(days: List<DailyTotal>, expeditions: List<Expedition>, dailyGoalM: Float): Stats {
            val today = LocalDate.now()
            val byDay = days.associateBy { it.day }
            val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val weekM = days.filter { runCatching { !LocalDate.parse(it.day).isBefore(weekStart) }.getOrDefault(false) }.sumOf { it.distanceM }

            // Streak: consecutive days meeting the goal, ending today (or yesterday if today isn't done yet).
            fun met(d: LocalDate) = (byDay[d.toString()]?.distanceM ?: 0.0) >= dailyGoalM
            var cursor = if (met(today)) today else today.minusDays(1)
            var streak = 0
            while (met(cursor)) { streak++; cursor = cursor.minusDays(1) }

            val since = today.minusDays(29)
            val active30 = days.count { d ->
                d.distanceM >= 400 && runCatching { !LocalDate.parse(d.day).isBefore(since) }.getOrDefault(false)
            }
            val best = days.maxByOrNull { it.distanceM }
            return Stats(
                todayM = byDay[today.toString()]?.distanceM ?: 0.0,
                weekM = weekM,
                lifetimeM = days.sumOf { it.distanceM },
                lifetimeSteps = days.sumOf { it.steps },
                completed = expeditions.count { it.status == ExpeditionStatus.FINISHED },
                streakDays = streak,
                activeDays30 = active30,
                bestDayM = best?.distanceM ?: 0.0,
                bestDay = best?.day ?: "",
                longestM = expeditions.maxOfOrNull { it.distanceM } ?: 0.0,
                simulatedM = days.sumOf { it.simulatedM },
            )
        }
    }
}
