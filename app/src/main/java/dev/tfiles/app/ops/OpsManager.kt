package dev.tfiles.app.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.tfiles.app.App
import dev.tfiles.app.MainActivity
import dev.tfiles.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class OpState(val title: String, val current: String = "", val done: Long = 0, val total: Long = 0) {
    /** Null while the total isn't known. */
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

/** Runs file operations one at a time, independent of any screen. */
class OpsManager(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<OpState?>(null)
    val state: StateFlow<OpState?> = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.UNLIMITED)
    val messages = _messages.receiveAsFlow()

    private val turn = Mutex()

    @Volatile
    private var running: Job? = null

    fun say(message: String) {
        _messages.trySend(message)
    }

    /** [work] returns what to tell the person when it's done, or null to stay quiet. */
    fun run(title: String, total: () -> Long = { 0L }, onDone: () -> Unit = {}, work: (Progress) -> String?) {
        scope.launch(Dispatchers.IO) {
            turn.withLock {
                val job = launch {
                    _state.value = OpState(title)
                    startService()
                    var done = 0L
                    var shown = 0L
                    var name = ""
                    try {
                        val size = total()
                        val message = work { current, bytes ->
                            ensureActive()
                            done += bytes
                            val now = System.nanoTime()
                            // Small files go by far faster than anyone can read.
                            if (now - shown > 50_000_000L || (current != name && shown == 0L)) {
                                shown = now
                                name = current
                                _state.value = OpState(title, current, done, size)
                            }
                        }
                        message?.let(::say)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        say(e.message ?: "Something went wrong")
                    }
                }
                running = job
                job.join()
                running = null
                _state.value = null
                if (job.isCancelled) say("Cancelled")
                onDone()
            }
        }
    }

    fun cancel() {
        running?.cancel(CancellationException("Cancelled"))
    }

    private fun startService() {
        // Refused when the app is already in the background. The work still runs, just unprotected.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, OpsService::class.java)) }
    }
}

/** Keeps a long copy going, and visible, while another app is open. */
class OpsService : Service() {
    private var watcher: Job? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val app = application as App
        if (intent?.action == ACTION_CANCEL) app.ops.cancel()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "File operations", NotificationManager.IMPORTANCE_LOW),
        )
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION, notification(app.ops.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        }
        if (watcher == null) {
            watcher = app.scope.launch(Dispatchers.Main) {
                // A StateFlow skips values while this waits, which keeps notifications to two a second.
                app.ops.state.collect { state ->
                    if (state == null) {
                        // Does nothing when the next operation has already asked for the service.
                        stopSelf(lastStart)
                    } else {
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state))
                        delay(500)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        watcher?.cancel()
        super.onDestroy()
    }

    private fun notification(state: OpState?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, OpsService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state?.title ?: "Finishing")
            .setContentText(state?.current)
            .setProgress(1000, ((state?.fraction ?: 0f) * 1000).toInt(), state?.fraction == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    private companion object {
        const val CHANNEL = "ops"
        const val NOTIFICATION = 1
        const val ACTION_CANCEL = "cancel"
    }
}
