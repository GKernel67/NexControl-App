package com.nexcontrol.core.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** Strongly typed identifiers prevent passing, say, a device id where a connection id is expected. */
@Serializable
@JvmInline
value class ConnectionId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = ConnectionId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class FolderId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = FolderId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class CredentialId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = CredentialId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class DeviceId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = DeviceId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class RoomId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = RoomId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class RoutineId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = RoutineId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class SnippetId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = SnippetId(UUID.randomUUID().toString()) }
}

@Serializable
@JvmInline
value class SessionId(val value: String) {
    override fun toString(): String = value
    companion object { fun random() = SessionId(UUID.randomUUID().toString()) }
}
