package com.iotabuild.campuscircle.voice.livekit.client

data class LiveKitParticipantInfo(
    val identity: String,
    val sid: String,
    val state: String
)

interface LiveKitGateway {
    fun createRoom(roomName: String, maxParticipants: Int)
    fun deleteRoom(roomName: String)
    fun generateParticipantToken(
        roomName: String,
        identity: String,
        displayName: String?,
        ttlSeconds: Long,
        canPublishAndSubscribe: Boolean = true
    ): String
    fun updateParticipantStagePermissions(roomName: String, identity: String, onStage: Boolean)
    fun sendRoomData(
        roomName: String,
        payloadJson: String,
        destinationIdentities: List<String> = emptyList()
    )
    fun muteParticipantAudio(roomName: String, identity: String, muted: Boolean)
    fun removeParticipant(roomName: String, identity: String)
    fun listParticipants(roomName: String): List<LiveKitParticipantInfo>
    fun roomExists(roomName: String): Boolean
}
