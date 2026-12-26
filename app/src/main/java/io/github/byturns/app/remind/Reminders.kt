package io.github.byturns.app.remind

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.os.UserManager
import androidx.core.content.edit
import io.github.byturns.app.ByturnsApp
import io.github.byturns.app.MainActivity
import io.github.byturns.app.R
import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.Store
import io.github.byturns.app.data.isSet
import io.github.byturns.app.ui.isRoutine
import io.github.byturns.app.ui.prompt
import io.github.byturns.app.ui.shortDate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate

/** What the phone lets reminders do. */
data class Allowed(val notifications: Boolean, val exact: Boolean, val battery: Boolean) { val all get() = notifications && exact && battery }

/**
 * Shows reminders when they are due.
 *
 * Only one alarm is set at a time, for the next reminder. When it goes off, everything due since the last look is shown
 * and the next alarm is set. So nothing is lost if the phone was off, and there is no list of alarms to keep in step.
 */
class Reminders(private val context: Context, private val store: Store) {
    private val saved = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val alarm = ReminderAlarm(context)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val oneAtATime = Mutex()

    fun allowed() = Allowed(
        notifications.areNotificationsEnabled(), alarm.exact,
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
    )

    /** Each question is only asked once. The answers can be changed in Settings. */
    fun firstTimeAsking(question: String) = !saved.getBoolean("asked_$question", false).also { saved.edit { putBoolean("asked_$question", true) } }

    /** Call when the alarm goes off, when the phone starts or its clock changes, and after any change to the lists. */
    suspend fun refresh() = oneAtATime.withLock {
        val now = store.now()
        val moment = now.toInstant()
        // Never before the first look, and not into the future if the clock was put back.
        val last = minOf(Instant.ofEpochMilli(saved.getLong(LAST, moment.toEpochMilli())), moment)
        val lists = store.lists.checklists().associateBy { it.id }
        val items = store.lists.items().filter { it.reminder.isSet }
        val times = ReminderTimes(store.keeper.engine(), now.zone)

        val passed = items.mapNotNull { times.passed(it, lists.getValue(it.checklistId), last, moment) }
        if (passed.isNotEmpty()) {
            store.bringUpToDate()
            val pauses = store.lists.pauses()
            for (reminder in passed) {
                val outcome = store.history.byId(Occurrence.idFor(reminder.item.id, reminder.due))?.outcome ?: Outcome.OPEN
                val paused = pauses.any { it.checklistId == reminder.list.id && reminder.due >= it.from && (it.to == null || reminder.due <= it.to) }
                if (outcome == Outcome.OPEN && !paused) show(reminder, store.keeper.engine().dayOf(now.toLocalDateTime()))
            }
        }
        takeAwayDone(items.map { it.id }.toSet())
        saved.edit { putLong(LAST, moment.toEpochMilli()) }
        alarm.set(items.mapNotNull { times.next(it, lists.getValue(it.checklistId), moment) }.minOrNull())
    }

    private fun show(reminder: DueReminder, today: LocalDate) {
        if (!notifications.areNotificationsEnabled()) return
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH))
        val tag = "${reminder.item.id}/${reminder.due}"
        val early = reminder.due > today
        val whenDue = when {
            !early -> null
            reminder.due == today.plusDays(1) -> context.getString(R.string.due_tomorrow)
            else -> context.getString(R.string.due_since, shortDate(reminder.due))
        }
        val about = listOfNotNull(whenDue, reminder.item.prompt).joinToString(". ").ifEmpty { reminder.list.name }
        val open = Intent(context, MainActivity::class.java).setAction(tag).putExtra(MainActivity.OPEN_LIST, reminder.list.id)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_check).setColor(TEAL)
            .setContentTitle(reminder.item.text).setContentText(about).setStyle(Notification.BigTextStyle().bigText(about))
            .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).setShowWhen(true).setWhen(reminder.at.toEpochMilli())
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        // A routine is done on its day, so its items can't be ticked before it.
        if (!early || !reminder.list.isRoutine) {
            val done = Intent(context, ReminderReceiver::class.java).setData(Uri.fromParts(DONE, tag, null))
            val tick = PendingIntent.getBroadcast(context, 0, done, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            notification.addAction(Notification.Action.Builder(null, context.getString(R.string.done), tick).build())
        }
        notifications.notify(tag, ID, notification.build())
    }

    /** A reminder goes once its item is ticked, skipped, marked not done or deleted in the app. */
    private suspend fun takeAwayDone(items: Set<String>) {
        for (shown in notifications.activeNotifications) {
            val tag = shown.tag?.takeIf { shown.id == ID } ?: continue
            val item = tag.substringBefore('/')
            val row = store.history.byId(Occurrence.idFor(item, LocalDate.parse(tag.substringAfter('/'))))
            // One whose time ran out stays, as it can still be ticked from here. One marked not done by hand has its answer.
            val answered = row?.outcome == Outcome.NOT_DONE && store.now().toLocalDateTime() < row.periodEnd
            if (item !in items || answered || row?.outcome in setOf(Outcome.DONE, Outcome.SKIPPED, Outcome.PAUSED)) notifications.cancel(tag, ID)
        }
    }

    /** The Done button. */
    suspend fun done(tag: String) {
        val item = tag.substringBefore('/')
        val due = LocalDate.parse(tag.substringAfter('/'))
        store.bringUpToDate()
        val row = store.history.byId(Occurrence.idFor(item, due))
        when {
            row == null -> store.markEarly(item, due)
            row.outcome == Outcome.OPEN || row.outcome == Outcome.NOT_DONE -> store.mark(row.id, Outcome.DONE)
        }
        notifications.cancel(tag, ID)
    }

    companion object {
        const val DONE = "done"
        private const val CHANNEL = "reminders"
        private const val LAST = "last_look"
        private const val ID = 1
        private const val TEAL = 0xff1a696d.toInt()
    }
}

/** The alarm, the Done button, and what Android tells every app: the phone has started, its clock has changed, or the app was updated. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Before the first unlock after a restart, the lists can't be read.
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return ReminderAlarm(context).setAgain(Instant.now())
        val app = context.applicationContext as ByturnsApp
        val done = intent.data?.takeIf { it.scheme == Reminders.DONE }?.schemeSpecificPart
        val pending = goAsync()
        app.scope.launch {
            try {
                if (done != null) app.reminders.done(done)
                app.reminders.refresh()
            } finally {
                pending.finish()
            }
        }
    }
}
