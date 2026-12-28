package app.dimmer.greyscale

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** Tells [changed] when Dimmer's own screen comes into use, before it is drawn, and when it is left. */
internal class OwnScreens(private val changed: (Boolean) -> Unit) : Application.ActivityLifecycleCallbacks {
    private val inUse = mutableSetOf<Activity>()

    private fun enter(activity: Activity) {
        inUse += activity
        changed(true)
    }

    private fun leave(activity: Activity) {
        inUse -= activity
        changed(inUse.isNotEmpty())
    }

    override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) = enter(activity)
    override fun onActivityPreStarted(activity: Activity) = enter(activity)
    override fun onActivityPreResumed(activity: Activity) = enter(activity)

    /** Android can report the stop seconds late, but in split screen a paused screen is still in sight. */
    override fun onActivityPaused(activity: Activity) {
        if (!activity.isInMultiWindowMode) leave(activity)
    }

    override fun onActivityStopped(activity: Activity) = leave(activity)
    override fun onActivityDestroyed(activity: Activity) = leave(activity)
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
