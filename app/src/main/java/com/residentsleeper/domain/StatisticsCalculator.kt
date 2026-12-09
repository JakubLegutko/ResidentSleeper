package com.residentsleeper.domain

import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import java.util.Calendar
import java.util.concurrent.TimeUnit

data class DailySummary(
    val dateEpochMillis: Long,
    val totalSleepMinutes: Long,
    val daySleepMinutes: Long,
    val nightSleepMinutes: Long,
    val napCount: Int,
    val feedingCount: Int,
    val totalNursingDurationMinutes: Long,
    val totalBottleMl: Int,
    val diaperPeeCount: Int,
    val diaperPooCount: Int,
    val averageWakeWindowMinutes: Long,
    val nightFeedingCount: Int = 0
)

data class AggregatedReview(
    val title: String,
    val daysCount: Int,
    val avgTotalSleepMinutesPerDay: Long,
    val avgDaySleepMinutesPerDay: Long,
    val avgNightSleepMinutesPerDay: Long,
    val avgNapsPerDay: Float,
    val avgFeedingsPerDay: Float,
    val avgBottleMlPerDay: Float,
    val avgDiaperPeePerDay: Float,
    val avgDiaperPooPerDay: Float,
    val avgWakeWindowMinutes: Long,
    val dailySummaries: List<DailySummary>,
    val avgNightFeedingsPerDay: Float = 0f
)

object StatisticsCalculator {

