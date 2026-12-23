package com.pripnet.radio

data class UserProfile(
    val uid: String = "",
    val radioId: String = "",
    val alias: String = "",
    val status: String = STATUS_AVAILABLE,
    val lastSeen: Long = 0L
) {
    companion object {
        const val STATUS_AVAILABLE = "available"
        const val STATUS_BUSY = "busy"
        const val STATUS_OFFLINE = "offline"
    }
}

data class ContactItem(
    val uid: String = "",
    val radioId: String = "",
    val alias: String = "",
    val status: String = UserProfile.STATUS_OFFLINE
)

data class FriendRequestItem(
    val requestId: String = "",
    val fromUid: String = "",
    val fromRadioId: String = "",
    val fromAlias: String = "",
    val toUid: String = "",
    val toRadioId: String = "",
    val toAlias: String = "",
    val timestamp: Long = 0L
)

data class IncomingAlert(
    val alertId: String = "",
    val fromUid: String = "",
    val fromRadioId: String = "",
    val fromAlias: String = "",
    val timestamp: Long = 0L
)

data class FloorState(
    val speakerUid: String = "",
    val speakerName: String = "",
    val timestamp: Long = 0L
)

enum class RadioToneProfile(val id: Int, val title: String, val subtitle: String) {
    CLASSIC(0, "Clásico Radio", "Doble pulso cálido estilo tradicional"),
    DIGITAL(1, "Pulso Digital", "Señal corta y moderna"),
    CRISP(2, "Tono Nítido", "Aviso limpio de alta claridad");

    companion object {
        fun fromId(id: Int): RadioToneProfile {
            return entries.firstOrNull { it.id == id } ?: CLASSIC
        }
    }
}
