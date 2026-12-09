package com.residentsleeper.domain

import android.content.Context
import com.residentsleeper.R
import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.EventType
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WakeWindowCalculationResult(
    val recommendedWakeWindowMinutes: Int,
    val ageSchedule: AgeSleepSchedule,
    val ageWeeks: Int,
    val observedMedianMinutes: Int?,
    val sampleCount: Int,
    val usedHistoricalData: Boolean,
    val medianDeltaMinutes: Int? = null
)

data class WakeWindowState(
    val isSleeping: Boolean,
    val babyAgeWeeks: Int,
    val recommendedWakeWindowMinutes: Int,
    val baseWakeWindowMinutes: Int,
    val wakeStartTime: Long?,
    val wakeDurationMinutes: Long,
    val expectedWakeEndTime: Long?,
    val minutesUntilWakeEnd: Long?,
    val alert10MinTimestamp: Long?,
    val nextSleepCategory: SleepCategory,
    val recommendedSleepDuration: String,
    val recommendationTitle: String,
    val recommendationReason: String,
    val triviaTip: String,
    val napsCompletedToday: Int,
    val targetNapsToday: Int,
    val daySleepAccumulatedMinutes: Long,
    val recommendedSleepDurationMinutes: Int = 60,
    val isAutoWakeWindow: Boolean = true,
    val calculationResult: WakeWindowCalculationResult? = null,
    val isNightWake: Boolean = false,
    val napCapTimeMillis: Long? = null,
    val napCapAlertTimestamp: Long? = null,
    val napCapReason: String? = null
)

object WakeWindowCalculator {

    private fun minuteOfDay(timestamp: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    private fun morningCutoffMinutes(profile: BabyProfile): Int =
        minOf(profile.dayStartHour, 6) * 60

    private fun nightStartMinutes(schedule: AgeSleepSchedule): Int =
        schedule.bedtimeStartHour * 60 + schedule.bedtimeStartMinute - 60

    private fun isInNightPeriod(
        timestamp: Long,
        schedule: AgeSleepSchedule,
        profile: BabyProfile
    ): Boolean {
        val m = minuteOfDay(timestamp)
        return m >= nightStartMinutes(schedule) || m < morningCutoffMinutes(profile)
    }

    private fun crossesMidnight(startTime: Long, endTime: Long): Boolean {
        val c1 = Calendar.getInstance().apply { timeInMillis = startTime }
        val c2 = Calendar.getInstance().apply { timeInMillis = endTime }
        return c1.get(Calendar.YEAR) != c2.get(Calendar.YEAR) ||
            c1.get(Calendar.DAY_OF_YEAR) != c2.get(Calendar.DAY_OF_YEAR)
    }

    private fun isNightSleep(
        event: BabyEvent,
        schedule: AgeSleepSchedule,
        profile: BabyProfile
    ): Boolean {
        if (isInNightPeriod(event.startTime, schedule, profile)) return true
        val end = event.endTime ?: return false
        if (crossesMidnight(event.startTime, end)) return true
        val durationMin = TimeUnit.MILLISECONDS.toMinutes(maxOf(0L, end - event.startTime))
        return durationMin >= 300L
    }

    private fun medianOf(values: List<Int>): Int {
        val sorted = values.sorted()
        return if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        }
    }

    private fun roundToNearest5(value: Int): Int = ((value + 2) / 5) * 5

    private fun formatHours(hours: Float): String {
        return if (hours % 1f == 0f) {
            hours.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", hours).trimEnd('0').trimEnd('.')
        }
    }

