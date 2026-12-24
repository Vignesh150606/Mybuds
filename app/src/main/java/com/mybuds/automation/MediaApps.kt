package com.mybuds.automation

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService

/**
 * Android only names the playing app to apps with notification access, so this must exist.
 * It deliberately does nothing with notifications.
 */
class MediaAccessService : NotificationListenerService()

/** Reports which app plays media, if the user has allowed it. */
class MediaApps(private val context: Context, private val onPlaying: (packageName: String) -> Unit) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val watched = HashMap<MediaController, MediaController.Callback>()
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }
    private var started = false

    /** Safe to call again, for when access is granted later. */
    fun start() {
        if (started || !hasAccess(context)) return
        try {
            manager.addOnActiveSessionsChangedListener(listener, component(context))
            started = true
            watch(manager.getActiveSessions(component(context)))
        } catch (_: SecurityException) {
            // Access was taken away between the check and the call.
        }
    }

    fun stop() {
        if (started) manager.removeOnActiveSessionsChangedListener(listener)
        started = false
        watch(emptyList())
    }

    private fun watch(sessions: List<MediaController>) {
        watched.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        watched.clear()
        for (controller in sessions) {
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = report(controller, state)
            }
            controller.registerCallback(callback)
            watched[controller] = callback
            report(controller, controller.playbackState)
        }
    }

    private fun report(controller: MediaController, state: PlaybackState?) {
        if (state?.state == PlaybackState.STATE_PLAYING) onPlaying(controller.packageName)
    }

    companion object {
        fun component(context: Context) = ComponentName(context, MediaAccessService::class.java)

        fun hasAccess(context: Context) = context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(component(context))
    }
}
