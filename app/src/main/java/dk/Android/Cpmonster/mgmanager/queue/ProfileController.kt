package dk.Android.Cpmonster.mgmanager.queue

import android.content.Context
import dk.Android.Cpmonster.mgmanager.diag.AppLog as Log
import dk.Android.Cpmonster.mgmanager.climate.ClimateSession
import dk.Android.Cpmonster.mgmanager.data.db.Profile
import dk.Android.Cpmonster.mgmanager.data.db.ProfileKind
import dk.Android.Cpmonster.mgmanager.data.db.VehicleState
import dk.Android.Cpmonster.mgmanager.data.profile.ActiveProfile
import dk.Android.Cpmonster.mgmanager.data.profile.ProfileRepository
import dk.Android.Cpmonster.mgmanager.data.vehicle.VehicleRepository
import dk.Android.Cpmonster.mgmanager.saic.CarFeatures
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Turns a profile into queued car commands and runs the session (runs, prompt, notification). */
class ProfileController(
    private val context: Context,
    private val profiles: ProfileRepository,
    private val vehicle: VehicleRepository,
    private val queue: CommandQueue,
) {
    private val lock = Mutex()

    private companion object {
        const val TAG = "ProfileController"
        /**
         * Right after the start the car's cached status may still be from before it was locked.
         * The A/C only starts on a locked car, so an "unlocked" this early is old news.
         */
        const val IN_USE_GRACE_MS = 3 * 60_000L
        /** A session this long past its end missed its alarm: look at the car before sending anything. */
        const val LATE_END_MS = 5 * 60_000L
    }

    suspend fun activate(profile: Profile) = lock.withLock {
        Log.i(TAG, "Start ${profile.name}")
        val previous = profiles.activeNow()?.let { profiles.get(it.id) }
        profiles.setActive(profile.id, profile.runs)
        // Turn off extras the previous profile enabled but this one doesn't.
        if (previous != null && previous.id != profile.id) stopExtras(previous, keep = profile)
        ClimateSession.clearPrompt(context)
        apply(profile)
        sessionChanged()
    }

    /** Profile was edited while running: re-send settings without restarting the session. */
    suspend fun update(profile: Profile) = lock.withLock {
        if (profiles.activeNow()?.id != profile.id) return@withLock
        profiles.setRuns(profile.runs)
        apply(profile)
        sessionChanged()
    }

    suspend fun deactivate() = lock.withLock {
        Log.i(TAG, "Stop")
        val current = profiles.activeNow()?.let { profiles.get(it.id) }
        profiles.clearActive()
        ClimateSession.cancelAlarms(context)
        ClimateSession.clearAll(context)
        queue.enqueue(JobType.CLIMATE, JSONObject().put("stop", true))
        if (current != null) stopExtras(current, keep = null)
        queue.enqueueRestore()
        queue.enqueue(JobType.REFRESH_STATUS)
    }

    /**
     * App started or opened with a session already running: put the notification and alarms
     * back (they're lost when the app is killed, the phone reboots or the user swipes it away).
     */
    suspend fun resume() = lock.withLock {
        val a = profiles.activeNow() ?: return@withLock
        val now = System.currentTimeMillis()
        when {
            // Long over (phone off, app killed): someone may be driving by now. Ask the car
            // first; [reconcile] then ends the session quietly or turns things off.
            now > a.sessionEndsAt + LATE_END_MS -> {
                ClimateSession.cancelAlarms(context)
                ClimateSession.clearAll(context)
                queue.enqueue(JobType.REFRESH_STATUS, live())
            }
            now >= a.runEndsAt -> runEnded()
            else -> sessionChanged()
        }
    }

    /** Alarm: the current run is over – start the next one or finish. */
    suspend fun onRunEnd() = lock.withLock { runEnded() }

    /** Alarm during a run: fetch the car's status, so [reconcile] sees if someone is using the car. */
    suspend fun onCheck() = lock.withLock {
        val a = profiles.activeNow() ?: return@withLock
        ClimateSession.scheduleCheck(context, a)
        queue.enqueue(JobType.REFRESH_STATUS, live())
    }

    private fun live() = JSONObject().put(CommandQueue.LIVE, true)

    private suspend fun runEnded() {
        val a = profiles.activeNow() ?: return
        val p = profiles.get(a.id) ?: return finish(null)
        val now = System.currentTimeMillis()
        if (now < a.runEndsAt - 15_000L) {
            // Stale alarm (session changed meanwhile) – just re-arm.
            ClimateSession.schedule(context, a)
            return
        }
        // Last known status says someone is using the car: send nothing more, not even "off".
        if (inUse(a, vehicle.current())) return endInUse(p)
        if (a.isLastRun || now >= a.sessionEndsAt) {
            // Also covers the app having been dead past the planned end.
            finish(p)
        } else {
            profiles.nextRun()
            ClimateSession.clearPrompt(context)
            // Not tapped by the user: the queue asks the car itself before sending.
            apply(p, live = true)
            sessionChanged()
        }
    }

    /** Alarm: one minute before the last run ends. */
    suspend fun onPrompt() = lock.withLock {
        val a = profiles.activeNow() ?: return@withLock
        if (!a.isLastRun) return@withLock
        profiles.get(a.id)?.let { ClimateSession.showPrompt(context, it) }
    }

    /**
     * The car refuses remote commands: end the session quietly without sending anything
     * (a stop command would be refused too and only extend the block).
     */
    suspend fun abort() = lock.withLock {
        if (profiles.activeNow() == null) return@withLock
        profiles.clearActive()
        ClimateSession.cancelAlarms(context)
        ClimateSession.clearAll(context)
        // Charging is a separate service: put back what ChargeAssist changed (retried if refused).
        queue.enqueueRestore()
    }

    /** "Continue" from the prompt: one more run after the current one. */
    suspend fun continueOneMore() = lock.withLock {
        ClimateSession.clearPrompt(context)
        if (profiles.activeNow() == null) return@withLock
        profiles.addRun()
        sessionChanged()
    }

    private suspend fun finish(p: Profile?) {
        profiles.clearActive()
        ClimateSession.cancelAlarms(context)
        if (p != null) ClimateSession.showFinished(context, p) else ClimateSession.clearAll(context)
        // The car ends the A/C run by itself, but not seats or window heating (field test 26-11-2026:
        // seats and both windows stayed on). Turn everything off, like Stop does – unless the car
        // turns out to be in use (live check first; the queue then drops the rest).
        queue.enqueue(JobType.CLIMATE, live().put("stop", true))
        if (p != null) stopExtras(p, keep = null)
        queue.enqueueRestore()
        queue.enqueue(JobType.REFRESH_STATUS)
    }

    private suspend fun sessionChanged() {
        val a = profiles.activeNow() ?: return
        val p = profiles.get(a.id) ?: return
        ClimateSession.schedule(context, a)
        ClimateSession.showOngoing(context, p, a, vehicle.current()?.interiorTemp)
    }

    private suspend fun apply(profile: Profile, live: Boolean = false) {
        val car = vehicle.features()
        val climate = (if (live) live() else JSONObject())
            .put("tempIdx", car.temperatureIdx(profile.targetTemp))
            .put("chargeAssist", profile.chargeAssist)
        when {
            profile.kind == ProfileKind.COLD && profile.frontDefrost -> climate.put("fan", 5).put("ac", true)
            profile.kind == ProfileKind.WARM -> climate.put("fan", profile.fanSpeed).put("ac", true)
            else -> climate.put("fan", profile.fanSpeed)
        }
        queue.enqueue(JobType.CLIMATE, climate)
        val left = car.seatLevel(profile.seatLeft)
        val right = car.seatLevel(profile.seatRight)
        if (left > 0 || right > 0) {
            queue.enqueue(JobType.SEATS, JSONObject().put("left", left).put("right", right))
        }
        // Not sent when the car says it doesn't have it.
        if (profile.steeringWheel && car.hasSteeringWheelHeat) queue.enqueue(JobType.STEERING_WHEEL, JSONObject().put("on", true))
        if (profile.rearWindow) queue.enqueue(JobType.REAR_WINDOW, JSONObject().put("on", true))
        queue.enqueue(JobType.REFRESH_STATUS)
    }

    private suspend fun stopExtras(old: Profile, keep: Profile?) {
        val hasSeats = vehicle.current()?.features?.hasSeatHeating != false
        if (hasSeats && (old.seatLeft > 0 || old.seatRight > 0) && (keep == null || (keep.seatLeft == 0 && keep.seatRight == 0))) {
            queue.enqueue(JobType.SEATS, JSONObject().put("left", 0).put("right", 0))
        }
        val car = vehicle.features()
        if (old.steeringWheel && keep?.steeringWheel != true && car.hasSteeringWheelHeat) {
            queue.enqueue(JobType.STEERING_WHEEL, JSONObject().put("on", false))
        }
        if (old.rearWindow && keep?.rearWindow != true) {
            queue.enqueue(JobType.REAR_WINDOW, JSONObject().put("on", false))
        }
    }

    private fun inUse(a: ActiveProfile, state: VehicleState?): Boolean =
        state?.carInUse == true && System.currentTimeMillis() - a.activatedAt >= IN_USE_GRACE_MS

    /**
     * Someone unlocked or is driving the car. End the session without sending anything: a stop
     * would turn off the A/C and seats for whoever is in the car, and the car runs its own
     * climate once it's started. Commands not sent yet are dropped; the charge limit is still put back.
     */
    private suspend fun endInUse(p: Profile) {
        Log.i(TAG, "Car is in use: ending ${p.name} without sending more")
        profiles.clearActive()
        ClimateSession.cancelAlarms(context)
        ClimateSession.showInUse(context, p)
        queue.dropCommands()
        queue.enqueueRestore()
    }

    /** New car data: refresh the notification, and clean up if an alarm was missed. */
    suspend fun reconcile(state: VehicleState) = lock.withLock {
        val a = profiles.activeNow() ?: return@withLock
        val p = profiles.get(a.id) ?: return@withLock
        if (inUse(a, state)) return@withLock endInUse(p)
        val now = System.currentTimeMillis()
        if (now > a.sessionEndsAt + LATE_END_MS && state.remoteClimateStatus == 0) {
            finish(p)
            return@withLock
        }
        ClimateSession.showOngoing(context, p, a, state.interiorTemp)
    }
}
