package com.iotabuild.campuscircle.FeedService.Controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.FeedService.Models.DTOs.CreateReplyRequest
import com.iotabuild.campuscircle.FeedService.Models.DTOs.ReplyResponse
import com.iotabuild.campuscircle.FeedService.Service.ReplyService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1")
class ReplyController(
    private val replyService: ReplyService
) {

    private fun getUid(request: HttpServletRequest): String {
        return (request.getAttribute("firebaseUser") as FirebaseToken).uid
    }

    @PostMapping("/feed/{feedId}/replies")
    fun createReply(
        request: HttpServletRequest,
        @PathVariable feedId: UUID,
        @RequestBody body: CreateReplyRequest
    ): ResponseEntity<ReplyResponse> {
        val response = replyService.createReply(feedId, getUid(request), body)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @GetMapping("/feed/{feedId}/replies")
    fun getAllReplies(
        request: HttpServletRequest,
        @PathVariable feedId: UUID
    ): ResponseEntity<List<ReplyResponse>> {
        val result = replyService.getAllReplies(feedId, getUid(request))
        return ResponseEntity.ok(result)
    }

    @GetMapping("/replies/{replyId}/children")
    fun getChildReplies(
        request: HttpServletRequest,
        @PathVariable replyId: UUID
    ): ResponseEntity<List<ReplyResponse>> {
        val result = replyService.getChildReplies(replyId, getUid(request))
        return ResponseEntity.ok(result)
    }

    @PutMapping("/replies/{replyId}")
    fun editReply(
        request: HttpServletRequest,
        @PathVariable replyId: UUID,
        @RequestBody requestBody: String
    ) {
        replyService.editReply(replyId, getUid(request), requestBody)
    }

    @DeleteMapping("/replies/{replyId}")
    fun deleteReply(
        request: HttpServletRequest,
        @PathVariable replyId: UUID
    ) {
        replyService.deleteReply(replyId, getUid(request))
    }
}