    /**
     * Determines whether a timestamp falls into night sleep hours.
     * Defaults to 19:00–07:00 when no schedule/profile bounds are supplied.
     */
    fun isNightHour(
        timestamp: Long,
        nightStartMinutes: Int = 19 * 60,
        nightEndMinutes: Int = 7 * 60
    ): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (nightStartMinutes > nightEndMinutes) {
            minuteOfDay >= nightStartMinutes || minuteOfDay < nightEndMinutes
        } else {
            minuteOfDay in nightStartMinutes until nightEndMinutes
        }
    }

    /**
     * Determines whether a timestamp falls into night sleep hours using the baby's
     * age-appropriate bedtime start and configured [BabyProfile.dayStartHour].
     */
    fun isNightHour(timestamp: Long, profile: BabyProfile): Boolean {
        val ageWeeks = WakeWindowCalculator.calculateAgeInWeeks(profile.birthTimestamp, timestamp)
        val schedule = LittleOnesSleepScheduleDatabase.getScheduleForAge(ageWeeks)
        val nightStart = schedule.bedtimeStartHour * 60 + schedule.bedtimeStartMinute
        val nightEnd = profile.dayStartHour * 60
        return isNightHour(timestamp, nightStart, nightEnd)
    }

    /**
     * Calculates the daily summary for a list of events belonging to a 24-hour day.
     * When [profile] is provided, night bounds follow the baby's age schedule bedtime and dayStartHour.
     */
    fun calculateDailySummary(
        dayStartMillis: Long,
        events: List<BabyEvent>,
        profile: BabyProfile? = null
    ): DailySummary {
        val dayEndMillis = dayStartMillis + TimeUnit.HOURS.toMillis(24) - 1

        val (nightStartMinutes, nightEndMinutes) = if (profile != null) {
            val ageWeeks = WakeWindowCalculator.calculateAgeInWeeks(profile.birthTimestamp, dayStartMillis)
            val schedule = LittleOnesSleepScheduleDatabase.getScheduleForAge(ageWeeks)
            (schedule.bedtimeStartHour * 60 + schedule.bedtimeStartMinute) to (profile.dayStartHour * 60)
        } else {
            (19 * 60) to (7 * 60)
        }

        var totalSleepMillis = 0L
        var daySleepMillis = 0L
        var nightSleepMillis = 0L

        var feedingCount = 0
        var nightFeedingCount = 0
        var totalNursingMillis = 0L
        var totalBottleMl = 0

        var peeCount = 0
        var pooCount = 0

        val sleepEvents = mutableListOf<BabyEvent>()

        for (event in events) {
            when (event.type) {
                EventType.SLEEP -> {
                    sleepEvents.add(event)
                    val end = event.endTime ?: System.currentTimeMillis()
                    val clampedStart = maxOf(dayStartMillis, event.startTime)
                    val clampedEnd = minOf(dayEndMillis, end)

                    if (clampedStart < clampedEnd) {
                        val dur = clampedEnd - clampedStart
                        totalSleepMillis += dur

                        if (isNightHour(clampedStart, nightStartMinutes, nightEndMinutes)) {
                            nightSleepMillis += dur
                        } else {
                            daySleepMillis += dur
                        }
                    }
                }
                EventType.NURSING -> {
                    feedingCount++
                    if (isNightHour(event.startTime, nightStartMinutes, nightEndMinutes)) {
                        nightFeedingCount++
                    }
                    val end = event.endTime ?: event.startTime
                    totalNursingMillis += maxOf(0L, end - event.startTime)
                    if (event.amountMl != null) {
                        totalBottleMl += event.amountMl
                    }
                }
                EventType.DIAPER -> {
                    when (event.diaperType) {
                        DiaperType.PEE -> peeCount++
                        DiaperType.POO -> pooCount++
                        DiaperType.BOTH -> {
                            peeCount++
                            pooCount++
                        }
                        null -> peeCount++
                    }
                }
            }
        }

        // Merge brief (<10m) split naps before counting naps and computing wake windows
        val mergedSleep = WakeWindowCalculator.mergeSplitSleeps(sleepEvents)
        val napCount = mergedSleep.count { !isNightHour(it.startTime, nightStartMinutes, nightEndMinutes) }

        // Calculate wake windows between consecutive merged sleep events
        var totalWakeMillis = 0L
        var wakeCount = 0
        for (i in 0 until mergedSleep.size - 1) {
            val currentSleepEnd = mergedSleep[i].endTime ?: mergedSleep[i].startTime
            val nextSleepStart = mergedSleep[i + 1].startTime
            if (nextSleepStart > currentSleepEnd) {
                totalWakeMillis += (nextSleepStart - currentSleepEnd)
                wakeCount++
            }
        }

        val avgWakeMinutes = if (wakeCount > 0) {
            TimeUnit.MILLISECONDS.toMinutes(totalWakeMillis / wakeCount)
        } else 0L

        return DailySummary(
            dateEpochMillis = dayStartMillis,
            totalSleepMinutes = TimeUnit.MILLISECONDS.toMinutes(totalSleepMillis),
            daySleepMinutes = TimeUnit.MILLISECONDS.toMinutes(daySleepMillis),
            nightSleepMinutes = TimeUnit.MILLISECONDS.toMinutes(nightSleepMillis),
            napCount = napCount,
            feedingCount = feedingCount,
            totalNursingDurationMinutes = TimeUnit.MILLISECONDS.toMinutes(totalNursingMillis),
            totalBottleMl = totalBottleMl,
            diaperPeeCount = peeCount,
            diaperPooCount = pooCount,
            averageWakeWindowMinutes = avgWakeMinutes,
            nightFeedingCount = nightFeedingCount
        )
    }

    /**
     * Aggregates a list of DailySummaries (e.g. 7 days for weekly, 30 days for monthly).
     */
    fun aggregateSummaries(title: String, summaries: List<DailySummary>): AggregatedReview {
        if (summaries.isEmpty()) {
            return AggregatedReview(
                title = title,
                daysCount = 0,
                avgTotalSleepMinutesPerDay = 0L,
                avgDaySleepMinutesPerDay = 0L,
                avgNightSleepMinutesPerDay = 0L,
                avgNapsPerDay = 0f,
                avgFeedingsPerDay = 0f,
                avgBottleMlPerDay = 0f,
                avgDiaperPeePerDay = 0f,
                avgDiaperPooPerDay = 0f,
                avgWakeWindowMinutes = 0L,
                dailySummaries = emptyList()
            )
        }

        // Exclude days with missing data from denominators so averages reflect actual logged days
        val daysWithSleep = summaries.filter { it.totalSleepMinutes > 0 }
        val sleepCount = daysWithSleep.size.toFloat()
        val avgTotalSleep = if (sleepCount > 0) (daysWithSleep.sumOf { it.totalSleepMinutes } / sleepCount).toLong() else 0L
        val avgDaySleep = if (sleepCount > 0) (daysWithSleep.sumOf { it.daySleepMinutes } / sleepCount).toLong() else 0L
        val avgNightSleep = if (sleepCount > 0) (daysWithSleep.sumOf { it.nightSleepMinutes } / sleepCount).toLong() else 0L
        val avgNaps = if (sleepCount > 0) daysWithSleep.sumOf { it.napCount } / sleepCount else 0f

        val daysWithFeeds = summaries.filter { it.feedingCount > 0 || it.totalBottleMl > 0 }
        val feedCount = daysWithFeeds.size.toFloat()
        val avgFeeds = if (feedCount > 0) daysWithFeeds.sumOf { it.feedingCount } / feedCount else 0f
        val daysWithBottle = summaries.filter { it.totalBottleMl > 0 }
        val avgBottle = if (daysWithBottle.isNotEmpty()) daysWithBottle.sumOf { it.totalBottleMl } / daysWithBottle.size.toFloat() else 0f

        val daysWithDiapers = summaries.filter { (it.diaperPeeCount + it.diaperPooCount) > 0 }
        val diaperCount = daysWithDiapers.size.toFloat()
        val avgPee = if (diaperCount > 0) daysWithDiapers.sumOf { it.diaperPeeCount } / diaperCount else 0f
        val avgPoo = if (diaperCount > 0) daysWithDiapers.sumOf { it.diaperPooCount } / diaperCount else 0f

        val wakeWins = summaries.filter { it.averageWakeWindowMinutes > 0 }
        val avgWake = if (wakeWins.isNotEmpty()) {
            wakeWins.sumOf { it.averageWakeWindowMinutes } / wakeWins.size
        } else 0L

        return AggregatedReview(
            title = title,
            daysCount = summaries.size,
            avgTotalSleepMinutesPerDay = avgTotalSleep,
            avgDaySleepMinutesPerDay = avgDaySleep,
            avgNightSleepMinutesPerDay = avgNightSleep,
            avgNapsPerDay = avgNaps,
            avgFeedingsPerDay = avgFeeds,
            avgBottleMlPerDay = avgBottle,
            avgDiaperPeePerDay = avgPee,
            avgDiaperPooPerDay = avgPoo,
            avgWakeWindowMinutes = avgWake,
            dailySummaries = summaries
        )
    }
}
