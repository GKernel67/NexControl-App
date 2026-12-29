package com.nexcontrol.feature.connections.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexcontrol.core.common.matchesQuery
import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.isLive
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.domain.repository.FolderRepository
import com.nexcontrol.core.model.Connection
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class KindFilter { ALL, SSH, RDP, DATABASE, IOT_HUB, WEB, FAVORITES }

/** A row in the flattened folder tree. */
sealed interface TreeRow {
    val key: String

    data class FolderRow(val folder: Folder, val depth: Int, val count: Int, val expanded: Boolean) : TreeRow {
        override val key get() = "f:${folder.id}"
    }

    /** [pinned]: the copy shown in the Favourites section; the same connection also appears in the tree below. */
    data class ConnectionRow(val connection: Connection, val depth: Int, val live: Boolean, val pinned: Boolean = false) : TreeRow {
        override val key get() = if (pinned) "fav:${connection.id}" else "c:${connection.id}"
    }

    data class Header(val title: HeaderKind) : TreeRow {
        override val key get() = "h:$title"
    }
}

enum class HeaderKind { FAVORITES, ALL }

data class ConnectionsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filter: KindFilter = KindFilter.ALL,
    val rows: List<TreeRow> = emptyList(),
    val totalConnections: Int = 0,
    val folders: List<Folder> = emptyList(),
)

@HiltViewModel
class ConnectionsViewModel @Inject constructor(
    private val connections: ConnectionRepository,
    private val folders: FolderRepository,
    private val connectionService: ConnectionService,
    sessions: SessionRegistry,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(KindFilter.ALL)
    private val collapsed = MutableStateFlow<Set<FolderId>>(emptySet())

    /** Deleted in the UI, still stored: hidden while the Undo snackbar is up, removed by [commitDelete]. */
    private val pendingDelete = MutableStateFlow<Set<ConnectionId>>(emptySet())

    val state: StateFlow<ConnectionsUiState> = combine(
        connections.observeAll(),
        folders.observeAll(),
        combine(query, filter, collapsed) { q, f, c -> Triple(q, f, c) },
        combine(sessions.sessions, pendingDelete) { s, p -> s to p },
    ) { stored, folderList, (q, f, c), (live, pending) ->
        val all = stored.filter { it.id !in pending }
        val liveIds = live.filter { it.state.isLive }.mapNotNull { it.connectionId }.toSet()
        val visible = all.filter { it.matchesFilter(f) && it.matchesSearch(q) }
        ConnectionsUiState(
            loading = false,
            query = q,
            filter = f,
            rows = buildRows(visible, folderList, c, liveIds, showFavorites = q.isBlank() && f == KindFilter.ALL),
            totalConnections = all.size,
            folders = folderList,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), ConnectionsUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun setFilter(value: KindFilter) {
        filter.value = value
    }

    private var initialFilterApplied = false

    /** The filter a new tab starts with; when the tab comes back (same view model) the user's choice stays. */
    fun applyInitialFilter(value: KindFilter) {
        if (initialFilterApplied) return
        initialFilterApplied = true
        filter.value = value
    }

    fun toggleFolder(id: FolderId) = collapsed.update { if (id in it) it - id else it + id }

    fun toggleFavorite(id: ConnectionId, favorite: Boolean) = viewModelScope.launch { connections.setFavorite(id, favorite) }

    /** Hides the connection and offers Undo; nothing is deleted until [commitDelete]. */
    fun requestDelete(id: ConnectionId) = pendingDelete.update { it + id }

    fun undoDelete(id: ConnectionId) = pendingDelete.update { it - id }

    fun commitDelete(id: ConnectionId) {
        if (id !in pendingDelete.value) return
        viewModelScope.launch {
            connectionService.delete(id)
            pendingDelete.update { it - id }
        }
    }

    override fun onCleared() {
        // The screen went away while Undo was still offered: the user did not undo, so finish the deletes.
        val ids = pendingDelete.value
        if (ids.isEmpty()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { ids.forEach { connectionService.delete(it) } }
    }

    fun duplicate(id: ConnectionId, suffix: String) = viewModelScope.launch { connectionService.duplicate(id, suffix) }

    fun moveToFolder(connection: Connection, folderId: FolderId?) = viewModelScope.launch {
        connections.upsert(connection.copy(folderId = folderId))
    }

    fun saveFolder(folder: Folder) = viewModelScope.launch { folders.upsert(folder.copy(name = folder.name.trim())) }

    fun deleteFolder(id: FolderId) = viewModelScope.launch { folders.delete(id) }

    private fun Connection.matchesFilter(f: KindFilter) = when (f) {
        KindFilter.ALL -> true
        KindFilter.SSH -> kind == ConnectionKind.SSH
        KindFilter.RDP -> kind == ConnectionKind.RDP
        KindFilter.DATABASE -> kind == ConnectionKind.DATABASE
        KindFilter.IOT_HUB -> kind == ConnectionKind.IOT_HUB
        KindFilter.WEB -> kind == ConnectionKind.WEB
        KindFilter.FAVORITES -> favorite
    }

    private fun Connection.matchesSearch(q: String) = matchesQuery(
        q,
        name,
        description,
        config.host,
        endpointSummary,
        tags.joinToString(" "),
        kind.name,
        (config as? DatabaseConfig)?.engine?.displayName,
        environment.name,
    )

    private fun buildRows(
        visible: List<Connection>,
        allFolders: List<Folder>,
        collapsedIds: Set<FolderId>,
        live: Set<ConnectionId>,
        showFavorites: Boolean,
    ): List<TreeRow> = buildList {
        val favorites = visible.filter { it.favorite }
        if (showFavorites && favorites.isNotEmpty()) {
            add(TreeRow.Header(HeaderKind.FAVORITES))
            favorites.forEach { add(TreeRow.ConnectionRow(it, 0, it.id in live, pinned = true)) }
            add(TreeRow.Header(HeaderKind.ALL))
        }
        val byFolder = visible.groupBy { it.folderId }
        val children = allFolders.groupBy { it.parentId }
        val knownFolders = allFolders.map { it.id }.toSet()
        val filtering = !showFavorites

        fun countIn(folder: FolderId): Int =
            (byFolder[folder]?.size ?: 0) + (children[folder]?.sumOf { countIn(it.id) } ?: 0)

        fun addFolder(folder: Folder, depth: Int) {
            val count = countIn(folder.id)
            // While searching/filtering, hide folders with no matches to keep results scannable.
            if (filtering && count == 0) return
            val expanded = folder.id !in collapsedIds || filtering
            add(TreeRow.FolderRow(folder, depth, count, expanded))
            if (!expanded) return
            children[folder.id].orEmpty().forEach { addFolder(it, depth + 1) }
            byFolder[folder.id].orEmpty().forEach { add(TreeRow.ConnectionRow(it, depth + 1, it.id in live)) }
        }
        children[null].orEmpty().forEach { addFolder(it, 0) }
        // Connections without a folder, or whose folder no longer exists.
        visible.filter { it.folderId == null || it.folderId !in knownFolders }
            .forEach { add(TreeRow.ConnectionRow(it, 0, it.id in live)) }
    }

    private companion object { const val STOP_MS = 5_000L }
}
