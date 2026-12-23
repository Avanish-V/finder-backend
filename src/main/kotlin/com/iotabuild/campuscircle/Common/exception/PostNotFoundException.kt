package com.iotabuild.campuscircle.Common.exception

class PostNotFoundException(message: String) : RuntimeException(message) {
    constructor(postId: Long) : this("Post not found with id: $postId")
}
