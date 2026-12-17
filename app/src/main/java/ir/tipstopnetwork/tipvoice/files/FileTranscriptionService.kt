// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ir.tipstopnetwork.tipvoice.TipVoiceApp
import ir.tipstopnetwork.tipvoice.MainActivity
import ir.tipstopnetwork.tipvoice.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Runs file transcription jobs one after another in the foreground, with a progress notification and a Cancel
 * action. It uses the mediaProcessing type on Android 15 and newer and dataSync before that.
 */
class FileTranscriptionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var worker: Job? = null
    @Volatile private var currentJobId: String? = null
    private var currentRun: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val app = application as TipVoiceApp
        when (intent?.action) {
            ACTION_CANCEL -> {
                val id = intent.getStringExtra(EXTRA_JOB_ID)
                if (id == null || id == currentJobId) currentRun?.cancel()
                else app.fileJobStore.update(id) { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELLED) else it }
                if (worker?.isActive != true) { stopSelfSafely(); return START_NOT_STICKY }
            }
        }
        startForegroundTyped(progressNotification(null))
        if (worker?.isActive != true) worker = scope.launch { drain(app) }
        return START_NOT_STICKY
    }

    private suspend fun drain(app: TipVoiceApp) {
        val store = app.fileJobStore
        val repo = app.settingsRepository
        val settingsNow = { runBlocking { repo.getSettings() } }
        val runner = FileJobRunner(
            store = store,
            decoder = UriJobDecoder(applicationContext),
            engine = ProfileSegmentEngine(settingsNow, repo::loadSecrets, app.onDeviceEngine),
            cleaner = ProfileParagraphCleaner(settingsNow, repo::loadSecrets),
            guardEnabled = repo.getSettings().transcriptGuard,
        )
        while (true) {
            val next = store.jobs.value.lastOrNull { it.status == JobStatus.QUEUED } ?: break
            currentJobId = next.id
            val notifier = scope.launch {
                store.jobs.map { list -> list.firstOrNull { it.id == next.id } }
                    .distinctUntilChanged { a, b -> a?.status == b?.status && a?.doneSegments == b?.doneSegments && ((a?.decodeProgress ?: 0f) * 20).toInt() == ((b?.decodeProgress ?: 0f) * 20).toInt() }
                    .collectLatest { job -> if (job != null) notify(progressNotification(job)) }
            }
            val run = scope.launch { runner.run(next.id) }
            currentRun = run
            run.join()
            notifier.cancel()
            store.get(next.id)?.let { finishedNotification(it) }
            currentJobId = null
        }
        stopSelfSafely()
    }

    private fun stopSelfSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15 caps mediaProcessing/dataSync time; stop cleanly and leave the job resumable.
        currentRun?.cancel()
        stopSelfSafely()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundTyped(n: Notification) {
        when {
            Build.VERSION.SDK_INT >= 35 -> startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun notify(n: Notification) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, n)
    }

    private fun openAppIntent(jobId: String?): PendingIntent = PendingIntent.getActivity(
        this, jobId.hashCode(),
        Intent(this, MainActivity::class.java).setAction(ACTION_OPEN_JOB).putExtra(EXTRA_JOB_ID, jobId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun progressNotification(job: FileJob?): Notification {
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, FileTranscriptionService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = when (job?.status) {
            null, JobStatus.QUEUED -> getString(R.string.files_notif_starting)
            JobStatus.DECODING -> getString(R.string.files_notif_decoding)
            JobStatus.CLEANING -> getString(R.string.files_notif_cleaning)
            else -> getString(R.string.files_notif_progress, job.doneSegments, job.segments.size)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(job?.title ?: getString(R.string.files_notif_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(1000, ((job?.progress ?: 0f) * 1000).toInt(), job == null)
            .setContentIntent(openAppIntent(job?.id))
            .addAction(0, getString(R.string.files_cancel), cancel)
            .build()
    }

    private fun finishedNotification(job: FileJob) {
        val text = when (job.status) {
            JobStatus.DONE -> getString(R.string.files_notif_done)
            JobStatus.CANCELLED -> getString(R.string.files_status_cancelled)
            else -> job.error ?: getString(R.string.files_status_failed)
        }
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(job.title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(job.id))
            .build()
        getSystemService(NotificationManager::class.java)?.notify(job.id.hashCode(), n)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.files_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.files_channel_description)
                setShowBadge(false)
            }
        )
    }

    companion object {
        const val CHANNEL_ID = "tipvoice_files"
        const val NOTIFICATION_ID = 4201
        const val ACTION_RUN = "ir.tipstopnetwork.tipvoice.files.RUN"
        const val ACTION_CANCEL = "ir.tipstopnetwork.tipvoice.files.CANCEL"
        const val ACTION_OPEN_JOB = "ir.tipstopnetwork.tipvoice.files.OPEN_JOB"
        const val EXTRA_JOB_ID = "job_id"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, FileTranscriptionService::class.java).setAction(ACTION_RUN))
        }

        fun cancel(context: Context, jobId: String) {
            context.startService(Intent(context, FileTranscriptionService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_JOB_ID, jobId))
        }
    }
}
