package app.couchtv.launcher

import android.app.Activity
import android.os.Bundle

/**
 * fork: start an app by its package name, from `couchtv://launch?pkg=org.xbmc.kodi`.
 *
 * Android TV is driven from the remote over the Android TV Remote protocol, which can only open a
 * URI. An app with a scheme of its own (netflix://, nordvpn://) is reachable that way; an app
 * without one is not. `market://launch?id=` is the usual stand-in and this television's Play Store
 * does not answer it, which left Kodi - the app this house uses most - with no way to be started at
 * all, and YouTube TV reachable only through the "open with" chooser, because Sony's HbbTV player
 * claims its web address too.
 *
 * The launcher is already on the television and already owns the `couchtv` scheme, so it can do
 * what the protocol cannot: look the package up and start it. No UI, no task of its own, gone
 * before it is seen.
 */
class LaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pkg = intent?.data?.getQueryParameter("pkg")?.trim()

        // Only a package name, and only one that is installed: both lookups answer null for
        // anything else, so nothing is guessed at and nothing else is started.
        //
        // The leanback entry point first, the ordinary one after it. A television app declares
        // CATEGORY_LEANBACK_LAUNCHER and need not declare CATEGORY_LAUNCHER at all, which is what
        // getLaunchIntentForPackage looks for: Apple TV (the Sony build) has only the leanback one,
        // so asking for the ordinary entry point alone found nothing and the press did nothing.
        if (!pkg.isNullOrEmpty() && Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+").matches(pkg)) {
            val launch = packageManager.getLeanbackLaunchIntentForPackage(pkg)
                ?: packageManager.getLaunchIntentForPackage(pkg)
            launch?.let { startActivity(it) }
        }

        finish()
        overridePendingTransition(0, 0)
    }
}
