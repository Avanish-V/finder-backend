package com.iotabuild.campuscircle.Common.handler

import com.iotabuild.campuscircle.CollabService.Exceptions.CollabNotFoundException
import com.iotabuild.campuscircle.CollabService.Exceptions.DuplicateCollabRequestException
import com.iotabuild.campuscircle.CollabService.Exceptions.UnauthorizedCollabException
import com.iotabuild.campuscircle.Common.exception.NotificationNotFoundException
import com.iotabuild.campuscircle.Common.exception.PostNotFoundException
import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.Common.response.ApiError
import com.iotabuild.campuscircle.FeedService.exceptions.DuplicateLikeException
import com.iotabuild.campuscircle.FeedService.exceptions.LikeNotFoundException
import com.iotabuild.campuscircle.voice.common.exception.LiveKitUnavailableException
import com.iotabuild.campuscircle.voice.common.exception.VoiceDomainException
import com.iotabuild.campuscircle.voice.common.exception.VoiceHostCannotRaiseHandException
import com.iotabuild.campuscircle.voice.common.exception.VoiceHostPermissionRequiredException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidParticipantIdException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidStateException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantBannedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantNotFoundException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantNotWaitingException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomAccessDeniedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomAlreadyJoinedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomEndedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomFullException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotActiveException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotFoundException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.time.Instant

@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(UserNotFoundException::class)
    fun handleUserNotFound(
        ex: UserNotFoundException
    ): ResponseEntity<ApiError> {

        val error = ApiError(
            status = HttpStatus.NOT_FOUND.value(),
            error = HttpStatus.NOT_FOUND.reasonPhrase,
            message = ex.message ?: "User not found",
        )

        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(error)
    }

    @ExceptionHandler(PostNotFoundException::class)
    fun handlePostNotFound(
        ex: PostNotFoundException
    ): ResponseEntity<ApiError> {

        val error = ApiError(
            status = HttpStatus.NOT_FOUND.value(),
            error = HttpStatus.NOT_FOUND.reasonPhrase,
            message = ex.message ?: "Post not found",
        )

        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(error)
    }

    @ExceptionHandler(NotificationNotFoundException::class)
    fun handleNotificationNotFound(

        ex: NotificationNotFoundException,

        request: HttpServletRequest

    ): ResponseEntity<ApiError> {

        return ResponseEntity
            .status(HttpStatus.NOT_FOUND)
            .body(

                ApiError(

                    status = HttpStatus.NOT_FOUND.value(),

                    error = HttpStatus.NOT_FOUND.reasonPhrase,

                    message = ex.message ?: "Notification not found",
                )
            )
    }

    @ExceptionHandler(com.iotabuild.campuscircle.FeedService.exceptions.PostNotFoundException::class)
    fun handlePostNotFound(ex: com.iotabuild.campuscircle.FeedService.exceptions.PostNotFoundException): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(HttpStatus.NOT_FOUND)
            .body(ErrorResponse(
                status = HttpStatus.NOT_FOUND.value(),
                error = "Not Found",
                message = ex.message ?: "Post not found",
                timestamp = Instant.now()
            ))
    }

    @ExceptionHandler(DuplicateLikeException::class)
    fun handleDuplicateLike(ex: DuplicateLikeException): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(HttpStatus.CONFLICT)
            .body(ErrorResponse(
                status = HttpStatus.CONFLICT.value(),
                error = "Conflict",
                message = ex.message ?: "Post already liked",
                timestamp = Instant.now()
            ))
    }

    @ExceptionHandler(LikeNotFoundException::class)
    fun handleLikeNotFound(ex: LikeNotFoundException): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(HttpStatus.NOT_FOUND)
            .body(ErrorResponse(
                status = HttpStatus.NOT_FOUND.value(),
                error = "Not Found",
                message = ex.message ?: "Like not found",
                timestamp = Instant.now()
            ))
    }

    @ExceptionHandler(CollabNotFoundException::class)
    fun handleCollabNotFound(ex: CollabNotFoundException): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(HttpStatus.NOT_FOUND)
            .body(ErrorResponse(
                status = HttpStatus.NOT_FOUND.value(),
                error = "Not Found",
                message = ex.message ?: "Collaboration not found",
                timestamp = Instant.now()
            ))
    }

    @ExceptionHandler(UnauthorizedCollabException::class)
    fun handleUnauthorizedCollab(ex: UnauthorizedCollabException): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(HttpStatus.FORBIDDEN)
            .body(ErrorResponse(
                status = HttpStatus.FORBIDDEN.value(),
                error = "Forbidden",
                message = ex.message ?: "Access Denied",
                timestamp = Instant.now()
            ))
    }

    @ExceptionHandler(DuplicateCollabRequestException::class)
    fun handleDuplicateCollabRequest(ex: DuplicateCollabRequestException): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(HttpStatus.CONFLICT)
            .body(ErrorResponse(
                status = HttpStatus.CONFLICT.value(),
                error = "Conflict",
                message = ex.message ?: "Collaboration request already exists",
                timestamp = Instant.now()
            ))
    }

    @ExceptionHandler(VoiceDomainException::class)
    fun handleVoiceDomainException(ex: VoiceDomainException): ResponseEntity<ApiError> {
        val status = when (ex) {
            is VoiceRoomNotFoundException,
            is VoiceParticipantNotFoundException -> HttpStatus.NOT_FOUND

            is VoiceRoomAccessDeniedException,
            is VoiceParticipantBannedException,
            is VoiceHostPermissionRequiredException,
            is VoiceHostCannotRaiseHandException -> HttpStatus.FORBIDDEN

            is VoiceRoomEndedException,
            is VoiceRoomNotActiveException,
            is VoiceRoomFullException,
            is VoiceRoomAlreadyJoinedException,
            is VoiceParticipantNotWaitingException -> HttpStatus.CONFLICT

            is VoiceInvalidParticipantIdException,
            is VoiceInvalidStateException -> HttpStatus.BAD_REQUEST

            is LiveKitUnavailableException -> HttpStatus.SERVICE_UNAVAILABLE
        }
        return ResponseEntity.status(status).body(
            ApiError(
                status = status.value(),
                error = status.reasonPhrase,
                message = ex.message ?: status.reasonPhrase,
                code = ex.errorCode
            )
        )
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(ex: IllegalArgumentException): ResponseEntity<ApiError> {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
            ApiError(
                status = HttpStatus.BAD_REQUEST.value(),
                error = HttpStatus.BAD_REQUEST.reasonPhrase,
                message = ex.message ?: "Invalid request"
            )
        )
    }
}

data class ErrorResponse(
    val status: Int,
    val error: String,
    val message: String,
    val timestamp: Instant
)