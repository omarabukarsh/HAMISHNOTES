// التذكير اليومي على iPad: إشعار محلي متكرر (UNUserNotificationCenter) في وقت التذكير المحفوظ
package com.hamishnotes.app

import android.content.Context
import platform.Foundation.NSDateComponents
import platform.UserNotifications.*

internal object IosReminders {
    private const val ID = "hamish.daily"

    fun schedule(context: Context) {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        center.removePendingNotificationRequestsWithIdentifiers(listOf(ID))
        if (!AppController.reminderOn) return
        val minute = AppController.reminderMinute
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { ok, _ ->
            if (!ok) return@requestAuthorizationWithOptions
            val (title, body) = Reminders.message(context)
            val content = UNMutableNotificationContent().apply { setTitle(title); setBody(body) }
            val comps = NSDateComponents().apply { hour = (minute / 60).toLong(); this.minute = (minute % 60).toLong() }
            val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(comps, true)
            center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(ID, content, trigger), null)
        }
    }
}
