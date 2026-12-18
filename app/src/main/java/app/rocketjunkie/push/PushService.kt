package app.rocketjunkie.push

import app.rocketjunkie.RocketJunkieApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives what the backend publishes (docs/push.md). FCM starts the app's process for a high-priority
 * data message even when no screen is open, and this hands the message to the app's alerts.
 */
class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        (application as RocketJunkieApp).pushMessages.onMessage(message.data)
    }

    // Messages go to topics, so the phone's registration token is never sent to our server: there is
    // nothing to do when Firebase issues a new one.
}
