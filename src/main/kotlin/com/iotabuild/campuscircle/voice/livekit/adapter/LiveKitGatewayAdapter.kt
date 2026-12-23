package com.iotabuild.campuscircle.voice.livekit.adapter

import com.iotabuild.campuscircle.voice.common.exception.LiveKitUnavailableException
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitParticipantInfo
import com.iotabuild.campuscircle.voice.livekit.configuration.LiveKitProperties
import io.livekit.server.AccessToken
import io.livekit.server.CanPublish
import io.livekit.server.CanPublishData
import io.livekit.server.CanPublishSources
import io.livekit.server.CanSubscribe
import io.livekit.server.RoomAdmin
import io.livekit.server.RoomCreate
import io.livekit.server.RoomJoin
import io.livekit.server.RoomName
import io.livekit.server.RoomRecord
import io.livekit.server.RoomServiceClient
import livekit.LivekitModels
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

@Component
class LiveKitGatewayAdapter(
    private val properties: LiveKitProperties
) : LiveKitGateway {

    private val logger = LoggerFactory.getLogger(LiveKitGatewayAdapter::class.java)

    private val roomClient: RoomServiceClient by lazy {
        requireConfigured()
        RoomServiceClient.createClient(
            properties.serverHttpUrl(),
            properties.apiKey,
            properties.apiSecret
        )
    }

    override fun createRoom(roomName: String, maxParticipants: Int) {
        requireConfigured()
        try {
            val response = roomClient.createRoom(roomName, 300, maxParticipants).execute()
            if (!response.isSuccessful) {
                throw LiveKitUnavailableException(
                    "LiveKit createRoom failed with status ${response.code()}"
                )
            }
        } catch (ex: LiveKitUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            logger.error("LiveKit createRoom error for room={}", roomName, ex)
            throw LiveKitUnavailableException("Failed to create LiveKit room", ex)
        }
    }

    override fun deleteRoom(roomName: String) {
        if (!properties.isConfigured()) return
        try {
            val response = roomClient.deleteRoom(roomName).execute()
            if (!response.isSuccessful && response.code() != 404) {
                logger.warn("LiveKit deleteRoom returned status={} for room={}", response.code(), roomName)
            }
        } catch (ex: Exception) {
            logger.warn("LiveKit deleteRoom failed for room={}: {}", roomName, ex.message)
        }
    }

    override fun generateParticipantToken(
        roomName: String,
        identity: String,
        displayName: String?,
        ttlSeconds: Long,
        canPublishAndSubscribe: Boolean
    ): String {
        requireConfigured()
        try {
            val token = AccessToken(properties.apiKey, properties.apiSecret)
            token.identity = identity
            if (!displayName.isNullOrBlank()) {
                token.name = displayName
            }
            token.ttl = TimeUnit.SECONDS.toMillis(ttlSeconds)

            // Waiting participants receive CanPublish(false) + CanSubscribe(false) so LiveKit
            // enforces audio isolation server-side while still delivering server-pushed data events.
            token.addGrants(
                RoomJoin(true),
                RoomName(roomName),
                CanPublish(canPublishAndSubscribe),
                CanSubscribe(canPublishAndSubscribe),
                CanPublishData(false),
                CanPublishSources(if (canPublishAndSubscribe) listOf("microphone") else emptyList()),
                RoomAdmin(false),
                RoomCreate(false),
                RoomRecord(false)
            )
            return token.toJwt()
        } catch (ex: Exception) {
            logger.error("LiveKit token generation failed for room={}, identity={}", roomName, identity, ex)
            throw LiveKitUnavailableException("Failed to generate voice access token", ex)
        }
    }

    override fun updateParticipantStagePermissions(roomName: String, identity: String, onStage: Boolean) {
        requireConfigured()
        try {
            val permission = LivekitModels.ParticipantPermission.newBuilder()
                .setCanPublish(onStage)
                .setCanSubscribe(onStage)
                .setCanPublishData(false)
                .apply {
                    if (onStage) {
                        addCanPublishSources(LivekitModels.TrackSource.MICROPHONE)
                    }
                }
                .build()

            val response = roomClient.updateParticipant(
                roomName,
                identity,
                null,
                null,
                permission
            ).execute()

            if (!response.isSuccessful && response.code() != 404) {
                throw LiveKitUnavailableException(
                    "LiveKit updateParticipant failed with status ${response.code()}"
                )
            }
        } catch (ex: LiveKitUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            logger.error("LiveKit updateParticipantStagePermissions failed for room={}, identity={}", roomName, identity, ex)
            throw LiveKitUnavailableException("Failed to update participant stage permissions", ex)
        }
    }

    override fun sendRoomData(
        roomName: String,
        payloadJson: String,
        destinationIdentities: List<String>
    ) {
        if (!properties.isConfigured()) return
        try {
            val bytes = payloadJson.toByteArray(StandardCharsets.UTF_8)
            val response = roomClient.sendData(
                roomName,
                bytes,
                LivekitModels.DataPacket.Kind.RELIABLE,
                destinationIdentities,
                emptyList()
            ).execute()
            if (!response.isSuccessful && response.code() != 404) {
                logger.warn("LiveKit sendData returned status={} for room={}", response.code(), roomName)
            }
        } catch (ex: Exception) {
            logger.warn("LiveKit sendData failed for room={}: {}", roomName, ex.message)
        }
    }

    override fun muteParticipantAudio(roomName: String, identity: String, muted: Boolean) {
        requireConfigured()
        try {
            val participants = roomClient.listParticipants(roomName).execute()
            if (!participants.isSuccessful) {
                throw LiveKitUnavailableException("LiveKit listParticipants failed with status ${participants.code()}")
            }
            val target = participants.body()?.firstOrNull { it.identity == identity } ?: return
            val audioTrackSids = target.tracksList
                .filter { it.type == LivekitModels.TrackType.AUDIO }
                .map { it.sid }

            for (trackSid in audioTrackSids) {
                val resp = roomClient.mutePublishedTrack(roomName, identity, trackSid, muted).execute()
                if (!resp.isSuccessful) {
                    throw LiveKitUnavailableException("LiveKit mutePublishedTrack failed with status ${resp.code()}")
                }
            }
        } catch (ex: LiveKitUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            logger.error("LiveKit muteParticipantAudio failed for room={}, identity={}", roomName, identity, ex)
            throw LiveKitUnavailableException("Failed to update participant mute state", ex)
        }
    }

    override fun removeParticipant(roomName: String, identity: String) {
        requireConfigured()
        try {
            val response = roomClient.removeParticipant(roomName, identity).execute()
            if (!response.isSuccessful && response.code() != 404) {
                throw LiveKitUnavailableException(
                    "LiveKit removeParticipant failed with status ${response.code()}"
                )
            }
        } catch (ex: LiveKitUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            logger.error("LiveKit removeParticipant failed for room={}, identity={}", roomName, identity, ex)
            throw LiveKitUnavailableException("Failed to remove participant from LiveKit", ex)
        }
    }

    override fun listParticipants(roomName: String): List<LiveKitParticipantInfo> {
        requireConfigured()
        try {
            val response = roomClient.listParticipants(roomName).execute()
            if (!response.isSuccessful) {
                if (response.code() == 404) return emptyList()
                throw LiveKitUnavailableException("LiveKit listParticipants failed with status ${response.code()}")
            }
            return response.body().orEmpty().map {
                LiveKitParticipantInfo(
                    identity = it.identity,
                    sid = it.sid,
                    state = it.state.name
                )
            }
        } catch (ex: LiveKitUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            logger.error("LiveKit listParticipants failed for room={}", roomName, ex)
            throw LiveKitUnavailableException("Failed to list LiveKit participants", ex)
        }
    }

    override fun roomExists(roomName: String): Boolean {
        requireConfigured()
        try {
            val response = roomClient.listRooms(listOf(roomName)).execute()
            if (!response.isSuccessful) {
                throw LiveKitUnavailableException("LiveKit listRooms failed with status ${response.code()}")
            }
            return response.body().orEmpty().any { it.name == roomName }
        } catch (ex: LiveKitUnavailableException) {
            throw ex
        } catch (ex: Exception) {
            logger.error("LiveKit roomExists failed for room={}", roomName, ex)
            throw LiveKitUnavailableException("Failed to query LiveKit room state", ex)
        }
    }

    private fun requireConfigured() {
        if (!properties.isConfigured()) {
            throw LiveKitUnavailableException("LiveKit is not configured on this environment")
        }
    }
}