    /**
     * Merges consecutive sleep events separated by a brief wake gap (< [maxGapMinutes], default 10 min)
     * into a single continuous sleep block so brief resettling does not split one nap into two.
     */
    fun mergeSplitSleeps(
        sleeps: List<BabyEvent>,
        maxGapMinutes: Long = 10L
    ): List<BabyEvent> {
        val sorted = sleeps
            .filter { it.type == EventType.SLEEP }
            .sortedBy { it.startTime }
        if (sorted.size <= 1) return sorted

        val maxGapMillis = TimeUnit.MINUTES.toMillis(maxGapMinutes)
        val merged = mutableListOf<BabyEvent>()
        var current = sorted.first()

        for (i in 1 until sorted.size) {
            val next = sorted[i]
            val currentEnd = current.endTime
            if (currentEnd != null) {
                val gap = next.startTime - currentEnd
                if (gap in 0L until maxGapMillis) {
                    current = current.copy(endTime = next.endTime)
                    continue
                }
            }
            merged.add(current)
            current = next
        }
        merged.add(current)
        return merged
    }

    fun calculateAgeInWeeks(birthTimestamp: Long, currentTimestamp: Long = System.currentTimeMillis()): Int {
        val diffMillis = maxOf(0L, currentTimestamp - birthTimestamp)
        return (TimeUnit.MILLISECONDS.toDays(diffMillis) / 7).toInt()
    }

    /**
     * Backward-compatible helper for basic age-based wake window calculation.
     */
    fun calculateRecommendedWakeWindow(ageInWeeks: Int): Int {
        val schedule = LittleOnesSleepScheduleDatabase.getScheduleForAge(ageInWeeks)
        return schedule.middayWakeWindowMin
    }

    /**
     * Calculates the optimal wake window based on Little Ones pediatric clinical guidelines and
     * a rolling median of completed daytime wake cycles from the last 7 days, normalized per diurnal slot.
     */
    fun calculateOptimalWakeWindow(
        profile: BabyProfile,
        recentSleepEvents: List<BabyEvent>,
        currentTime: Long = System.currentTimeMillis()
    ): WakeWindowCalculationResult {
        val ageWeeks = calculateAgeInWeeks(profile.birthTimestamp, currentTime)
        val schedule = LittleOnesSleepScheduleDatabase.getScheduleForAge(ageWeeks)

        val sevenDaysAgo = currentTime - TimeUnit.DAYS.toMillis(7)
        val completedSleeps = mergeSplitSleeps(
            recentSleepEvents.filter {
                it.type == EventType.SLEEP && it.startTime >= sevenDaysAgo && it.startTime <= currentTime && it.endTime != null
            }
        )

        val validWakeWindowsMinutes = mutableListOf<Int>()
        val slotDeltas = mutableListOf<Int>()
        val maxRealisticWakeMin = schedule.maxWakeWindowMin + 120

        for (i in 0 until completedSleeps.size - 1) {
            val prevSleep = completedSleeps[i]
            val nextSleep = completedSleeps[i + 1]
            val wakeStart = prevSleep.endTime!!
            val nextSleepStart = nextSleep.startTime

            // Skip nighttime wakings (e.g. brief wakeups for night feeds)
            if (isInNightPeriod(wakeStart, schedule, profile) && isNightSleep(nextSleep, schedule, profile)) {
                continue
            }

            val diffMinutes = TimeUnit.MILLISECONDS.toMinutes(nextSleepStart - wakeStart).toInt()
            if (diffMinutes in 25..maxRealisticWakeMin) {
                val slotRef = when {
                    isNightSleep(prevSleep, schedule, profile) -> schedule.morningWakeWindowMin
                    isNightSleep(nextSleep, schedule, profile) -> schedule.preBedtimeWakeWindowMin
                    else -> schedule.middayWakeWindowMin
                }
                validWakeWindowsMinutes.add(diffMinutes)
                slotDeltas.add(diffMinutes - slotRef)
            }
        }

        if (validWakeWindowsMinutes.size >= 3) {
            val medianMinutes = medianOf(validWakeWindowsMinutes)
            val medianDelta = medianOf(slotDeltas)

            val clamped = (schedule.middayWakeWindowMin + medianDelta)
                .coerceIn(schedule.minWakeWindowMin, schedule.maxWakeWindowMin)
            val rounded = roundToNearest5(clamped)

            return WakeWindowCalculationResult(
                recommendedWakeWindowMinutes = rounded,
                ageSchedule = schedule,
                ageWeeks = ageWeeks,
                observedMedianMinutes = medianMinutes,
                sampleCount = validWakeWindowsMinutes.size,
                usedHistoricalData = true,
                medianDeltaMinutes = medianDelta
            )
        }

        // Insufficient historical data: fall back to normative pediatric baseline for age
        return WakeWindowCalculationResult(
            recommendedWakeWindowMinutes = schedule.middayWakeWindowMin,
            ageSchedule = schedule,
            ageWeeks = ageWeeks,
            observedMedianMinutes = null,
            sampleCount = validWakeWindowsMinutes.size,
            usedHistoricalData = false,
            medianDeltaMinutes = null
        )
    }

