package moe.shizuku.manager.authorization

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import moe.shizuku.manager.receiver.TemporaryGrantReceiver
import moe.shizuku.manager.utils.pendingBroadcast
import rikka.shizuku.Shizuku

/** How long a grant the user just gave should last; [PERMANENT] keeps the grant until revoked. */
enum class TemporaryGrantDuration(val durationMs: Long?) {
    ONE_MINUTE(60 * 1000L),
    TEN_MINUTES(10 * 60 * 1000L),
    ONE_HOUR(60 * 60 * 1000L),
    ONE_DAY(24 * 60 * 60 * 1000L),
    PERMANENT(null),
}

/** When a grant given at [now] runs out, or null for one that does not. */
internal fun expiryAt(now: Long, duration: TemporaryGrantDuration): Long? =
    duration.durationMs?.let { now + it }

/** The uids whose temporary grant has run out by [now]; a grant runs out at its expiry, not after it. */
internal fun expiredUids(expiries: Map<Int, Long>, now: Long): List<Int> =
    expiries.filterValues { it <= now }.keys.sorted()

/** The next moment an alarm is owed, or null when no temporary grant is outstanding. */
internal fun nextExpiry(expiries: Map<Int, Long>): Long? = expiries.values.minOrNull()

/** Whole minutes left, rounded up so a grant with seconds to run does not read as already gone. */
internal fun remainingMinutes(expiry: Long, now: Long): Long {
    val leftMs = expiry - now
    if (leftMs <= 0) return 0
    return (leftMs + 60_000L - 1) / 60_000L
}

/**
 * Temporary grants, kept on the manager side: the server only knows a stored grant, so a timed one is a stored
 * grant plus an expiry recorded here, and expiry is this app revoking the stored grant when the time comes. The
 * protocol and the server are untouched, and a permanent grant is exactly what it was before.
 *
 * The expiries live in device-protected storage so the alarm and the boot path can read them before the first
 * unlock. Revoking needs the server, so an expiry that passes while the server is down is not dropped: the record
 * stays, and the sweep that runs when the server next comes up revokes it then. Until that sweep the stored grant
 * is still on the server's books, but with the server down nothing can use it.
 */
object TemporaryGrants {

    private const val PREFERENCES_NAME = "temporary_grants"
    private const val REQUEST_CODE = 9002

    private fun preferences(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** Every outstanding expiry, by uid. */
    fun expiries(context: Context): Map<Int, Long> =
        preferences(context).all.entries.mapNotNull { (key, value) ->
            val uid = key.toIntOrNull() ?: return@mapNotNull null
            val expiry = value as? Long ?: return@mapNotNull null
            uid to expiry
        }.toMap()

    fun expiryFor(context: Context, uid: Int): Long? = expiries(context)[uid]

    /**
     * Records how long [uid]'s grant lasts from [now]. A permanent grant clears any expiry the uid had, so
     * re-granting permanently is also how a temporary grant is made permanent.
     */
    fun record(context: Context, uid: Int, duration: TemporaryGrantDuration, now: Long = System.currentTimeMillis()) {
        val expiry = expiryAt(now, duration)
        preferences(context).edit().apply {
            if (expiry == null) remove(uid.toString()) else putLong(uid.toString(), expiry)
        }.apply()
        scheduleNext(context)
    }

    /** Drops [uid]'s expiry without touching the grant itself; for a grant revoked or made permanent by hand. */
    fun clear(context: Context, uid: Int) {
        preferences(context).edit().remove(uid.toString()).apply()
        scheduleNext(context)
    }

    /**
     * Revokes every grant whose time has come and drops its record. Without the server there is nothing to revoke
     * through, so the records are kept for the sweep at the next server start. Returns how many were revoked.
     */
    // A binder call rethrows whatever the server threw; a failed revoke keeps its record for the next sweep.
    @Suppress("TooGenericExceptionCaught")
    fun sweepExpired(context: Context, now: Long = System.currentTimeMillis()): Int {
        val expired = expiredUids(expiries(context), now)
        if (expired.isEmpty() || Shizuku.binder == null) return 0

        var revoked = 0
        val editor = preferences(context).edit()
        for (uid in expired) {
            val done = runCatching { AuthorizationManager.revoke(uid) }.isSuccess
            if (done) {
                editor.remove(uid.toString())
                revoked++
            }
        }
        editor.apply()
        scheduleNext(context)
        return revoked
    }

    /**
     * Arms one alarm for the next expiry. Exact when the platform allows it, so a ten-minute grant ends in ten
     * minutes; otherwise the inexact idle alarm, which Doze may batch a little late. Re-armed at app start and at
     * boot, because updates and reboots drop alarms.
     */
    fun scheduleNext(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = context.pendingBroadcast(REQUEST_CODE, Intent(context, TemporaryGrantReceiver::class.java))
        val at = nextExpiry(expiries(context))
        if (at == null) {
            manager.cancel(pending)
            return
        }
        // An expiry already past could not be revoked yet (server down, or the binder had not reached this
        // process when the alarm fired). Retry in a minute instead of dropping the alarm, or the grant would
        // outlive its time until the next server start.
        val fireAt = if (at <= System.currentTimeMillis()) System.currentTimeMillis() + 60_000L else at
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            }
        } catch (e: SecurityException) {
            // Exact-alarm access can be withdrawn between the check and the call; the inexact alarm still lands.
            try {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            } catch (_: SecurityException) {
                // Nothing else can schedule the alarm; the expiry record stays for the next sweep.
            }
        }
    }
}
