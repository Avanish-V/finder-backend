package com.iotabuild.campuscircle.notifications.push.domain.policy

import com.iotabuild.campuscircle.notifications.push.domain.model.NotificationPreferences
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventCategory
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventType

object PushPreferencePolicy {

    fun isAllowed(eventType: PushEventType, preferences: NotificationPreferences): Boolean {
        if (!preferences.pushEnabled) return false
        return when (eventType.category) {
            PushEventCategory.CHAT -> preferences.chatPushEnabled
            PushEventCategory.MATCH -> preferences.matchPushEnabled
            PushEventCategory.COLLAB -> preferences.collabPushEnabled
            PushEventCategory.FEED -> preferences.feedPushEnabled
            PushEventCategory.SYSTEM -> true
        }
    }

    fun parseEventType(raw: String): PushEventType? =
        PushEventType.entries.firstOrNull { it.name == raw }
}
