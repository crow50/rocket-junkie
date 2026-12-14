package app.rocketjunkie

import android.app.Application
import app.rocketjunkie.launchlist.HttpLaunchSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettingsStore
import app.rocketjunkie.launchlist.SharedPreferencesLaunchCache
import app.rocketjunkie.launchpage.LaunchPageEnvironment
import app.rocketjunkie.launchpage.SharedPreferencesLaunchDetailCache

/**
 * Builds what the screens depend on. Tests run a subclass (Robolectric's `@Config(application = ...)`)
 * that swaps the network and the clocks for fixtures, so no global state needs swapping back.
 */
open class RocketJunkieApp : Application() {
    private val settings by lazy { LaunchListSettingsStore(this) }

    /** The base URL is the `rocketjunkie.apiBaseUrl` build setting, so a build can point at a fixture server. */
    private val source by lazy {
        HttpLaunchSource(BuildConfig.API_BASE_URL, userAgent = "RocketJunkie/${BuildConfig.VERSION_NAME}")
    }

    /** The Launch list's network, cache, settings and clocks. */
    open fun launchListEnvironment() = LaunchListEnvironment(
        source = source,
        cache = SharedPreferencesLaunchCache(this),
        settings = settings::settings,
    )

    /** The same for a Launch page, which also reads the list's cache to show something at once. */
    open fun launchPageEnvironment() = LaunchPageEnvironment(
        source = source,
        cache = SharedPreferencesLaunchDetailCache(this),
        listCache = SharedPreferencesLaunchCache(this),
        settings = settings::settings,
    )
}
