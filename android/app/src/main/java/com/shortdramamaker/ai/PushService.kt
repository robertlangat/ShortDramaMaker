package com.shortdramamaker.ai

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.shortdramamaker.ai.core.data.Notifier
import com.shortdramamaker.ai.core.domain.UserRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Receives "your drama is ready" pushes sent by the backend through FCM. */
@AndroidEntryPoint
class PushService : FirebaseMessagingService() {
    @Inject lateinit var users: UserRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        scope.launch { users.registerPushToken(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val n = message.notification ?: return
        Notifier.show(this, message.messageId.hashCode(), n.title ?: "Short Drama Maker", n.body.orEmpty(),
            message.data["project_id"])
    }
}
