/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import androidx.datastore.preferences.core.edit
import com.convx.music.constants.AppLanguageKey
import com.convx.music.constants.DisableScreenshotKey
import com.convx.music.constants.IsFirstRunKey
import com.convx.music.constants.SYSTEM_DEFAULT
import com.convx.music.constants.StopMusicOnTaskClearKey
import com.convx.music.db.MusicDatabase
import com.convx.music.di.ValueProvider
import com.convx.music.history.ListenHistoryRepository
import com.convx.music.history.ListenHistorySettingsRepository
import com.convx.music.library.ObservePlaylists
import com.convx.music.playback.DownloadUtil
import com.convx.music.playback.MusicService
import com.convx.music.playback.PlaybackServiceConnector
import com.convx.music.playback.PlayerConnection
import com.convx.music.ui.component.ConvxIntro
import com.convx.music.ui.ios.compat.AppTheme
import com.convx.music.ui.ios.compat.Surface
import com.convx.music.ui.theme.ConvxTheme
import com.convx.music.utils.SyncUtils
import com.convx.music.utils.cachedPreferenceSnapshot
import com.convx.music.utils.dataStore
import com.convx.music.utils.get
import com.convx.music.utils.setAppLocale
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale
import timber.log.Timber
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PLAY_INTRO = "com.convx.music.extra.PLAY_INTRO"
        internal const val ACTION_SEARCH = "com.convx.music.action.SEARCH"
        internal const val ACTION_LIBRARY = "com.convx.music.action.LIBRARY"
    }

    private val database: MusicDatabase by inject()
    private val downloadUtil: DownloadUtil by inject()
    private val syncUtils: SyncUtils by inject()
    private val listenHistoryRepository: ListenHistoryRepository by inject()
    private val listenHistorySettingsRepository: ListenHistorySettingsRepository by inject()
    private val observePlaylists: ObservePlaylists by inject()
    private val listenTogetherManager: com.convx.music.listentogether.ListenTogetherManager by inject()
    private val partyManager: com.convx.music.jam.JamManager by inject()
    private val playbackServiceConnector: PlaybackServiceConnector by inject()

    private var pendingIntent: Intent? = null

    private var playerConnection by mutableStateOf<PlayerConnection?>(null)
    private var activityStarted = false
    private var pendingPlaybackBind: Runnable? = null
    private var playbackBindingRequested = false
    private var firstMainPreDraw = false
    private var firstMainPreDrawRegistered = false
    private var launcherContentCommitted = false
    private var showPrincipalIntro by mutableStateOf(false)
    // Null only while we read the first-run preference on a launcher entry.
    private var needsOnboarding by mutableStateOf<Boolean?>(false)

    override fun onStart() {
        super.onStart()
        activityStarted = true
        schedulePlaybackBindIfReady()
    }

    private fun schedulePlaybackBindIfReady() {
        if (!activityStarted || needsOnboarding != false ||
            playbackBindingRequested || pendingPlaybackBind != null
        ) return
        if (MusicService.isRunning) {
            bindPlaybackService()
        } else {
            // Keep cold playback startup from competing with the original brand animation.
            if (showPrincipalIntro || (!firstMainPreDraw && intent.action == Intent.ACTION_MAIN)) return
            val bind = Runnable {
                pendingPlaybackBind = null
                if (activityStarted && needsOnboarding == false) bindPlaybackService()
            }
            pendingPlaybackBind = bind
            window.decorView.postDelayed(bind, 32L)
        }
    }

    override fun onStop() {
        activityStarted = false
        pendingPlaybackBind?.let(window.decorView::removeCallbacks)
        pendingPlaybackBind = null
        if (playbackBindingRequested) playbackServiceConnector.unbind(this)
        playbackBindingRequested = false
        super.onStop()
    }

    private fun bindPlaybackService() {
        // The service promotes itself when bound, so bind only while this activity is visible.
        playbackBindingRequested = true
        playbackServiceConnector.bind(this, lifecycleScope) { connection ->
            playerConnection = connection
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Handle back navigation here; swiping the task away is handled by the service.
        if (dataStore.get(StopMusicOnTaskClearKey, false) &&
            playerConnection?.isPlaying?.value == true &&
            isFinishing
        ) {
            // onStop already unbound the connection; only stop the service here.
            stopService(Intent(this, MusicService::class.java))
            playerConnection = null
        }
    }

    internal fun takePendingIntent(): Intent? {
        val current = pendingIntent
        pendingIntent = null
        return current
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) {
            // Single-task launcher relaunches can reuse this activity instead of calling onCreate.
            if (needsOnboarding == false) showPrincipalIntro = true
        } else {
            // External intents should reach the app without waiting for a decorative intro.
            finishPrincipalIntro()
            pendingIntent = intent
        }
    }

    private fun finishPrincipalIntro() {
        if (!showPrincipalIntro) return
        showPrincipalIntro = false
        schedulePlaybackBindIfReady()
    }

    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            com.convx.music.ui.component.MenuAnchor.lastDown =
                androidx.compose.ui.geometry.Offset(ev.x, ev.y)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        val fromLauncher = intent.action == Intent.ACTION_MAIN
        showPrincipalIntro = savedInstanceState == null &&
            (fromLauncher || intent.getBooleanExtra(EXTRA_PLAY_INTRO, false))
        if (showPrincipalIntro) {
            // The system splash must disappear immediately behind our own canvas animation.
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        if (fromLauncher) {
            // One launcher activity, including first run. No splash transfer to another window.
            val cached = dataStore.cachedPreferenceSnapshot()
            needsOnboarding = cached?.let { it[IsFirstRunKey] ?: true }
            splashScreen.setKeepOnScreenCondition { !launcherContentCommitted }
            if (needsOnboarding == null) {
                lifecycleScope.launch {
                    needsOnboarding = try {
                        dataStore.data.first()[IsFirstRunKey] ?: true
                    } catch (error: IOException) {
                        Timber.w(error, "Unable to read first-run preference")
                        true
                    }
                    schedulePlaybackBindIfReady()
                }
            }
        }
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_LTR
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val initialLanguage = dataStore[AppLanguageKey] ?: SYSTEM_DEFAULT
            val locale = initialLanguage
                .takeUnless { it == SYSTEM_DEFAULT }
                ?.let { Locale.forLanguageTag(it) }
                ?: Locale.getDefault()
            setAppLocale(this, locale)
            lifecycleScope.launch {
                dataStore.data
                    .map { it[AppLanguageKey] ?: SYSTEM_DEFAULT }
                    .distinctUntilChanged()
                    .collectLatest { language ->
                        if (language != initialLanguage) recreate()
                    }
            }
        }

        lifecycleScope.launch {
            dataStore.data
                .map { it[DisableScreenshotKey] ?: false }
                .distinctUntilChanged()
                .collectLatest {
                    if (it) {
                        window.setFlags(
                            WindowManager.LayoutParams.FLAG_SECURE,
                            WindowManager.LayoutParams.FLAG_SECURE,
                        )
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
        }

        setContent {
            var contentAllowed by remember { mutableStateOf(!showPrincipalIntro) }
            var contentReady by remember { mutableStateOf(false) }

            // Give the inexpensive intro canvas its first frames before creating the home
            // composition. The main UI then loads behind the animation as it always did.
            LaunchedEffect(Unit) {
                if (!contentAllowed) {
                    withFrameNanos { }
                    withFrameNanos { }
                    contentAllowed = true
                }
            }

            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (contentAllowed) {
                    when (needsOnboarding) {
                        null -> Unit
                        true -> ConvxTheme {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                color = AppTheme.colorScheme.background,
                            ) {
                                WelcomePagerScreen(onFinished = {
                                    lifecycleScope.launch {
                                        dataStore.edit { it[IsFirstRunKey] = false }
                                        needsOnboarding = false
                                        schedulePlaybackBindIfReady()
                                    }
                                })
                            }
                            SideEffect {
                                contentReady = true
                                launcherContentCommitted = true
                            }
                        }
                        false -> Box(Modifier.fillMaxSize()) {
                            AppRootContent(
                                activity = this@MainActivity,
                                intentRouter = deepLinkRouter,
                                playerConnection = playerConnection,
                                database = ValueProvider { database },
                                downloadUtil = ValueProvider { downloadUtil },
                                syncUtils = ValueProvider { syncUtils },
                                listenHistoryRepository = ValueProvider { listenHistoryRepository },
                                listenHistorySettingsRepository = ValueProvider { listenHistorySettingsRepository },
                                observePlaylists = observePlaylists,
                            )
                            SideEffect {
                                contentReady = true
                                launcherContentCommitted = true
                                if (!firstMainPreDrawRegistered) {
                                    firstMainPreDrawRegistered = true
                                    window.decorView.doOnPreDraw {
                                        firstMainPreDraw = true
                                        (application as App).reportFirstMainPreDraw()
                                        schedulePlaybackBindIfReady()
                                        window.decorView.post {
                                            android.os.Looper.myQueue().addIdleHandler {
                                                (application as App).initializeAfterFirstDraw()
                                                false
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Restore the ORIGINAL branded circle, double pulse, ripples, spin and zoom.
                // This is real app content, not the launcher/OEM-dependent Android splash icon.
                if (showPrincipalIntro) {
                    ConvxIntro(contentReady = contentReady, onFinished = ::finishPrincipalIntro)
                    SideEffect { launcherContentCommitted = true }
                }
            }
        }
    }

    internal val deepLinkRouter by lazy {
        AppIntentRouter(
            this,
            { playerConnection },
            ValueProvider { listenTogetherManager },
            ValueProvider { partyManager },
        )
    }
}
