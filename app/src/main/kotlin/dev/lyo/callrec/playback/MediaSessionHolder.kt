// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.playback

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import dev.lyo.callrec.R
import dev.lyo.callrec.core.L
import dev.lyo.callrec.notify.NotificationChannels
import dev.lyo.callrec.ui.MainActivity

/**
 * Process-wide MediaSession + MediaStyle notification mirroring whichever
 * PlaybackScreen is open. The screen stays the MediaPlayer owner: it calls
 * [attach] with a [PlaybackController], [push] on every state change, and
 * [detach] on dispose. Lock-screen, shade and headset transport commands
 * route back through the controller. Playback deliberately doesn't outlive
 * the screen, so there is no foreground service.
 *
 * Notification buttons go to a receiver registered here rather than
 * androidx's MediaButtonReceiver: that one forwards to a media service, and
 * with none declared it throws and crashes the app on the first tap.
 */
class MediaSessionHolder(private val ctx: Context) {

    private var session: MediaSessionCompat? = null
    private var controller: PlaybackController? = null
    private var notifShown = false
    private var receiverRegistered = false

    private val transportReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val c = controller ?: return
            when (intent.action) {
                ACTION_SKIP_BACK -> c.skipBack10()
                ACTION_SKIP_FORWARD -> c.skipForward10()
                ACTION_PLAY_PAUSE -> if (c.isPlaying) c.pause() else c.play()
                else -> return
            }
            push()
        }
    }

    fun attach(controller: PlaybackController) {
        this.controller = controller
        val s = session ?: createSession().also { session = it }
        s.isActive = true
        push() // initial metadata + state
    }

    fun detach() {
        controller = null
        session?.isActive = false
        cancelNotification()
    }

    /** Mirror the controller's state into the session and notification. Callers throttle position ticks. */
    fun push() {
        val c = controller ?: return
        val s = session ?: return
        s.setMetadata(buildMetadata(c))
        s.setPlaybackState(buildPlaybackState(c))
        showOrUpdateNotification(s, c)
    }

    private fun createSession(): MediaSessionCompat {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_SKIP_BACK)
                addAction(ACTION_PLAY_PAUSE)
                addAction(ACTION_SKIP_FORWARD)
            }
            ContextCompat.registerReceiver(ctx, transportReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
        val holder = this
        return MediaSessionCompat(ctx, "callrec.playback").apply {
            // The compat session otherwise adopts the manifest
            // MediaButtonReceiver, which crashes without a media service.
            setMediaButtonReceiver(null)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    holder.controller?.play()
                    holder.push()
                }
                override fun onPause() {
                    holder.controller?.pause()
                    holder.push()
                }
                override fun onSeekTo(pos: Long) {
                    holder.controller?.seekTo(pos)
                    holder.push()
                }
                override fun onSkipToPrevious() {
                    holder.controller?.skipBack10()
                    holder.push()
                }
                override fun onSkipToNext() {
                    holder.controller?.skipForward10()
                    holder.push()
                }
                override fun onRewind() {
                    holder.controller?.skipBack10()
                    holder.push()
                }
                override fun onFastForward() {
                    holder.controller?.skipForward10()
                    holder.push()
                }
            })
            setSessionActivity(
                PendingIntent.getActivity(
                    ctx,
                    0,
                    Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
    }

    private fun buildMetadata(c: PlaybackController): MediaMetadataCompat = MediaMetadataCompat.Builder()
        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, c.title)
        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, c.subtitle)
        .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, c.durationMs)
        .build()

    private fun buildPlaybackState(c: PlaybackController): PlaybackStateCompat {
        val state = if (c.isPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_REWIND or
            PlaybackStateCompat.ACTION_FAST_FORWARD
        return PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(state, c.positionMs, c.speed, SystemClock.elapsedRealtime())
            .build()
    }

    private fun showOrUpdateNotification(session: MediaSessionCompat, c: PlaybackController) {
        val nm = ctx.getSystemService<NotificationManager>() ?: return
        val isPlaying = c.isPlaying

        val skipBack = transportIntent(ACTION_SKIP_BACK)
        val skipFwd = transportIntent(ACTION_SKIP_FORWARD)
        val playPause = transportIntent(ACTION_PLAY_PAUSE)

        val notif = NotificationCompat.Builder(ctx, NotificationChannels.ID_PLAYBACK)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(c.title)
            .setContentText(c.subtitle)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(session.controller.sessionActivity)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Dismissible only while paused.
            .setOngoing(isPlaying)
            .addAction(
                android.R.drawable.ic_media_rew,
                ctx.getString(R.string.playback_skip_back),
                skipBack,
            )
            .addAction(
                if (isPlaying) {
                    android.R.drawable.ic_media_pause
                } else {
                    android.R.drawable.ic_media_play
                },
                ctx.getString(if (isPlaying) R.string.playback_pause else R.string.playback_play),
                playPause,
            )
            .addAction(
                android.R.drawable.ic_media_ff,
                ctx.getString(R.string.playback_skip_forward),
                skipFwd,
            )
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()

        runCatching { nm.notify(NOTIF_ID, notif) }
            .onFailure { L.w("Playback", "media notif post failed: ${it.message}") }
        notifShown = true
    }

    private fun transportIntent(action: String): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        action.hashCode(),
        Intent(action).setPackage(ctx.packageName),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancelNotification() {
        if (!notifShown) return
        val nm = ctx.getSystemService<NotificationManager>() ?: return
        nm.cancel(NOTIF_ID)
        notifShown = false
    }

    fun release() {
        controller = null
        cancelNotification()
        session?.isActive = false
        session?.release()
        session = null
        if (receiverRegistered) {
            runCatching { ctx.unregisterReceiver(transportReceiver) }
            receiverRegistered = false
        }
    }

    private companion object {
        const val NOTIF_ID = 0xC412
        const val ACTION_SKIP_BACK = "dev.lyo.callrec.playback.SKIP_BACK"
        const val ACTION_PLAY_PAUSE = "dev.lyo.callrec.playback.PLAY_PAUSE"
        const val ACTION_SKIP_FORWARD = "dev.lyo.callrec.playback.SKIP_FORWARD"
    }
}
