package com.hamishnotes.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * مؤقت الدراسة خارج التطبيق: إشعار دائم بعدّ تنازلي وأزرار (إيقاف مؤقت/متابعة، تخطٍّ، إنهاء)،
 * يظهر في شريط الحالة وعلى شاشة القفل، وتنبيه بصوت واهتزاز عند انتهاء كل جلسة أو راحة.
 * الخدمة تعمل فقط ما دام المؤقت يعمل (أو متوقفًا مؤقتًا)، فيبقى الوقت دقيقًا والتطبيق في الخلفية.
 */
object StudyTimer {
    private const val CH_LIVE = "study_timer"
    private const val CH_ALERT = "study_timer_alert"
    const val ID_LIVE = 72
    private const val ID_ALERT = 73

    const val A_PAUSE = "com.hamishnotes.app.timer.PAUSE"
    const val A_RESUME = "com.hamishnotes.app.timer.RESUME"
    const val A_SKIP = "com.hamishnotes.app.timer.SKIP"
    const val A_END = "com.hamishnotes.app.timer.END"

    /** الخدمة تعمل الآن (فالتحديث يكون بإعادة نشر الإشعار لا بتشغيلها من جديد). */
    @Volatile var serviceRunning = false

    private fun nm(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = nm(ctx)
        nm.createNotificationChannel(
            NotificationChannel(CH_LIVE, L("مؤقت الدراسة", "Study timer"), NotificationManager.IMPORTANCE_LOW).apply {
                description = L("العدّ التنازلي أثناء الجلسة", "Countdown while a session runs")
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, L("انتهاء الجلسة والراحة", "Session and break finished"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = L("تنبيه بصوت واهتزاز عند انتهاء كل جلسة أو راحة", "Sound and vibration when a session or break ends")
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 150, 300)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    /** يشغّل الخدمة أو يحدّث إشعارها أو يوقفها حسب حالة المؤقت. */
    fun sync(ctx: Context) {
        val c = AppController
        try {
            if (c.pomoPhase == 0) {
                ctx.stopService(Intent(ctx, StudyTimerService::class.java))
                nm(ctx).cancel(ID_LIVE)
                return
            }
            channels(ctx)
            if (serviceRunning) nm(ctx).notify(ID_LIVE, build(ctx))
            else ContextCompat.startForegroundService(ctx, Intent(ctx, StudyTimerService::class.java))
        } catch (t: Throwable) {
            // تشغيل الخدمة مرفوض (التطبيق في الخلفية): يكفي الإشعار وحده
            try { nm(ctx).notify(ID_LIVE, build(ctx)) } catch (_: Throwable) {}
        }
    }

    private fun mmss(ms: Long): String {
        val s = (ms + 999) / 1000
        return "%02d:%02d".format(s / 60, s % 60)
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 9, Intent(ctx, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun actionIntent(ctx: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, action.hashCode(), Intent(ctx, TimerActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun action(ctx: Context, icon: Int, label: String, a: String) =
        Notification.Action.Builder(Icon.createWithResource(ctx, icon), label, actionIntent(ctx, a)).build()

    /** الإشعار الدائم: المرحلة، والعدّ التنازلي الحي، وشريط التقدّم، والأزرار. */
    fun build(ctx: Context): Notification {
        val c = AppController
        val study = c.pomoPhase == 1
        val paused = c.pomoPaused
        val total = (if (study) c.studyMin else c.breakMin) * 60_000L
        val left = if (paused) c.pomoLeftMs else (c.pomoEndsAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val title = if (study) L("دراسة · الجلسة ${c.pomoSession}", "Studying · Session ${c.pomoSession}") else L("راحة", "Break")
        val text = when {
            paused -> L("متوقف مؤقتًا · ${mmss(left)} متبقية", "Paused · ${mmss(left)} left")
            study -> L("بعدها: راحة ${c.breakMin} دقائق", "Next: ${c.breakMin}-minute break")
            else -> L("بعدها: جلسة ${c.studyMin} دقيقة", "Next: ${c.studyMin}-minute session")
        }
        val b = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CH_LIVE) else @Suppress("DEPRECATION") Notification.Builder(ctx))
            .setSmallIcon(R.drawable.ph_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(ctx))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setProgress(total.toInt().coerceAtLeast(1), (total - left).toInt().coerceIn(0, total.toInt()), false)
            .addAction(
                if (paused) action(ctx, R.drawable.ph_play, L("متابعة", "Resume"), A_RESUME)
                else action(ctx, R.drawable.ph_pause, L("إيقاف مؤقت", "Pause"), A_PAUSE)
            )
            .addAction(action(ctx, R.drawable.ph_redo, if (study) L("تخطٍّ إلى الراحة", "Skip to break") else L("تخطّي الراحة", "Skip break"), A_SKIP))
            .addAction(action(ctx, R.drawable.ph_stop, L("إنهاء", "End"), A_END))
        if (paused) {
            b.setShowWhen(false)
        } else {
            // عدّ تنازلي يحدّثه النظام كل ثانية دون إعادة نشر الإشعار
            b.setWhen(c.pomoEndsAtMs).setShowWhen(true).setUsesChronometer(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) b.setChronometerCountDown(true)
        }
        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16: «تحديث مباشر» يظهر كشريحة في شريط الحالة
            b.addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            if (paused) b.setShortCriticalText(L("متوقف", "Paused"))
        }
        return b.build()
    }

    /** تنبيه انتهاء الجلسة أو الراحة: يظهر داخل التطبيق وخارجه بصوت واهتزاز. */
    fun phaseEnded(ctx: Context, studyDone: Boolean) {
        val c = AppController
        try {
            channels(ctx)
            val title = if (studyDone) L("انتهت الجلسة ${c.pomoSession}، استرح ${c.breakMin} دقائق", "Session ${c.pomoSession} finished — take a ${c.breakMin}-minute break")
            else L("انتهت الراحة، ابدأ الجلسة ${c.pomoSession}", "Break over — start session ${c.pomoSession}")
            val text = if (studyDone) L("ذاكرت ${c.studyMin} دقيقة", "You studied ${c.studyMin} min")
            else L("جلسة دراسة ${c.studyMin} دقيقة بدأت", "A ${c.studyMin}-minute study session has started")
            val b = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CH_ALERT) else @Suppress("DEPRECATION") Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL))
                .setSmallIcon(R.drawable.ph_timer)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(action(ctx, R.drawable.ph_redo, if (studyDone) L("تخطّي الراحة", "Skip break") else L("تخطٍّ إلى الراحة", "Skip to break"), A_SKIP))
                .addAction(action(ctx, R.drawable.ph_stop, L("إنهاء", "End"), A_END))
            // يختفي وحده قبل نهاية المرحلة التالية
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b.setTimeoutAfter(((if (studyDone) c.breakMin else c.studyMin) * 60_000L - 5_000L).coerceAtLeast(30_000L))
            nm(ctx).notify(ID_ALERT, b.build())
        } catch (_: SecurityException) {
            // إذن الإشعارات مرفوض
        } catch (_: Throwable) {
        }
    }

    fun cancelAlert(ctx: Context) = nm(ctx).cancel(ID_ALERT)
}

/** خدمة في المقدّمة تبقي المؤقت دقيقًا وإشعاره ظاهرًا ما دامت الجلسة قائمة. */
class StudyTimerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = AppController
        if (!c.ready || c.pomoPhase == 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, StudyTimer.ID_LIVE, StudyTimer.build(this), type)
            StudyTimer.serviceRunning = true
        } catch (t: Throwable) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        StudyTimer.serviceRunning = false
        super.onDestroy()
    }
}

/** أزرار الإشعار ونافذة «صورة داخل صورة». */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val c = AppController
        if (!c.ready) {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(StudyTimer.ID_LIVE)
            return
        }
        when (intent?.action) {
            StudyTimer.A_PAUSE -> c.pausePomodoro()
            StudyTimer.A_RESUME -> c.resumePomodoro()
            StudyTimer.A_SKIP -> { StudyTimer.cancelAlert(context); c.skipPomodoroPhase() }
            StudyTimer.A_END -> { StudyTimer.cancelAlert(context); c.stopPomodoro() }
        }
    }
}
