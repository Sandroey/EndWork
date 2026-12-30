package com.example.mpfor200.agent.session

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Looper
import com.example.mpfor200.MainActivity
import com.example.mpfor200.screens.CameraActivity
import com.example.mpfor200.screens.FeedAiActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.FeedSearchActivity
import com.example.mpfor200.tools.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * The application-process Main Agent runtime. It observes only lifecycle and the existing
 * redacted auth notice. No Activity is retained, no auth restore is initiated, no network
 * job is created, and no Home visibility, conversation turn or public observation is
 * inferred from navigation. Those facts require their future actual UI callbacks.
 */
internal object AndroidMainAgentRuntime {
    @Volatile private var runtime: MainAgentRuntimeBridge? = null

    /** A process-memory wake signal, not conversation data or an authorization state. */
    val changes: StateFlow<Any>? get() = runtime?.changes

    fun install(application: Application) {
        if (!isMainThread() || runtime != null) return
        val bridge = MainAgentRuntimeBridge(
            onOwnerThread = ::isMainThread,
            latestNotice = {
                val notice = UserManager.consentAuthNoticeNow()
                AgentSessionNotice(notice, notice.sequence, notice.terminal)
            }
        )
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                bridge.activityCreated(activity, roleOf(activity))
            }
            override fun onActivityStarted(activity: Activity) { bridge.activityStarted(activity) }
            override fun onActivityResumed(activity: Activity) { bridge.activityResumed(activity) }
            override fun onActivityPaused(activity: Activity) { bridge.activityPaused(activity) }
            override fun onActivityStopped(activity: Activity) { bridge.activityStopped(activity) }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) { bridge.activityDestroyed(activity) }
        })
        runtime = bridge
        // Only a memory notice observer. Re-read the latest actual notice on Main; neither
        // delayed flow delivery nor an old activity can authorize a stale observation.
        // Do not call UserManager.init/fetchProfile or start any model/background work.
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            UserManager.consentAuthNotices.collect { bridge.noticeChanged() }
        }
    }

    /** The real foreground Activity must request its exact current surface; it is not retained. */
    fun foregroundSurface(activity: Activity): MainAgentRuntimeBridge.ForegroundSurface? {
        if (!isMainThread() || activity.isFinishing || activity.isDestroyed) return null
        return runtime?.foregroundSurface(activity)
    }

    private fun isMainThread(): Boolean = Looper.myLooper() === Looper.getMainLooper()

    private fun roleOf(activity: Activity): AgentSessionActivityRole = when (activity) {
        is MainActivity -> AgentSessionActivityRole.HOME
        is FeedAiActivity -> AgentSessionActivityRole.ASSISTANT
        is CameraActivity -> AgentSessionActivityRole.CAMERA
        is FeedSearchActivity -> AgentSessionActivityRole.PUBLIC_LIST
        is FeedPostDetailActivity -> AgentSessionActivityRole.PUBLIC_DETAIL
        else -> AgentSessionActivityRole.OTHER
    }
}
