package com.example.notifications

import android.util.Log
import com.example.data.KindredRepository
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Handles Firebase Cloud Messaging token refreshes and incoming push notifications
 * for new matches and new real-time chat messages.
 */
class KindredMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
            Log.w(TAG, "FCM service coroutine error", throwable)
        }
    )

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "Refreshed FCM token received")
        runCatching {
            if (FirebaseApp.getApps(applicationContext).isEmpty()) return
            val uid = Firebase.auth.currentUser?.uid
            if (!uid.isNullOrBlank() && token.isNotBlank()) {
                serviceScope.launch {
                    runCatching {
                        val repo = KindredRepository(applicationContext)
                        repo.saveFcmToken(token)
                    }
                }
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        runCatching {
            val data = message.data
            val currentUid = if (FirebaseApp.getApps(applicationContext).isNotEmpty()) {
                runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
            } else {
                null
            }
            val senderId = data["senderId"]
            if (!currentUid.isNullOrBlank() && senderId == currentUid) {
                return
            }

        val type = data["type"]?.uppercase()
        val matchId = data["matchId"]
        val title = data["title"] ?: message.notification?.title
        val body = data["body"] ?: message.notification?.body
        val senderName = data["senderName"] ?: data["partnerName"] ?: title ?: "Kindred"

        when (type) {
            KindredNotificationHelper.TYPE_NEW_MATCH, "MATCH" -> {
                KindredNotificationHelper.showMessageNotification(
                    context = applicationContext,
                    matchId = matchId,
                    senderName = senderName,
                    messageText = body ?: "Started a conversation with you on Kindred"
                )
            }

            KindredNotificationHelper.TYPE_NEW_MESSAGE, "MESSAGE" -> {
                if (!KindredNotificationHelper.shouldSuppressForegroundMessageNotification(matchId)) {
                    KindredNotificationHelper.showMessageNotification(
                        context = applicationContext,
                        matchId = matchId,
                        senderName = senderName,
                        messageText = body ?: "Sent you a new message"
                    )
                }
            }

            KindredNotificationHelper.TYPE_INCOMING_CALL, "CALL", "VIDEO_CALL", "VOICE_CALL" -> {
                val callId = data["callId"].orEmpty().ifBlank { matchId ?: senderName }
                val callType = data["callType"] ?: if (type == "VOICE_CALL") "VOICE" else "VIDEO"
                KindredNotificationHelper.showIncomingCallNotification(
                    context = applicationContext,
                    matchId = matchId,
                    callId = callId,
                    callerName = senderName,
                    callType = callType
                )
            }

            KindredNotificationHelper.TYPE_NEW_FOLLOWER, "FOLLOW", "FOLLOWER" -> {
                KindredNotificationHelper.showSocialNotification(
                    context = applicationContext,
                    title = title ?: "New Follower",
                    body = body ?: "$senderName started following you on Kindred.",
                    notificationType = KindredNotificationHelper.TYPE_NEW_FOLLOWER,
                    tagKey = "follow_${senderId ?: senderName}"
                )
            }

            KindredNotificationHelper.TYPE_FRIEND_REQUEST -> {
                KindredNotificationHelper.showSocialNotification(
                    context = applicationContext,
                    title = title ?: "New Follower",
                    body = body ?: "$senderName started following you on Kindred.",
                    notificationType = KindredNotificationHelper.TYPE_NEW_FOLLOWER,
                    tagKey = "fr_${senderId ?: senderName}"
                )
            }

            KindredNotificationHelper.TYPE_PROFILE_LIKE, "LIKE" -> {
                KindredNotificationHelper.showSocialNotification(
                    context = applicationContext,
                    title = title ?: "New Activity",
                    body = body ?: "$senderName interacted with you on Kindred",
                    notificationType = KindredNotificationHelper.TYPE_PROFILE_LIKE,
                    tagKey = "like_${senderId ?: senderName}"
                )
            }

            KindredNotificationHelper.TYPE_POST_LIKE -> {
                val postId = data["postId"]
                KindredNotificationHelper.showPostLikeNotification(
                    context = applicationContext,
                    postId = postId,
                    likerName = senderName,
                    postPreview = body.orEmpty()
                )
            }

            KindredNotificationHelper.TYPE_POST_COMMENT, "COMMENT" -> {
                val postId = data["postId"]
                KindredNotificationHelper.showPostCommentNotification(
                    context = applicationContext,
                    postId = postId,
                    commenterName = senderName,
                    commentText = body ?: "Commented on your post"
                )
            }

            else -> {
                if (!body.isNullOrBlank() &&
                    !KindredNotificationHelper.shouldSuppressForegroundMessageNotification(matchId)
                ) {
                    KindredNotificationHelper.showMessageNotification(
                        context = applicationContext,
                        matchId = matchId,
                        senderName = senderName,
                        messageText = body
                    )
                }
            }
        }
        }.onFailure { err ->
            Log.w(TAG, "Failed handling FCM message", err)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private companion object {
        const val TAG = "KindredFCM"
    }
}
