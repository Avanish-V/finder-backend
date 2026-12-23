package com.iotabuild.campuscircle

import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDateTime

@RestController
@RequestMapping("/api")
class TestController {

    @GetMapping("/ping")
    fun ping(): ResponseEntity<Map<String, Any>> {
        return ResponseEntity.ok(
            mapOf(
                "status" to "ok",
                "timestamp" to LocalDateTime.now().toString()
            )
        )
    }

    @GetMapping("/test")
    fun test(): ResponseEntity<Map<String, Any>> {
        return ResponseEntity.ok(
            mapOf(
                "message" to "Campus Circle API is running",
                "version" to "1.0.0",
                "timestamp" to LocalDateTime.now().toString(),
                "status" to "healthy"
            )
        )
    }
}