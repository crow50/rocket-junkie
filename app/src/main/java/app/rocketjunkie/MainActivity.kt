package app.rocketjunkie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import app.rocketjunkie.placeholder.PlaceholderScreen

class MainActivity : ComponentActivity() {
    companion object {
        /** Id of the Launch whose page to open, set when the user taps an alert. */
        const val EXTRA_LAUNCH_ID = "app.rocketjunkie.LAUNCH_ID"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                PlaceholderScreen()
            }
        }
    }
}
