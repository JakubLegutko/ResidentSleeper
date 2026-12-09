package com.residentsleeper.notifications

import android.content.Context
import com.residentsleeper.R
import com.residentsleeper.data.local.AppDatabase
import com.residentsleeper.data.model.EventType
import com.residentsleeper.domain.FeedingPredictor
import com.residentsleeper.domain.WakeWindowCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Recomputes and reschedules wake-window and feeding alarms for the currently active baby profile.
 * Only the active profile holds scheduled alarms (using fixed request codes in [BabyAlarmScheduler]).
 */
object AlarmRefresher {

    suspend fun refreshAll(context: Context) = withContext(Dispatchers.IO) {
        val db = AppDatabase.getDatabase(context)
        val profile = db.babyProfileDao().getActiveProfile()
        if (profile == null || !profile.enablePushNotifications) {
            BabyAlarmScheduler.cancelWakeWindowAlert(context)
            BabyAlarmScheduler.cancelNapCapAlert(context)
            BabyAlarmScheduler.cancelFeedingAlert(context)
            return@withContext
        }

        val now = System.currentTimeMillis()
        val sevenDaysAgo = now - TimeUnit.DAYS.toMillis(7)
        val recentEvents = db.babyEventDao().getEventsInRangeSync(profile.id, sevenDaysAgo, now)

        val latestSleep = db.babyEventDao().getLatestEvent(profile.id, EventType.SLEEP)
        val ongoingSleep = db.babyEventDao().getOngoingEvent(profile.id, EventType.SLEEP)
        val wakeState = WakeWindowCalculator.computeState(
            profile = profile,
            latestSleep = latestSleep,
            ongoingSleep = ongoingSleep,
            currentTime = now,
            context = context,
            recentWeekEvents = recentEvents
        )

        BabyAlarmScheduler.cancelWakeWindowAlert(context)
        BabyAlarmScheduler.cancelNapCapAlert(context)
        if (!wakeState.isSleeping && wakeState.alert10MinTimestamp != null) {
            val notifTitle = "${profile.name}: ${wakeState.recommendationTitle}"
            val notifBody = "${wakeState.recommendationReason}\n\n💡 Tip: ${wakeState.triviaTip}"
            BabyAlarmScheduler.scheduleWakeWindowAlert(
                context = context,
                triggerTimeMillis = wakeState.alert10MinTimestamp,
                customTitle = notifTitle,
                customBody = notifBody
            )
        } else if (wakeState.isSleeping && wakeState.napCapAlertTimestamp != null) {
            val capTitle = "${profile.name}: ${context.getString(R.string.notif_nap_cap_title)}"
            val capBody = wakeState.napCapReason ?: context.getString(R.string.notif_nap_cap_body)
            BabyAlarmScheduler.scheduleNapCapAlert(
                context = context,
                triggerTimeMillis = wakeState.napCapAlertTimestamp,
                customTitle = capTitle,
                customBody = capBody
            )
        }

        val latestNursing = db.babyEventDao().getLatestEvent(profile.id, EventType.NURSING)
        val ongoingNursing = db.babyEventDao().getOngoingEvent(profile.id, EventType.NURSING)
        val feedState = FeedingPredictor.computeState(
            profile = profile,
            latestNursing = latestNursing,
            ongoingNursing = ongoingNursing,
            currentTime = now,
            recentEvents = recentEvents
        )

        BabyAlarmScheduler.cancelFeedingAlert(context)
        if (!feedState.isNursingNow && feedState.alert10MinTimestamp != null) {
            if (!feedState.isOptionalNightFeed || profile.notifyForOptionalNightFeeds) {
                BabyAlarmScheduler.scheduleFeedingAlert(context, feedState.alert10MinTimestamp)
            }
        }
    }
}
