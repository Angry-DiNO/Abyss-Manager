package com.abyss.manager

import android.app.Application
import com.abyss.manager.data.AbyssRepository
import com.abyss.manager.data.local.PlaybackStore
import com.abyss.manager.data.local.SecureStore
import com.abyss.manager.data.local.SettingsStore
import com.abyss.manager.data.local.UploadStore
import com.abyss.manager.data.network.ApiClient
import com.abyss.manager.upload.Notifier
import com.abyss.manager.upload.UploadManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow

/** Tiny manual dependency graph: no DI framework needed for an app this size. */
class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val secure = SecureStore(app)
    val settings = SettingsStore(app, scope)
    val sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val filesChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val apiClient = ApiClient(settings, secure, sessionExpired)
    val repository = AbyssRepository(app, apiClient, settings, secure)
    val uploadStore = UploadStore(app)
    val playbackStore = PlaybackStore(app)
    val uploadManager = UploadManager(app, repository, uploadStore)
}

class AbyssApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        Notifier.ensureChannels(this)
    }
}