    /**
     * Computes the complete dynamic, context-aware wake window state using Little Ones pediatric schedules
     * and personalized historical sleep data.
     */
    fun computeState(
        profile: BabyProfile,
        latestSleep: BabyEvent?,
        ongoingSleep: BabyEvent?,
        currentTime: Long = System.currentTimeMillis(),
        dayEvents: List<BabyEvent> = emptyList(),
        context: Context? = null,
        recentWeekEvents: List<BabyEvent> = emptyList()
    ): WakeWindowState {
        val ageWeeks = calculateAgeInWeeks(profile.birthTimestamp, currentTime)
        val schedule = LittleOnesSleepScheduleDatabase.getScheduleForAge(ageWeeks)
        val trivia = schedule.triviaTips.firstOrNull() ?: LittleOnesSleepScheduleDatabase.getRandomTriviaForAge(ageWeeks)

        val rawSleeps = (recentWeekEvents + dayEvents + listOfNotNull(latestSleep, ongoingSleep))
            .filter { it.type == EventType.SLEEP }
            .distinctBy { Triple(it.startTime, it.endTime, it.type) }
            .sortedBy { it.startTime }
        val allSleeps = mergeSplitSleeps(rawSleeps)

        val twentyHoursAgo = currentTime - TimeUnit.HOURS.toMillis(20)
        val morningWakeSleep = allSleeps.lastOrNull { sleep ->
            val end = sleep.endTime ?: return@lastOrNull false
            end in twentyHoursAgo..currentTime &&
                isNightSleep(sleep, schedule, profile) &&
                !isInNightPeriod(end, schedule, profile)
        }

        val dayAnchor = morningWakeSleep?.endTime ?: Calendar.getInstance().apply {
            timeInMillis = currentTime
            if (get(Calendar.HOUR_OF_DAY) < profile.dayStartHour) {
                add(Calendar.DAY_OF_YEAR, -1)
            }
            set(Calendar.HOUR_OF_DAY, profile.dayStartHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val todaysNaps = allSleeps.filter {
            it.endTime != null &&
                !isNightSleep(it, schedule, profile) &&
                it.startTime >= dayAnchor
        }
        val napsCount = todaysNaps.size
        val daySleepAccumulatedMillis = rawSleeps
            .filter {
                it.endTime != null &&
                    it != ongoingSleep &&
                    !isNightSleep(it, schedule, profile) &&
                    it.startTime >= dayAnchor
            }
            .sumOf {
                val end = it.endTime ?: it.startTime
                maxOf(0L, end - maxOf(it.startTime, dayAnchor))
            }
        val daySleepMinutes = TimeUnit.MILLISECONDS.toMinutes(daySleepAccumulatedMillis)

        val effectiveLatestSleep = latestSleep?.let { latest ->
            allSleeps.lastOrNull { merged ->
                merged.startTime <= latest.startTime &&
                    (merged.endTime == latest.endTime || (merged.endTime != null && latest.endTime != null && merged.endTime >= latest.endTime))
            } ?: latest
        }
        val effectiveOngoingSleep = ongoingSleep?.let { ongoing ->
            allSleeps.lastOrNull { it.endTime == null } ?: ongoing
        }

        val currentMinutesOfDay = minuteOfDay(currentTime)
        val bedtimeStartMinutes = schedule.bedtimeStartHour * 60 + schedule.bedtimeStartMinute

        val isNightWake = ongoingSleep == null &&
            latestSleep != null &&
            latestSleep.endTime != null &&
            isNightSleep(latestSleep, schedule, profile) &&
            isInNightPeriod(currentTime, schedule, profile)

        var nextCategory = when {
            isNightWake -> SleepCategory.BEDTIME
            napsCount >= schedule.targetNapsCount && currentMinutesOfDay >= 16 * 60 -> SleepCategory.BEDTIME
            currentMinutesOfDay >= bedtimeStartMinutes - 60 -> SleepCategory.BEDTIME
            napsCount == 0 -> if (schedule.targetNapsCount == 1) SleepCategory.MIDDAY_NAP else SleepCategory.MORNING_NAP
            napsCount < schedule.targetNapsCount - 1 -> SleepCategory.MIDDAY_NAP
            napsCount == schedule.targetNapsCount - 1 -> when {
                schedule.targetNapsCount >= 3 -> SleepCategory.BRIDGE_CATNAP
                schedule.targetNapsCount == 2 -> SleepCategory.MIDDAY_NAP
                else -> SleepCategory.BEDTIME
            }
            else -> if (currentMinutesOfDay >= 16 * 60 + 30) SleepCategory.BEDTIME else SleepCategory.BRIDGE_CATNAP
        }

        val isAuto = profile.customWakeWindowMinutes == null || profile.customWakeWindowMinutes <= 0
        val calculationResult = if (isAuto) {
            calculateOptimalWakeWindow(profile, allSleeps, currentTime)
        } else {
            null
        }

        fun baseWindowFor(category: SleepCategory): Int {
            return if (!isAuto) {
                profile.customWakeWindowMinutes!!
            } else if (calculationResult != null && calculationResult.usedHistoricalData) {
                val delta = calculationResult.medianDeltaMinutes
                    ?: (calculationResult.recommendedWakeWindowMinutes - schedule.middayWakeWindowMin)
                when (category) {
                    SleepCategory.MORNING_NAP -> (schedule.morningWakeWindowMin + delta).coerceIn(schedule.minWakeWindowMin, schedule.maxWakeWindowMin)
                    SleepCategory.MIDDAY_NAP -> calculationResult.recommendedWakeWindowMinutes
                    SleepCategory.BRIDGE_CATNAP -> (schedule.afternoonWakeWindowMin + delta).coerceIn(schedule.minWakeWindowMin, schedule.maxWakeWindowMin)
                    SleepCategory.BEDTIME -> (schedule.preBedtimeWakeWindowMin + delta).coerceIn(schedule.minWakeWindowMin, schedule.maxWakeWindowMin)
                }
            } else {
                when (category) {
                    SleepCategory.MORNING_NAP -> schedule.morningWakeWindowMin
                    SleepCategory.MIDDAY_NAP -> schedule.middayWakeWindowMin
                    SleepCategory.BRIDGE_CATNAP -> schedule.afternoonWakeWindowMin
                    SleepCategory.BEDTIME -> schedule.preBedtimeWakeWindowMin
                }
            }
        }

        val lastNapDurationMinutes = effectiveLatestSleep?.let {
            if (isNightSleep(it, schedule, profile)) {
                0L
            } else {
                val end = it.endTime ?: it.startTime
                TimeUnit.MILLISECONDS.toMinutes(maxOf(0L, end - it.startTime))
            }
        } ?: 0L

        fun computeAdjustmentAndReason(category: SleepCategory, base: Int): Pair<Int, String> {
            if (!isAuto) {
                val customReason = if (context != null) {
                    context.getString(R.string.rec_reason_custom_window, profile.customWakeWindowMinutes)
                } else {
                    "Using custom wake window setting (${profile.customWakeWindowMinutes}m)."
                }
                return base to customReason
            }

            val targetDaySleepMinutes = (schedule.totalDaySleepTargetHours * 60).toInt()
            val sleepDeficitMinutes = targetDaySleepMinutes - daySleepMinutes.toInt()
            val deficitThreshold = maxOf(30, (targetDaySleepMinutes * 0.15f).toInt())

            if (category == SleepCategory.BEDTIME && sleepDeficitMinutes >= deficitThreshold) {
                val reduction = roundToNearest5((base * 0.125f).toInt()).coerceAtLeast(10)
                val adjusted = maxOf(schedule.minWakeWindowMin, base - reduction)
                val targetHoursStr = formatHours(schedule.totalDaySleepTargetHours)
                val msg = if (context != null) {
                    context.getString(R.string.rec_reason_early_bedtime, sleepDeficitMinutes, targetHoursStr)
                } else {
                    "Daytime sleep deficit (${sleepDeficitMinutes}m vs ${targetHoursStr}h target). Earlier bedtime recommended to prevent overtiredness."
                }
                return adjusted to msg
            }

            if (category == SleepCategory.BEDTIME) {
                val bedStart = String.format(Locale.US, "%02d:%02d", schedule.bedtimeStartHour, schedule.bedtimeStartMinute)
                val bedEnd = String.format(Locale.US, "%02d:%02d", schedule.bedtimeEndHour, schedule.bedtimeEndMinute)
                val msg = if (context != null) {
                    context.getString(R.string.rec_reason_bedtime, bedStart, bedEnd)
                } else {
                    "Bedtime window approaching ($bedStart–$bedEnd). Longer wake window builds overnight sleep pressure."
                }
                return base to msg
            }

            if (lastNapDurationMinutes in 1..39) {
                val reduction = (base * 0.20f).toInt()
                val adjusted = maxOf(schedule.minWakeWindowMin, base - reduction)
                val msg = if (context != null) {
                    context.getString(R.string.rec_reason_short_nap, lastNapDurationMinutes, reduction)
                } else {
                    "Last nap was short (${lastNapDurationMinutes}m). Wake window shortened by ${reduction}m to prevent overtiredness."
                }
                return adjusted to msg
            }

            if (lastNapDurationMinutes >= 90) {
                val msg = if (context != null) {
                    context.getString(R.string.rec_reason_restorative_nap, lastNapDurationMinutes)
                } else {
                    "Last nap was restorative (${lastNapDurationMinutes}m). Full age-appropriate wake window supported."
                }
                return base to msg
            }

            val msg = if (context != null) {
                when (category) {
                    SleepCategory.MORNING_NAP -> context.getString(R.string.rec_reason_morning)
                    SleepCategory.MIDDAY_NAP -> context.getString(R.string.rec_reason_midday)
                    SleepCategory.BRIDGE_CATNAP -> context.getString(R.string.rec_reason_bridge)
                    SleepCategory.BEDTIME -> context.getString(R.string.rec_reason_bedtime_final)
                }
            } else {
                when (category) {
                    SleepCategory.MORNING_NAP -> "Morning wake window is naturally shorter as circadian alertness ramps up."
                    SleepCategory.MIDDAY_NAP -> "Midday sleep window builds pressure for the core restorative nap."
                    SleepCategory.BRIDGE_CATNAP -> "Bridge catnap to prevent overtiredness before evening bedtime."
                    SleepCategory.BEDTIME -> "Final wake window before night sleep."
                }
            }
            return base to msg
        }

        var baseWindow = baseWindowFor(nextCategory)
        var (adjustedWindow, reason) = computeAdjustmentAndReason(nextCategory, baseWindow)

        val wakeStart = if (ongoingSleep == null && latestSleep != null) {
            latestSleep.endTime ?: latestSleep.startTime
        } else {
            null
        }

        if (nextCategory == SleepCategory.BEDTIME && isAuto && !isNightWake && wakeStart != null) {
            val projectedBedtimeMillis = wakeStart + TimeUnit.MINUTES.toMillis(adjustedWindow.toLong())
            val projectedEndMin = minuteOfDay(projectedBedtimeMillis)
            if (!crossesMidnight(wakeStart, projectedBedtimeMillis) &&
                projectedEndMin < bedtimeStartMinutes - 90 &&
                projectedEndMin < 17 * 60
            ) {
                nextCategory = SleepCategory.BRIDGE_CATNAP
                baseWindow = baseWindowFor(SleepCategory.BRIDGE_CATNAP)
                val recomputed = computeAdjustmentAndReason(SleepCategory.BRIDGE_CATNAP, baseWindow)
                adjustedWindow = recomputed.first
                reason = recomputed.second
            } else {
                val todayBedtimeEndMillis = Calendar.getInstance().apply {
                    timeInMillis = currentTime
                    set(Calendar.HOUR_OF_DAY, schedule.bedtimeEndHour)
                    set(Calendar.MINUTE, schedule.bedtimeEndMinute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (projectedBedtimeMillis > todayBedtimeEndMillis && wakeStart < todayBedtimeEndMillis) {
                    val minsToBedtimeEnd = TimeUnit.MILLISECONDS.toMinutes(todayBedtimeEndMillis - wakeStart).toInt()
                    adjustedWindow = minsToBedtimeEnd.coerceAtLeast(schedule.minWakeWindowMin)
                }
            }
        }

        // Recommended sleep duration text (computed after any category adjustment)
        val nightHoursStr = formatHours(schedule.totalNightSleepTargetHours)
        val recDurationText = if (context != null) {
            when (nextCategory) {
                SleepCategory.MORNING_NAP -> context.getString(R.string.rec_duration_morning_nap, schedule.morningNapDurationMin)
                SleepCategory.MIDDAY_NAP -> {
                    val h = schedule.middayNapDurationMin / 60
                    val m = schedule.middayNapDurationMin % 60
                    if (m == 0) {
                        context.getString(R.string.rec_duration_midday_nap_hours, h)
                    } else {
                        context.getString(R.string.rec_duration_midday_nap_hours_mins, h, m)
                    }
                }
                SleepCategory.BRIDGE_CATNAP -> context.getString(R.string.rec_duration_bridge_catnap, schedule.catnapDurationMin)
                SleepCategory.BEDTIME -> context.getString(R.string.rec_duration_bedtime, nightHoursStr)
            }
        } else {
            when (nextCategory) {
                SleepCategory.MORNING_NAP -> "${schedule.morningNapDurationMin} min (Morning Nap)"
                SleepCategory.MIDDAY_NAP -> {
                    val h = schedule.middayNapDurationMin / 60
                    val m = schedule.middayNapDurationMin % 60
                    if (m == 0) "$h hours (Core Restorative Nap)" else "${h}h ${m}m (Core Restorative Nap)"
                }
                SleepCategory.BRIDGE_CATNAP -> "${schedule.catnapDurationMin} min (Bridge Catnap — end by 5:00 PM)"
                SleepCategory.BEDTIME -> "$nightHoursStr hours (Overnight Consolidated Sleep)"
            }
        }

        val recTitle = if (context != null) {
            when (nextCategory) {
                SleepCategory.MORNING_NAP -> context.getString(R.string.rec_title_morning_nap)
                SleepCategory.MIDDAY_NAP -> context.getString(R.string.rec_title_midday_nap)
                SleepCategory.BRIDGE_CATNAP -> context.getString(R.string.rec_title_bridge_catnap)
                SleepCategory.BEDTIME -> context.getString(R.string.rec_title_bedtime)
            }
        } else {
            when (nextCategory) {
                SleepCategory.MORNING_NAP -> "Next: Morning Nap"
                SleepCategory.MIDDAY_NAP -> "Next: Restorative Midday Nap"
                SleepCategory.BRIDGE_CATNAP -> "Next: Bridge Catnap"
                SleepCategory.BEDTIME -> "Next: Bedtime Ritual"
            }
        }

        val recDurationMinutes = when (nextCategory) {
            SleepCategory.MORNING_NAP -> schedule.morningNapDurationMin
            SleepCategory.MIDDAY_NAP -> schedule.middayNapDurationMin
            SleepCategory.BRIDGE_CATNAP -> schedule.catnapDurationMin
            SleepCategory.BEDTIME -> (schedule.totalNightSleepTargetHours * 60).toInt()
        }.coerceAtLeast(15)

        if (effectiveOngoingSleep != null) {
            val sleepDurMillis = maxOf(0L, currentTime - effectiveOngoingSleep.startTime)
            val sleepDurMinutes = TimeUnit.MILLISECONDS.toMinutes(sleepDurMillis)
            val ongoingTitle = if (context != null) context.getString(R.string.rec_title_sleep_in_progress) else "Sleep In Progress"
            val ongoingReason = if (context != null) context.getString(R.string.rec_reason_sleep_target, recDurationText) else "Target duration: $recDurationText"

            val isOngoingNightSleep = isNightSleep(effectiveOngoingSleep, schedule, profile) || nextCategory == SleepCategory.BEDTIME
            val napCapTimeMillis: Long?
            val napCapReason: String?
            if (!isOngoingNightSleep) {
                val durationCapMillis = effectiveOngoingSleep.startTime + TimeUnit.MINUTES.toMillis(recDurationMinutes.toLong())
                val fivePmMillis = Calendar.getInstance().apply {
                    timeInMillis = effectiveOngoingSleep.startTime
                    set(Calendar.HOUR_OF_DAY, 17)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                val isCappedBy5Pm = nextCategory == SleepCategory.BRIDGE_CATNAP &&
                    effectiveOngoingSleep.startTime < fivePmMillis &&
                    fivePmMillis < durationCapMillis
                napCapTimeMillis = if (isCappedBy5Pm) fivePmMillis else durationCapMillis
                napCapReason = if (isCappedBy5Pm) {
                    context?.getString(R.string.notif_nap_cap_body_catnap_5pm)
                        ?: "Bridge catnap cap reached (end by 5:00 PM) to protect evening bedtime."
                } else {
                    context?.getString(R.string.notif_nap_cap_body_duration, recDurationText)
                        ?: "Recommended nap duration ($recDurationText) reached. Gently wake baby to protect bedtime sleep pressure."
                }
            } else {
                napCapTimeMillis = null
                napCapReason = null
            }

            return WakeWindowState(
                isSleeping = true,
                babyAgeWeeks = ageWeeks,
                recommendedWakeWindowMinutes = adjustedWindow,
                baseWakeWindowMinutes = baseWindow,
                wakeStartTime = null,
                wakeDurationMinutes = sleepDurMinutes,
                expectedWakeEndTime = null,
                minutesUntilWakeEnd = null,
                alert10MinTimestamp = null,
                nextSleepCategory = nextCategory,
                recommendedSleepDuration = recDurationText,
                recommendationTitle = ongoingTitle,
                recommendationReason = ongoingReason,
                triviaTip = trivia,
                napsCompletedToday = napsCount,
                targetNapsToday = schedule.targetNapsCount,
                daySleepAccumulatedMinutes = daySleepMinutes,
                recommendedSleepDurationMinutes = recDurationMinutes,
                isAutoWakeWindow = isAuto,
                calculationResult = calculationResult,
                isNightWake = false,
                napCapTimeMillis = napCapTimeMillis,
                napCapAlertTimestamp = napCapTimeMillis,
                napCapReason = napCapReason
            )
        }

        if (isNightWake && wakeStart != null) {
            val wakeDurationMinutes = TimeUnit.MILLISECONDS.toMinutes(maxOf(0L, currentTime - wakeStart))
            val nightWakeTitle = if (context != null) context.getString(R.string.rec_title_night_wake) else "Night Waking"
            val nightWakeReason = if (context != null) {
                context.getString(R.string.rec_reason_night_wake)
            } else {
                "Night waking – keep lights dim and calm; settle back to sleep when drowsy. No wake-window countdown at night."
            }
            return WakeWindowState(
                isSleeping = false,
                babyAgeWeeks = ageWeeks,
                recommendedWakeWindowMinutes = adjustedWindow,
                baseWakeWindowMinutes = baseWindow,
                wakeStartTime = wakeStart,
                wakeDurationMinutes = wakeDurationMinutes,
                expectedWakeEndTime = null,
                minutesUntilWakeEnd = null,
                alert10MinTimestamp = null,
                nextSleepCategory = SleepCategory.BEDTIME,
                recommendedSleepDuration = recDurationText,
                recommendationTitle = nightWakeTitle,
                recommendationReason = nightWakeReason,
                triviaTip = trivia,
                napsCompletedToday = napsCount,
                targetNapsToday = schedule.targetNapsCount,
                daySleepAccumulatedMinutes = daySleepMinutes,
                recommendedSleepDurationMinutes = recDurationMinutes,
                isAutoWakeWindow = isAuto,
                calculationResult = calculationResult,
                isNightWake = true
            )
        }

        if (wakeStart == null) {
            return WakeWindowState(
                isSleeping = false,
                babyAgeWeeks = ageWeeks,
                recommendedWakeWindowMinutes = adjustedWindow,
                baseWakeWindowMinutes = baseWindow,
                wakeStartTime = null,
                wakeDurationMinutes = 0L,
                expectedWakeEndTime = null,
                minutesUntilWakeEnd = null,
                alert10MinTimestamp = null,
                nextSleepCategory = nextCategory,
                recommendedSleepDuration = recDurationText,
                recommendationTitle = recTitle,
                recommendationReason = reason,
                triviaTip = trivia,
                napsCompletedToday = napsCount,
                targetNapsToday = schedule.targetNapsCount,
                daySleepAccumulatedMinutes = daySleepMinutes,
                recommendedSleepDurationMinutes = recDurationMinutes,
                isAutoWakeWindow = isAuto,
                calculationResult = calculationResult,
                isNightWake = false
            )
        }

        // Baby is awake during the day with a known wake start
        val wakeDurationMillis = maxOf(0L, currentTime - wakeStart)
        val wakeDurationMinutes = TimeUnit.MILLISECONDS.toMinutes(wakeDurationMillis)

        val expectedWakeEnd = wakeStart + TimeUnit.MINUTES.toMillis(adjustedWindow.toLong())
        val diffToWakeEnd = expectedWakeEnd - currentTime
        val minutesUntilWakeEnd = TimeUnit.MILLISECONDS.toMinutes(diffToWakeEnd)

        val notifyBefore = profile.notifyBeforeMinutes.takeIf { it > 0 } ?: 10
        val alert10MinTimestamp = expectedWakeEnd - TimeUnit.MINUTES.toMillis(notifyBefore.toLong())

        return WakeWindowState(
            isSleeping = false,
            babyAgeWeeks = ageWeeks,
            recommendedWakeWindowMinutes = adjustedWindow,
            baseWakeWindowMinutes = baseWindow,
            wakeStartTime = wakeStart,
            wakeDurationMinutes = wakeDurationMinutes,
            expectedWakeEndTime = expectedWakeEnd,
            minutesUntilWakeEnd = minutesUntilWakeEnd,
            alert10MinTimestamp = alert10MinTimestamp,
            nextSleepCategory = nextCategory,
            recommendedSleepDuration = recDurationText,
            recommendationTitle = recTitle,
            recommendationReason = reason,
            triviaTip = trivia,
            napsCompletedToday = napsCount,
            targetNapsToday = schedule.targetNapsCount,
            daySleepAccumulatedMinutes = daySleepMinutes,
            recommendedSleepDurationMinutes = recDurationMinutes,
            isAutoWakeWindow = isAuto,
            calculationResult = calculationResult,
            isNightWake = false
        )
    }
}
