package com.example.wherewasthis

import android.app.Application
import com.example.wherewasthis.data.ApiClient
import com.example.wherewasthis.data.ServerPrefs

/** Manual dependency injection: one place that builds and owns app-wide singletons. */
class AppContainer(app: Application) {
    val serverPrefs = ServerPrefs(app)
    val api = ApiClient(serverPrefs, app.contentResolver)
}

class WhereWasThisApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
