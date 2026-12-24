package com.fatherman.calendaralarm

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.CalendarContract

/**
 * Keeps alarms up to date.
 * Job 1 runs a few seconds after any calendar change (a new event syncs in).
 * Job 2 runs about every 30 minutes as a safety net.
 */
class CalendarJobService : JobService() {

    companion object {
        private const val JOB_CONTENT = 1
        private const val JOB_PERIODIC = 2

        fun arm(context: Context) {
            val ctx = context.applicationContext
            val js = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val component = ComponentName(ctx, CalendarJobService::class.java)

            val content = JobInfo.Builder(JOB_CONTENT, component)
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        CalendarContract.Events.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                    )
                )
                .setTriggerContentUpdateDelay(3000L)
                .setTriggerContentMaxDelay(15000L)
                .build()
            js.schedule(content)

            val alreadyPeriodic = js.allPendingJobs.any { it.id == JOB_PERIODIC }
            if (!alreadyPeriodic) {
                val periodic = JobInfo.Builder(JOB_PERIODIC, component)
                    .setPeriodic(30L * 60L * 1000L)
                    .setPersisted(true)
                    .build()
                js.schedule(periodic)
            }
        }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        val ctx = applicationContext
        Thread {
            try {
                Storage.migrate(ctx)
                if (Scheduler.hasCalendarPermission(ctx)) Scheduler.refresh(ctx) else AlarmEngine.syncSafely(ctx)
                Notices.health(ctx)
                EchoService.remindSignIn(ctx)
            } catch (_: Throwable) {
            }
            // Re-arm the "calendar changed" trigger; it only fires once per schedule.
            try {
                arm(ctx)
            } catch (_: Throwable) {
            }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
