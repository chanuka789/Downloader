package com.chanuka.fitch

import android.app.Application
import com.chanuka.fitch.data.Sessions
import com.chanuka.fitch.work.Jobs
import com.chanuka.fitch.work.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FitchApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        com.chanuka.fitch.engine.PhoneCan.sdk = android.os.Build.VERSION.SDK_INT
        Notifier.channels(this)
        val repo = Repo.get(this)
        // Start the engine early so the popup is quick; first start unpacks Python (a few seconds).
        scope.launch {
            Sessions.cleanCookieFiles(this@FitchApplication)
            repo.engines.cleanInfo()
            // Downloads that were cut off (phone restarted, app stopped) go on by themselves.
            if (repo.db.downloads().waiting() > 0) Jobs.kick(this@FitchApplication)
            runCatching { repo.engines.ensureStarted() }
        }
        Jobs.scheduleEngineUpdates(this, repo.prefs.settings.value.autoUpdateEngine)
    }
}
