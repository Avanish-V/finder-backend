package com.iotabuild.campuscircle.UserService.Service

import com.iotabuild.campuscircle.UserService.Models.DTOs.DeviceTokenResponse
import com.iotabuild.campuscircle.UserService.Models.DTOs.RegisterDeviceTokenRequest
import com.iotabuild.campuscircle.UserService.Models.Entity.DeviceToken
import com.iotabuild.campuscircle.UserService.Repository.DeviceTokenRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class DeviceTokenService(
    private val deviceTokenRepository: DeviceTokenRepository,
    private val userQueryService: UserQueryService,
    private val userActivityTouchService: UserActivityTouchService? = null
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun registerToken(uid: String, request: RegisterDeviceTokenRequest): DeviceTokenResponse {
        val user = userQueryService.getUserOrThrow(uid)

        // Case 1 — same token already stored → just refresh it
        val existing = deviceTokenRepository.findByFcmToken(request.fcmToken)
        if (existing != null) {
            existing.isActive   = true
            existing.lastSeenAt = Instant.now()
            existing.appVersion = request.appVersion ?: existing.appVersion
            log.debug("FCM token refreshed for uid={}", uid)
            userActivityTouchService?.touchActivity(uid)
            return DeviceTokenResponse.from(deviceTokenRepository.save(existing))
        }

        // Case 2 — same physical device but token rotated → replace old row
        if (!request.deviceId.isNullOrBlank()) {
            val byDevice = deviceTokenRepository
                .findAllByUserUid(uid)
                .firstOrNull { it.deviceId == request.deviceId }

            if (byDevice != null) {
                byDevice.fcmToken   = request.fcmToken
                byDevice.isActive   = true
                byDevice.lastSeenAt = Instant.now()
                byDevice.appVersion = request.appVersion ?: byDevice.appVersion
                log.debug("FCM token rotated for uid={} deviceId={}", uid, request.deviceId)
                userActivityTouchService?.touchActivity(uid)
                return DeviceTokenResponse.from(deviceTokenRepository.save(byDevice))
            }
        }

        // Case 3 — brand new device / installation
        val newToken = DeviceToken(
            user       = user,
            fcmToken   = request.fcmToken,
            deviceId   = request.deviceId,
            appVersion = request.appVersion,
            isActive   = true,
            lastSeenAt = Instant.now()
        )
        log.debug("FCM token registered for uid={} platform={}", uid)
        userActivityTouchService?.touchActivity(uid)
        return DeviceTokenResponse.from(deviceTokenRepository.save(newToken))
    }

    @Transactional
    fun deactivateAllTokens(uid: String) {
        val count = deviceTokenRepository.deactivateAllByUserUid(uid)
        log.info("Deactivated {} FCM tokens for uid={}", count, uid)
    }

    @Transactional
    fun deactivateToken(fcmToken: String) {
        val entity = deviceTokenRepository.findByFcmToken(fcmToken) ?: return
        entity.isActive = false
        deviceTokenRepository.save(entity)
        log.info("Deactivated single FCM token")
    }

    @Transactional(readOnly = true)
    fun getActiveTokens(uid: String): List<DeviceTokenResponse> =
        deviceTokenRepository
            .findAllByUserUidAndIsActiveTrue(uid)
            .map { DeviceTokenResponse.from(it) }


    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun handleInvalidToken(fcmToken: String) {
        val existing = deviceTokenRepository.findByFcmToken(fcmToken)
        val deleted = deviceTokenRepository.deleteByFcmToken(fcmToken)
        if (deleted > 0) {
            log.warn("Deleted invalid/unregistered FCM token")
            existing?.user?.uid?.let { uid ->
                userActivityTouchService?.markUninstalledIfNoActiveTokens(uid)
            }
        }
    }
}
