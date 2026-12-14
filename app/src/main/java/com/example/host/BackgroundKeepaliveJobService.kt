package com.example.host

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.example.WiFiLinkApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Play-compliant zero-permission background keepalive job powered by Android JobScheduler.
 * Ensures online presence, Firebase command listeners, and LAN host state recover across
 * Doze windows, reboots, and task removals without requesting REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.
 */
class BackgroundKeepaliveJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeTask: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = applicationContext as? WiFiLinkApplication
        if (app == null) {
            jobFinished(params, false)
            return false
        }
        activeTask?.cancel()
        activeTask = jobScope.launch {
            runCatching {
                app.container.onBackgroundServiceWake(fromForegroundService = false)
                delay(1_200L)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeTask?.cancel()
        return true
    }

    override fun onDestroy() {
        jobScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val JOB_PERIODIC_KEEPALIVE = 49154
        const val JOB_IMMEDIATE_RECOVERY = 49155
        private const val PERIODIC_INTERVAL_MS = 15L * 60L * 1000L

        fun ensurePeriodicScheduled(context: Context): Boolean {
            return runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return false
                val existing = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    scheduler.getPendingJob(JOB_PERIODIC_KEEPALIVE)
                } else {
                    scheduler.allPendingJobs.firstOrNull { it.id == JOB_PERIODIC_KEEPALIVE }
                }
                if (existing != null) return true

                val component = ComponentName(context, BackgroundKeepaliveJobService::class.java)
                val info = JobInfo.Builder(JOB_PERIODIC_KEEPALIVE, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(PERIODIC_INTERVAL_MS)
                    .build()
                scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
            }.getOrDefault(false)
        }

        fun scheduleImmediateRecovery(context: Context): Boolean {
            return runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return false
                val component = ComponentName(context, BackgroundKeepaliveJobService::class.java)
                val info = JobInfo.Builder(JOB_IMMEDIATE_RECOVERY, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(2_500L)
                    .setOverrideDeadline(12_000L)
                    .build()
                scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
            }.getOrDefault(false)
        }

        fun cancelAll(context: Context) {
            runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return
                scheduler.cancel(JOB_PERIODIC_KEEPALIVE)
                scheduler.cancel(JOB_IMMEDIATE_RECOVERY)
            }
        }
    }
}
