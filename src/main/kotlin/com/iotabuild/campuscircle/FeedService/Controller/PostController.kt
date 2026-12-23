package com.iotabuild.campuscircle.FeedService.Controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.FeedService.Service.CreatePostRequest
import com.iotabuild.campuscircle.FeedService.Service.PostLikeService
import com.iotabuild.campuscircle.FeedService.Service.PostRes
import com.iotabuild.campuscircle.FeedService.Service.PostService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.domain.Page
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.time.LocalDateTime
import java.util.UUID

@RestController
@RequestMapping("api/v1/feed")
class PostController(
    private val postService: PostService,
    private val postLikeService: PostLikeService
) {
    data class EditPostRequest(
        val text: String
    )

    data class EditResponse(
        val newText: String = "",
        val editedAt: LocalDateTime = LocalDateTime.now()
    )

    @PostMapping
    fun createPost(
        request: HttpServletRequest,
        @RequestBody body: CreatePostRequest
    ): ResponseEntity<PostRes> {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        val post = postService.createPost(firebaseUser.uid, body)
        return ResponseEntity.ok(post)
    }

    @GetMapping("/all/{page}/{size}")
    fun getAllPosts(
        request: HttpServletRequest,
        @PathVariable(required = false) page: Int = 0,
        @PathVariable(required = false) size: Int = 10
    ): ResponseEntity<Page<PostRes>> {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        val feed = postService.getFeed(firebaseUser.uid, page, size)
        return ResponseEntity.ok(feed)
    }

    @GetMapping("/postById/{uid}/{page}/{size}")
    fun getUserPosts(
        request: HttpServletRequest,
        @PathVariable uid: String,
        @PathVariable(required = false) page: Int = 0,
        @PathVariable(required = false) size: Int = 10
    ): ResponseEntity<Page<PostRes>> {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        val userPosts = postService.getUserPosts(uid, firebaseUser.uid, page, size)
        return ResponseEntity.ok(userPosts)
    }

    @GetMapping("/postById/{postId}")
    fun getSinglePost(
        request: HttpServletRequest,
        @PathVariable postId: UUID
    ): ResponseEntity<PostRes> {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        val post = postService.getSinglePost(postId, firebaseUser.uid)
        return ResponseEntity.ok(post)
    }

    @DeleteMapping("/{postId}")
    fun deletePost(
        @PathVariable postId: UUID,
        request: HttpServletRequest
    ): ResponseEntity<Void> {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        postService.deletePost(postId, firebaseUser.uid)
        return ResponseEntity.noContent().build()
    }

    @PatchMapping("/{postId}")
    fun editTextPost(
        @PathVariable postId: UUID,
        @RequestBody body: EditPostRequest,
        request: HttpServletRequest
    ): ResponseEntity<EditResponse> {
        val firebaseUser = request.getAttribute("firebaseUser") as FirebaseToken
        val updatedPost = postService.editTextPost(postId, firebaseUser.uid, body.text)
        return ResponseEntity.ok(EditResponse(newText = updatedPost.caption))
    }
}
