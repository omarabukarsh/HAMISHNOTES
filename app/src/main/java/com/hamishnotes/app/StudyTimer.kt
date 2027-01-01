package com.hamishnotes.app

import android.app.AlarmManager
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
    /** منبّه النظام عند نهاية المرحلة: يوقظ الجهاز والشاشة مطفأة فيصل التنبيه في وقته. */
    const val A_PHASE = "com.hamishnotes.app.timer.PHASE"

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
        val name = L("انتهاء الجلسة والراحة", "Session and break finished")
        for ((suffix, extra) in listOf("_s" to L(" (صوت فقط)", " (sound only)"), "_v" to L(" (اهتزاز فقط)", " (vibration only)"), "_q" to L(" (بلا صوت)", " (silent)"))) {
            nm.createNotificationChannel(
                NotificationChannel(CH_ALERT + suffix, name + extra, NotificationManager.IMPORTANCE_HIGH).apply {
                    if (suffix == "_v" || suffix == "_q") setSound(null, null)
                    enableVibration(suffix == "_v")
                    if (suffix == "_v") vibrationPattern = longArrayOf(0, 300, 150, 300)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }

    /**
     * قناة التنبيه حسب خياري الصوت والاهتزاز في الإعدادات (لا يمكن تغيير صوت قناة بعد إنشائها،
     * فلكل تركيبة قناة خاصة بها).
     */
    private fun alertChannel(): String {
        val c = AppController
        return when {
            c.pomoSound && c.pomoVibrate -> CH_ALERT
            c.pomoSound -> CH_ALERT + "_s"
            c.pomoVibrate -> CH_ALERT + "_v"
            else -> CH_ALERT + "_q"
        }
    }

    private fun legacyDefaults(): Int {
        val c = AppController
        var d = Notification.DEFAULT_LIGHTS
        if (c.pomoSound) d = d or Notification.DEFAULT_SOUND
        if (c.pomoVibrate) d = d or Notification.DEFAULT_VIBRATE
        return d
    }

    /** يضبط منبّه نهاية المرحلة الحالية، أو يلغيه إن توقف المؤقت. */
    private fun alarm(ctx: Context) {
        val c = AppController
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = actionIntent(ctx, A_PHASE)
        am.cancel(pi)
        if (c.pomoPhase == 0 || c.pomoPaused) return
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.pomoEndsAtMs, pi)
        } catch (t: Throwable) {
            try { am.set(AlarmManager.RTC_WAKEUP, c.pomoEndsAtMs, pi) } catch (_: Throwable) {}
        }
    }

    /** يشغّل الخدمة أو يحدّث إشعارها أو يوقفها حسب حالة المؤقت. */
    fun sync(ctx: Context) {
        val c = AppController
        try { alarm(ctx) } catch (_: Throwable) {}
        try {
            if (c.pomoPhase == 0) {
                TimerOverlay.hide(ctx)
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
        if (!c.pomoLiveNotif) {
            // أطفأ المستخدم الإشعار بالعدّ: إشعار بسيط صامت (يحتاجه النظام ليبقى المؤقت يعمل في الخلفية)
            return (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CH_LIVE) else @Suppress("DEPRECATION") Notification.Builder(ctx))
                .setSmallIcon(R.drawable.ph_timer)
                .setContentTitle(L("مؤقت الدراسة يعمل", "Study timer is running"))
                .setContentIntent(openApp(ctx))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build()
        }
        val study = c.pomoPhase == 1
        val paused = c.pomoPaused
        val total = c.pomoPhaseMin * 60_000L
        val left = if (paused) c.pomoLeftMs else (c.pomoEndsAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val title = if (study) L("دراسة · الجلسة ${c.pomoSession}", "Studying · Session {1}", c.pomoSession) else L("راحة", "Break")
        val text = when {
            paused -> L("متوقف مؤقتًا · ${mmss(left)} متبقية", "Paused · {1} left", mmss(left))
            study -> L("بعدها: راحة ${c.breakMin} دقائق", "Next: {1}-minute break", c.breakMin)
            else -> L("بعدها: جلسة ${c.studyMin} دقيقة", "Next: {1}-minute session", c.studyMin)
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
        if (useLiveUpdate()) {
            // Android 16 الأصلي: «تحديث مباشر» يظهر كشريحة في شريط الحالة (يتطلب القالب العام)
            b.addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            if (paused) b.setShortCriticalText(L("متوقف", "Paused"))
        } else {
            // تصميم خاص: واجهات مثل هواوي تخفي العدّ التنازلي والأزرار في القالب العام
            val skipLabel = if (study) L("تخطٍّ", "Skip") else L("تخطّي الراحة", "Skip break")
            val small = timerViews(ctx, R.layout.notif_timer_small, title, text, paused, left, total, null)
            val big = timerViews(ctx, R.layout.notif_timer_big, title, text, paused, left, total, skipLabel)
            b.setStyle(Notification.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
        }
        return b.build()
    }

    /** القالب العام مع «التحديث المباشر» على Android 16 الأصلي فقط؛ غيره يأخذ التصميم الخاص. */
    private fun useLiveUpdate(): Boolean {
        val m = Build.MANUFACTURER.lowercase()
        return Build.VERSION.SDK_INT >= 36 && m != "huawei" && m != "honor"
    }

    private fun timerViews(
        ctx: Context, layout: Int, title: String, sub: String, paused: Boolean, left: Long, total: Long, skipLabel: String?
    ): android.widget.RemoteViews {
        val c = AppController
        val v = android.widget.RemoteViews(ctx.packageName, layout)
        v.setTextViewText(R.id.n_title, if (paused) L("متوقف مؤقتًا · ", "Paused · ") + title else title)
        v.setTextViewText(R.id.n_sub, if (paused) "" else sub)
        if (paused) {
            v.setViewVisibility(R.id.n_chrono, android.view.View.GONE)
            v.setViewVisibility(R.id.n_time, android.view.View.VISIBLE)
            v.setTextViewText(R.id.n_time, mmss(left))
        } else {
            v.setViewVisibility(R.id.n_time, android.view.View.GONE)
            v.setViewVisibility(R.id.n_chrono, android.view.View.VISIBLE)
            // عدّاد حي من النظام نفسه: يعدّ تنازليًا حتى وقت الانتهاء
            val base = android.os.SystemClock.elapsedRealtime() + (c.pomoEndsAtMs - System.currentTimeMillis())
            v.setChronometer(R.id.n_chrono, base, null, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) v.setChronometerCountDown(R.id.n_chrono, true)
        }
        if (layout == R.layout.notif_timer_big) {
            v.setProgressBar(R.id.n_progress, total.toInt().coerceAtLeast(1), (total - left).toInt().coerceIn(0, total.toInt()), false)
        }
        v.setTextViewText(R.id.n_main, if (paused) L("متابعة", "Resume") else L("إيقاف مؤقت", "Pause"))
        v.setOnClickPendingIntent(R.id.n_main, actionIntent(ctx, if (paused) A_RESUME else A_PAUSE))
        v.setTextViewText(R.id.n_end, L("إنهاء", "End"))
        v.setOnClickPendingIntent(R.id.n_end, actionIntent(ctx, A_END))
        if (skipLabel != null) {
            v.setTextViewText(R.id.n_skip, skipLabel)
            v.setOnClickPendingIntent(R.id.n_skip, actionIntent(ctx, A_SKIP))
        }
        return v
    }

    /** تنبيه انتهاء الجلسة أو الراحة: يظهر داخل التطبيق وخارجه بصوت واهتزاز. */
    fun phaseEnded(ctx: Context, studyDone: Boolean) {
        val c = AppController
        try {
            channels(ctx)
            val title = if (studyDone) L("انتهت الجلسة ${c.pomoSession}، استرح ${c.pomoBreakNow} دقائق", "Session {1} finished — take a {2}-minute break", c.pomoSession, c.pomoBreakNow)
            else L("انتهت الراحة، ابدأ الجلسة ${c.pomoSession}", "Break over — start session {1}", c.pomoSession)
            val text = if (studyDone) L("ذاكرت ${c.studyMin} دقيقة", "You studied {1} min", c.studyMin)
            else if (c.pomoAutoNext) L("جلسة دراسة ${c.studyMin} دقيقة بدأت", "A {1}-minute study session has started", c.studyMin)
            else L("اضغط «متابعة» لبدء الجلسة", "Tap Resume to start the session")
            val b = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, alertChannel()) else @Suppress("DEPRECATION") Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(legacyDefaults()))
                .setSmallIcon(R.drawable.ph_timer)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(action(ctx, R.drawable.ph_redo, if (studyDone) L("تخطّي الراحة", "Skip break") else L("تخطٍّ إلى الراحة", "Skip to break"), A_SKIP))
                .addAction(action(ctx, R.drawable.ph_stop, L("إنهاء", "End"), A_END))
            if (!useLiveUpdate()) {
                // تصميم خاص كي يظهر الزرّان مباشرة في واجهات مثل هواوي
                val v = android.widget.RemoteViews(ctx.packageName, R.layout.notif_alert)
                v.setTextViewText(R.id.n_title, title)
                v.setTextViewText(R.id.n_sub, text)
                v.setTextViewText(R.id.n_skip, if (studyDone) L("تخطّي الراحة", "Skip break") else L("تخطٍّ", "Skip"))
                v.setOnClickPendingIntent(R.id.n_skip, actionIntent(ctx, A_SKIP))
                v.setTextViewText(R.id.n_end, L("إنهاء", "End"))
                v.setOnClickPendingIntent(R.id.n_end, actionIntent(ctx, A_END))
                b.setStyle(Notification.DecoratedCustomViewStyle()).setCustomContentView(v).setCustomHeadsUpContentView(v)
            }
            // يختفي وحده قبل نهاية المرحلة التالية
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b.setTimeoutAfter((c.pomoPhaseMin * 60_000L - 5_000L).coerceAtLeast(30_000L))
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
        // التطبيق مغلق (زر في الويدجت أو الإشعار): يُحمَّل ويستعيد المؤقت المحفوظ
        if (!c.ready) c.initialize(context.applicationContext)
        if (c.pomoPhase == 0) {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(StudyTimer.ID_LIVE)
            Widgets.refresh(context, Widgets.Group.TIMER)
            return
        }
        when (intent?.action) {
            StudyTimer.A_PHASE -> c.catchUpPomodoro()
            StudyTimer.A_PAUSE -> c.pausePomodoro()
            StudyTimer.A_RESUME -> c.resumePomodoro()
            StudyTimer.A_SKIP -> { StudyTimer.cancelAlert(context); c.skipPomodoroPhase() }
            StudyTimer.A_END -> { StudyTimer.cancelAlert(context); c.stopPomodoro() }
        }
    }
}
