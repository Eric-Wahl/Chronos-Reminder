package com.chronos.reminder.notifications

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FcmTokenRequest(
    val token: String,
    @SerialName("device_id") val deviceId: String,
)

// Tells the server this app understands routine pushes, and may show them
@Serializable
data class FcmStatusRequest(
    val token: String,
    @SerialName("routines_enabled") val routinesEnabled: Boolean,
)
