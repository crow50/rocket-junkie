package app.rocketjunkie

import android.app.Application
import app.rocketjunkie.launchlist.HttpLaunchSource
import app.rocketjunkie.launchlist.LaunchListEnvironment
import app.rocketjunkie.launchlist.LaunchListSettingsStore
import app.rocketjunkie.launchlist.SharedPreferencesLaunchCache

/**
 * Builds what the screens depend on. Tests run a subclass (Robolectric's `@Config(application = ...)`)
 * that swaps the network and the clocks for fixtures, so no global state needs swapping back.
 */
open class RocketJunkieApp : Application() {
    /**
     * The Launch list's network, cache, settings and clocks. The base URL is the
     * `rocketjunkie.apiBaseUrl` build setting, so a build can point at a fixture server.
     */
    open fun launchListEnvironment(): LaunchListEnvironment {
        val settings = LaunchListSettingsStore(this)
        return LaunchListEnvironment(
            source = HttpLaunchSource(BuildConfig.API_BASE_URL, userAgent = "RocketJunkie/${BuildConfig.VERSION_NAME}"),
            cache = SharedPreferencesLaunchCache(this),
            settings = settings::settings,
        )
    }
}
