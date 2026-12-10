package moe.shizuku.manager.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread
import moe.shizuku.manager.authorization.TemporaryGrants

/**
 * A temporary grant has run out. The alarm is held by the platform, so this arrives even when the manager's
 * process was killed or frozen; revoking is a binder call, so it happens off the main thread. If the server is
 * down the record is kept and the sweep at its next start revokes the grant then.
 */
class TemporaryGrantReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val pending = goAsync()
        thread(name = "temporary-grant-expiry") {
            try {
                TemporaryGrants.sweepExpired(app)
                // The next expiry, if any, gets its own alarm; sweepExpired already re-armed it, and this
                // covers the server-down case where the sweep left the records alone.
                TemporaryGrants.scheduleNext(app)
            } finally {
                pending.finish()
            }
        }
    }
}
