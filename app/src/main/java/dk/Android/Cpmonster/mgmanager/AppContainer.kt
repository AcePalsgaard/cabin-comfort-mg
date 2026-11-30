package dk.Android.Cpmonster.mgmanager

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dk.Android.Cpmonster.mgmanager.diag.AppLog as Log
import dk.Android.Cpmonster.mgmanager.climate.ClimateSession
import dk.Android.Cpmonster.mgmanager.data.auth.AuthRepository
import dk.Android.Cpmonster.mgmanager.data.db.AppDatabase
import dk.Android.Cpmonster.mgmanager.data.profile.ProfileRepository
import dk.Android.Cpmonster.mgmanager.data.repository.SettingsRepositoryImpl
import dk.Android.Cpmonster.mgmanager.data.repository.dataStore
import dk.Android.Cpmonster.mgmanager.data.vehicle.CarMemory
import dk.Android.Cpmonster.mgmanager.data.vehicle.VehicleRepository
import dk.Android.Cpmonster.mgmanager.demo.DemoCar
import dk.Android.Cpmonster.mgmanager.queue.ChargeAssist
import dk.Android.Cpmonster.mgmanager.queue.CommandQueue
import dk.Android.Cpmonster.mgmanager.queue.JobType
import dk.Android.Cpmonster.mgmanager.queue.ProfileController
import dk.Android.Cpmonster.mgmanager.saic.SaicRegion
import dk.Android.Cpmonster.mgmanager.saic.ServerHealth
import dk.Android.Cpmonster.mgmanager.saic.ServerStatus
import dk.Android.Cpmonster.mgmanager.schedule.Scheduler
import dk.Android.Cpmonster.mgmanager.widget.Widgets
import dk.Android.Cpmonster.mgmanager.work.StatusPollWorker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Simple manual DI. */
class AppContainer(private val context: Context) {
    /**
     * Background work for alarms, widgets and the queue. A failure in one job is logged and
     * never crashes the app (the API and storage can fail; the queue retries on its own).
     */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Log.e("AppContainer", "Background job failed", e) },
    )

    val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val db = AppDatabase.create(context)

    val settings = SettingsRepositoryImpl(context.dataStore)
    val auth = AuthRepository(context, http, settings)
    val vehicle = VehicleRepository(db.vehicle(), CarMemory(context.dataStore))
    val profiles = ProfileRepository(context, db.profiles())
    private val demoCar = DemoCar(vehicle)
    val chargeAssist = ChargeAssist(context.dataStore)

    val queue: CommandQueue = CommandQueue(
        context = context,
        dao = db.jobs(),
        auth = auth,
        vehicle = vehicle,
        scope = scope,
        afterRefresh = { controller.reconcile(it) },
        endSessionQuietly = { controller.abort() },
        demo = demoCar,
        chargeAssist = chargeAssist,
    )

    val controller = ProfileController(context, profiles, vehicle, queue)

    val scheduler = Scheduler(context, context.dataStore, profiles, vehicle, auth, controller)

    /** Called once at startup: everything here runs in the background. */
    fun onAppStart() {
        ClimateSession.createChannels(context)
        scope.launch {
            // Known from the last run: keep them out of the log before any API call.
            dk.Android.Cpmonster.mgmanager.diag.LogScrubber.addSecret(auth.state.first().username)
            vehicle.current()?.vin?.let {
                dk.Android.Cpmonster.mgmanager.diag.LogScrubber.addSecret(it, dk.Android.Cpmonster.mgmanager.saic.SaicCrypto.sha256Hex(it))
            }
            profiles.seedDefaults()
            controller.resume()
            // Alarms are lost on reboot and app updates.
            scheduler.rearm()
            if (auth.isLoggedIn()) {
                queue.enqueue(JobType.REFRESH_STATUS)
            }
            queue.kick()
        }
        StatusPollWorker.schedule(context)
        watchConnectivity()
        // MG's servers back after an outage: send what's waiting right away.
        scope.launch {
            var wasDown = false
            ServerStatus.state.collect { s ->
                val h = s.health
                val failed = h == ServerHealth.DOWN ||
                    h == ServerHealth.OFFLINE
                if (!failed && h != ServerHealth.UNKNOWN && wasDown) queue.retryNow()
                wasDown = failed
            }
        }
        // Home screen widgets follow the active profile, profile names and outside temp.
        scope.launch {
            Widgets.snapshots(this@AppContainer)
                .collect { Widgets.render(context, it) }
        }
    }

    /** Tells ServerStatus whether the phone is online, and retries at once when it comes back. */
    private fun watchConnectivity() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        fun online(n: Network?) = n != null && cm.getNetworkCapabilities(n)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        ServerStatus.setPhoneOnline(online(cm.activeNetwork))
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val wasOffline = !ServerStatus.state.value.phoneOnline
                ServerStatus.setPhoneOnline(true)
                if (wasOffline) scope.launch { queue.retryNow() }
            }
            override fun onLost(network: Network) {
                ServerStatus.setPhoneOnline(false)
            }
        })
    }

    suspend fun onLoggedIn() {
        vehicle.clear()
        queue.enqueue(JobType.REFRESH_STATUS)
    }

    /** Guest mode: try the app with a pretend car. Nothing is sent anywhere. */
    suspend fun startDemo() {
        queue.clear()
        vehicle.clear()
        demoCar.reset()
        auth.startDemo()
        ServerStatus.reset()
        queue.enqueue(JobType.REFRESH_STATUS)
    }

    /** Switch MG server. Credentials belong to one server, so this logs out when it changes. */
    suspend fun changeServer(region: SaicRegion) {
        if (auth.state.first().region == region) return
        if (auth.state.first().let { it.hasCredentials || it.isDemo }) logout()
        auth.setRegion(region)
    }

    suspend fun logout() {
        auth.logout()
        queue.clear()
        // What ChargeAssist changed belongs to this account's car, not the next one.
        chargeAssist.clear()
        profiles.clearActive()
        ClimateSession.cancelAlarms(context)
        ClimateSession.clearAll(context)
        vehicle.clear()
        demoCar.reset()
        ServerStatus.reset()
    }
}

class MGApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Log.init(this)
        container = AppContainer(this)
        container.onAppStart()
    }
}
