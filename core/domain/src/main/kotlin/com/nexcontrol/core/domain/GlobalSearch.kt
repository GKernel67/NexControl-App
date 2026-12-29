package com.nexcontrol.core.domain

import com.nexcontrol.core.common.matchesQuery
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.DeviceRepository
import com.nexcontrol.core.domain.repository.RoomRepository
import com.nexcontrol.core.domain.repository.RoutineRepository
import com.nexcontrol.core.domain.repository.SnippetRepository
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.Device
import com.nexcontrol.core.model.IotHubConfig
import com.nexcontrol.core.model.Routine
import com.nexcontrol.core.model.Snippet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

sealed interface SearchResult {
    val title: String

    data class ConnectionResult(val connection: Connection) : SearchResult {
        override val title get() = connection.name
    }

    data class DeviceResult(val device: Device, val roomName: String?) : SearchResult {
        override val title get() = device.name
    }

    data class RoutineResult(val routine: Routine) : SearchResult {
        override val title get() = routine.name
    }

    data class SnippetResult(val snippet: Snippet) : SearchResult {
        override val title get() = snippet.name
    }
}

/**
 * Searches everything the user has configured, offline. Matches names, descriptions, tags, hosts and
 * type words ("ssh", "postgres", "light") so queries like "prod postgres" work.
 */
class GlobalSearch @Inject constructor(
    private val connections: ConnectionRepository,
    private val devices: DeviceRepository,
    private val rooms: RoomRepository,
    private val routines: RoutineRepository,
    private val snippets: SnippetRepository,
) {
    fun search(query: Flow<String>): Flow<List<SearchResult>> = combine(
        query,
        connections.observeAll(),
        combine(devices.observeAll(), rooms.observeAll()) { d, r -> d to r },
        routines.observeAll(),
        snippets.observeAll(),
    ) { q, connectionList, (deviceList, roomList), routineList, snippetList ->
        if (q.isBlank()) return@combine emptyList()
        val roomNames = roomList.associate { it.id to it.name }
        buildList {
            connectionList.filter { it.matches(q) }
                .sortedWith(compareByDescending<Connection> { it.favorite }.thenBy { it.name.lowercase() })
                .mapTo(this) { SearchResult.ConnectionResult(it) }
            deviceList.filter { d ->
                matchesQuery(q, d.name, d.type.name, d.provider.displayName, roomNames[d.roomId], "device iot")
            }.mapTo(this) { SearchResult.DeviceResult(it, roomNames[it.roomId]) }
            routineList.filter { matchesQuery(q, it.name, "routine automation") }
                .mapTo(this) { SearchResult.RoutineResult(it) }
            snippetList.filter { matchesQuery(q, it.name, it.command, it.description, "snippet command") }
                .mapTo(this) { SearchResult.SnippetResult(it) }
        }
    }

    private fun Connection.matches(q: String): Boolean {
        val typeWords = when (kind) {
            ConnectionKind.SSH -> "ssh terminal shell server"
            ConnectionKind.RDP -> "rdp remote desktop windows"
            ConnectionKind.DATABASE -> "database sql db " + (config as DatabaseConfig).engine.let {
                "${it.displayName} ${it.name} ${if (it.name == "POSTGRESQL") "postgres pg" else ""}"
            }
            ConnectionKind.WEB -> "web html page website browser url http"
            ConnectionKind.IOT_HUB -> "iot hub " + (config as IotHubConfig).provider.displayName
        }
        return matchesQuery(
            q,
            name,
            description,
            tags.joinToString(" "),
            config.host,
            endpointSummary,
            environment.name,
            typeWords,
        )
    }
}
