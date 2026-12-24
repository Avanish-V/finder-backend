package com.iotabuild.campuscircle.FeedService.Controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.FeedService.Models.DTOs.UpvotedUserResponse
import com.iotabuild.campuscircle.FeedService.Service.PostLikeService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.domain.Page
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/feed")
class PostLikeController(
    private val postLikeService: PostLikeService
) {
    @PostMapping("/{postId}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun likePost(
        request: HttpServletRequest,
        @PathVariable postId: UUID
    ) {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        postLikeService.likePost(postId, firebaseUser.uid)
    }

    @DeleteMapping("/{postId}/like")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unlikePost(
        request: HttpServletRequest,
        @PathVariable postId: UUID
    ) {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        postLikeService.unlikePost(postId, firebaseUser.uid)
    }

    @GetMapping("/{postId}/likes")
    fun getPostUpvoters(
        @PathVariable postId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<UpvotedUserResponse>> {
        val response = postLikeService.getPostUpvoters(postId, page, size)
        return ResponseEntity.ok(response)
    }

    @GetMapping("/{postId}/likes/all")
    fun getAllPostUpvoters(
        @PathVariable postId: UUID
    ): ResponseEntity<List<UpvotedUserResponse>> {
        val response = postLikeService.getAllPostUpvoters(postId)
        return ResponseEntity.ok(response)
    }

    @GetMapping("/{postId}/upvotes")
    fun getPostUpvotes(
        @PathVariable postId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<UpvotedUserResponse>> {
        return getPostUpvoters(postId, page, size)
    }

    @GetMapping("/{postId}/upvotes/all")
    fun getAllPostUpvotes(
        @PathVariable postId: UUID
    ): ResponseEntity<List<UpvotedUserResponse>> {
        return getAllPostUpvoters(postId)
    }
}
