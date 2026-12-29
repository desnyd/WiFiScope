package com.wifiscope.app

import android.app.Application
import android.content.Context
import com.wifiscope.app.data.DeviceRepository
import com.wifiscope.app.data.Exporter
import com.wifiscope.app.data.HistoryStore
import com.wifiscope.app.data.SettingsRepository
import com.wifiscope.app.data.WifiRepository
import com.wifiscope.app.core.OuiRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual dependency container.
 *
 * Deliberately hand rolled (no Hilt/KSP): the app has six long-lived singletons and keeping the
 * build free of annotation processors makes it trivial to open in any Android Studio version.
 */
class AppContainer(context: Context) {
    val settings: SettingsRepository = SettingsRepository(context)
    val oui: OuiRepository = OuiRepository(context)
    val wifi: WifiRepository = WifiRepository(context, settings, oui)
    val history: HistoryStore = HistoryStore(context, settings)
    val devices: DeviceRepository = DeviceRepository(context, settings, oui)
    val exporter: Exporter = Exporter(context, settings)

    /** Application-limited scope for one-off IO (database import, history persistence). */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        applicationScope.launch(Dispatchers.IO) { oui.ensureLoaded() }
        applicationScope.launch(Dispatchers.IO) { history.load() }
        applicationScope.launch(Dispatchers.IO) { exporter.purgeOldExports() }
    }
}

class WiFiScopeApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    companion object {
        fun from(context: Context): WiFiScopeApp = context.applicationContext as WiFiScopeApp
    }
}
