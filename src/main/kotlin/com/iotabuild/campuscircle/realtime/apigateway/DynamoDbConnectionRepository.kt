package com.iotabuild.campuscircle.realtime.apigateway

import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest
import software.amazon.awssdk.services.dynamodb.model.QueryRequest
import java.time.Instant

class DynamoDbConnectionRepository(
    private val dynamoDb: DynamoDbClient = createDefaultClient(),
    private val tableName: String = System.getenv("WS_CONNECTIONS_TABLE") ?: "collabit-ws-connections",
    private val userIdIndexName: String = System.getenv("WS_CONNECTIONS_USER_INDEX") ?: "userId-connectedAt-index"
) : ConnectionRepository {

    override fun putConnection(connectionId: String, userId: String, ttlSeconds: Long) {
        val nowSeconds = Instant.now().epochSecond
        val expiresAt = nowSeconds + ttlSeconds
        val item = mapOf(
            "connectionId" to AttributeValue.builder().s(connectionId).build(),
            "userId" to AttributeValue.builder().s(userId).build(),
            "connectedAt" to AttributeValue.builder().n(nowSeconds.toString()).build(),
            "expiresAt" to AttributeValue.builder().n(expiresAt.toString()).build()
        )
        dynamoDb.putItem(
            PutItemRequest.builder()
                .tableName(tableName)
                .item(item)
                .build()
        )
    }

    override fun deleteConnection(connectionId: String) {
        dynamoDb.deleteItem(
            DeleteItemRequest.builder()
                .tableName(tableName)
                .key(mapOf("connectionId" to AttributeValue.builder().s(connectionId).build()))
                .build()
        )
    }

    override fun getUserIdByConnectionId(connectionId: String): String? {
        val response = dynamoDb.getItem(
            GetItemRequest.builder()
                .tableName(tableName)
                .key(mapOf("connectionId" to AttributeValue.builder().s(connectionId).build()))
                .projectionExpression("userId")
                .build()
        )
        return response.item()?.get("userId")?.s()
    }

    override fun getConnectionsByUserId(userId: String): List<String> {
        val connections = mutableListOf<String>()
        var lastKey: Map<String, AttributeValue>? = null

        do {
            val requestBuilder = QueryRequest.builder()
                .tableName(tableName)
                .indexName(userIdIndexName)
                .keyConditionExpression("userId = :uid")
                .expressionAttributeValues(mapOf(":uid" to AttributeValue.builder().s(userId).build()))
                .projectionExpression("connectionId")
            if (lastKey != null) {
                requestBuilder.exclusiveStartKey(lastKey)
            }
            val response = dynamoDb.query(requestBuilder.build())
            response.items().mapNotNullTo(connections) { it["connectionId"]?.s() }
            lastKey = response.lastEvaluatedKey()?.takeIf { it.isNotEmpty() }
        } while (lastKey != null)

        return connections
    }

    companion object {
        private fun createDefaultClient(): DynamoDbClient {
            val region = System.getenv("AWS_REGION") ?: "ap-south-1"
            return DynamoDbClient.builder()
                .region(Region.of(region))
                .build()
        }
    }
}
