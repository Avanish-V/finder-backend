package com.iotabuild.campuscircle.realtime.apigateway

interface ConnectionRepository {
    fun putConnection(connectionId: String, userId: String, ttlSeconds: Long = DEFAULT_TTL_SECONDS)
    fun deleteConnection(connectionId: String)
    fun getUserIdByConnectionId(connectionId: String): String?
    fun getConnectionsByUserId(userId: String): List<String>

    companion object {
        const val DEFAULT_TTL_SECONDS: Long = 24 * 60 * 60L
    }
}
