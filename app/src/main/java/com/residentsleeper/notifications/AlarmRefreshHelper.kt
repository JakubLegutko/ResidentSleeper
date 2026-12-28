package com.residentsleeper.notifications

import android.content.Context
import com.residentsleeper.data.local.AppDatabase
import com.residentsleeper.data.model.EventType
import com.residentsleeper.domain.FeedingPredictor
import com.residentsleeper.domain.WakeWindowCalculator
import java.util.concurrent.TimeUnit

/**
 * Recomputes and schedules (or cancels) local wake-window and feeding alarms
 * for the active baby profile. Used on boot and after remote cloud sync updates.
 */
object AlarmRefreshHelper {

    suspend fun refreshAlarmsForActiveProfile(context: Context) {
        val db = AppDatabase.getDatabase(context)
        val profile = db.babyProfileDao().getActiveProfile() ?: return
        if (!profile.enablePushNotifications) {
            BabyAlarmScheduler.cancelWakeWindowAlert(context)
            BabyAlarmScheduler.cancelFeedingAlert(context)
            return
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

        if (!wakeState.isSleeping && wakeState.alert10MinTimestamp != null) {
            val notifTitle = "${profile.name}: ${wakeState.recommendationTitle}"
            val notifBody = "${wakeState.recommendationReason}\n\n💡 Tip: ${wakeState.triviaTip}"
            BabyAlarmScheduler.scheduleWakeWindowAlert(
                context,
                wakeState.alert10MinTimestamp,
                notifTitle,
                notifBody
            )
        } else {
            BabyAlarmScheduler.cancelWakeWindowAlert(context)
        }

        val latestNursing = db.babyEventDao().getLatestEvent(profile.id, EventType.NURSING)
        val ongoingNursing = db.babyEventDao().getOngoingEvent(profile.id, EventType.NURSING)
        val feedState = FeedingPredictor.computeState(
            profile,
            latestNursing,
            ongoingNursing,
            now,
            recentEvents
        )

        val shouldNotifyFeed = !feedState.isNursingNow &&
            feedState.alert10MinTimestamp != null &&
            (!feedState.isOptionalNightFeed || profile.notifyForOptionalNightFeeds)

        if (shouldNotifyFeed) {
            BabyAlarmScheduler.scheduleFeedingAlert(context, feedState.alert10MinTimestamp!!)
        } else {
            BabyAlarmScheduler.cancelFeedingAlert(context)
        }
    }
}
