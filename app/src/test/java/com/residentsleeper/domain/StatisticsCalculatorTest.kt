package com.residentsleeper.domain

import com.google.common.truth.Truth.assertThat
import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import com.residentsleeper.data.model.NursingType
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.TimeUnit

class StatisticsCalculatorTest {

    @Test
    fun calculateDailySummary_aggregatesSleepFeedingAndDiapersAccurately() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis

        // Event 1: Day nap from 10:00 to 11:30 (90 min)
        cal.set(Calendar.HOUR_OF_DAY, 10)
        val nap1Start = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 11)
        cal.set(Calendar.MINUTE, 30)
        val nap1End = cal.timeInMillis

        // Event 2: Day nap from 13:00 to 14:00 (60 min) -> wake window between nap1 and nap2 is 90 min (11:30 to 13:00)
        cal.set(Calendar.HOUR_OF_DAY, 13)
        cal.set(Calendar.MINUTE, 0)
        val nap2Start = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 14)
        val nap2End = cal.timeInMillis

        // Event 3: Nursing (Bottle 120ml) from 11:35 to 11:55 (20 min)
        cal.set(Calendar.HOUR_OF_DAY, 11)
        cal.set(Calendar.MINUTE, 35)
        val feed1Start = cal.timeInMillis
        cal.set(Calendar.MINUTE, 55)
        val feed1End = cal.timeInMillis

        // Event 4: Diaper Pee
        val diaper1 = BabyEvent(type = EventType.DIAPER, startTime = feed1Start, diaperType = DiaperType.PEE)
        // Event 5: Diaper Poo
        val diaper2 = BabyEvent(type = EventType.DIAPER, startTime = nap2End, diaperType = DiaperType.POO)

        val events = listOf(
            BabyEvent(type = EventType.SLEEP, startTime = nap1Start, endTime = nap1End),
            BabyEvent(type = EventType.SLEEP, startTime = nap2Start, endTime = nap2End),
            BabyEvent(type = EventType.NURSING, startTime = feed1Start, endTime = feed1End, nursingType = NursingType.BOTTLE, amountMl = 120),
            diaper1,
            diaper2
        )

        val summary = StatisticsCalculator.calculateDailySummary(dayStart, events)

        assertThat(summary.totalSleepMinutes).isEqualTo(150L) // 90 + 60
        assertThat(summary.napCount).isEqualTo(2)
        assertThat(summary.feedingCount).isEqualTo(1)
        assertThat(summary.totalBottleMl).isEqualTo(120)
        assertThat(summary.totalNursingDurationMinutes).isEqualTo(20L)
        assertThat(summary.diaperPeeCount).isEqualTo(1)
        assertThat(summary.diaperPooCount).isEqualTo(1)
        assertThat(summary.averageWakeWindowMinutes).isEqualTo(90L) // 11:30 to 13:00
    }

    @Test
    fun aggregateSummaries_calculatesDailyAveragesCorrectly() {
        val s1 = DailySummary(
            dateEpochMillis = 1000L,
            totalSleepMinutes = 800L,
            daySleepMinutes = 300L,
            nightSleepMinutes = 500L,
            napCount = 4,
            feedingCount = 8,
            totalNursingDurationMinutes = 160L,
            totalBottleMl = 100,
            diaperPeeCount = 5,
            diaperPooCount = 3,
            averageWakeWindowMinutes = 60L
        )

        val s2 = DailySummary(
            dateEpochMillis = 2000L,
            totalSleepMinutes = 900L,
            daySleepMinutes = 350L,
            nightSleepMinutes = 550L,
            napCount = 4,
            feedingCount = 8,
            totalNursingDurationMinutes = 180L,
            totalBottleMl = 200,
            diaperPeeCount = 7,
            diaperPooCount = 3,
            averageWakeWindowMinutes = 70L
        )

        val agg = StatisticsCalculator.aggregateSummaries("2-Day Average", listOf(s1, s2))

        assertThat(agg.daysCount).isEqualTo(2)
        assertThat(agg.avgTotalSleepMinutesPerDay).isEqualTo(850L) // (800+900)/2
        assertThat(agg.avgDaySleepMinutesPerDay).isEqualTo(325L)
        assertThat(agg.avgNightSleepMinutesPerDay).isEqualTo(525L)
        assertThat(agg.avgFeedingsPerDay).isEqualTo(8.0f)
        assertThat(agg.avgBottleMlPerDay).isEqualTo(150.0f) // (100+200)/2
        assertThat(agg.avgDiaperPeePerDay).isEqualTo(6.0f) // (5+7)/2
        assertThat(agg.avgDiaperPooPerDay).isEqualTo(3.0f)
        assertThat(agg.avgWakeWindowMinutes).isEqualTo(65L) // (60+70)/2
    }

    @Test
    fun calculateDailySummary_withProfile_usesAgeScheduleBedtimeAndDayStartHour() {
        val cal = Calendar.getInstance().apply {
            set(2024, Calendar.OCTOBER, 15, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        // 14-week-old (bedtimeStart = 18:30), dayStartHour = 6
        val profile = BabyProfile(
            birthTimestamp = dayStart - TimeUnit.DAYS.toMillis(14 * 7),
            dayStartHour = 6
        )

        fun at(h: Int, m: Int): Long = Calendar.getInstance().apply {
            set(2024, Calendar.OCTOBER, 15, h, m, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Sleep at 18:35–20:35 (120m): after 18:30 bedtime -> should be night sleep, NOT a nap
        val bedtimeSleep = BabyEvent(type = EventType.SLEEP, startTime = at(18, 35), endTime = at(20, 35))
        // Early morning nap at 06:30–07:00 (30m): after dayStartHour 6 -> should be day sleep
        val earlyNap = BabyEvent(type = EventType.SLEEP, startTime = at(6, 30), endTime = at(7, 0))
        // Night feed at 18:40 -> counted in nightFeedingCount
        val nightFeed = BabyEvent(type = EventType.NURSING, startTime = at(18, 40), endTime = at(18, 55))

        val summary = StatisticsCalculator.calculateDailySummary(dayStart, listOf(earlyNap, bedtimeSleep, nightFeed), profile)

        assertThat(summary.daySleepMinutes).isEqualTo(30L)
        assertThat(summary.nightSleepMinutes).isEqualTo(120L)
        assertThat(summary.napCount).isEqualTo(1)
        assertThat(summary.nightFeedingCount).isEqualTo(1)
    }

    @Test
    fun calculateDailySummary_mergesSplitNapsUnder10Minutes() {
        val dayStart = Calendar.getInstance().apply {
            set(2024, Calendar.OCTOBER, 15, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        fun at(h: Int, m: Int): Long = Calendar.getInstance().apply {
            set(2024, Calendar.OCTOBER, 15, h, m, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Nap 1 split by 5-minute wake gap: 09:00-09:20 and 09:25-09:55 (50m actual sleep)
        val nap1a = BabyEvent(type = EventType.SLEEP, startTime = at(9, 0), endTime = at(9, 20))
        val nap1b = BabyEvent(type = EventType.SLEEP, startTime = at(9, 25), endTime = at(9, 55))
        // Nap 2: 11:55-13:00 (65m), wake window from merged nap1 end (09:55) to nap2 start (11:55) = 120m
        val nap2 = BabyEvent(type = EventType.SLEEP, startTime = at(11, 55), endTime = at(13, 0))

        val summary = StatisticsCalculator.calculateDailySummary(dayStart, listOf(nap1a, nap1b, nap2))

        assertThat(summary.napCount).isEqualTo(2)
        assertThat(summary.daySleepMinutes).isEqualTo(115L) // 20 + 30 + 65
        assertThat(summary.averageWakeWindowMinutes).isEqualTo(120L) // ignores 5m split
    }
}
