package com.nexcontrol.feature.connections.database

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.repository.ConnectionRepository
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.EngineSupport
import com.nexcontrol.core.security.Secret
import android.database.sqlite.SQLiteDatabase
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import com.nexcontrol.feature.connections.R
import com.nexcontrol.protocol.sql.SqlClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class DatabaseSessionDestination(val connectionId: String)

fun NavController.navigateToDatabase(connectionId: ConnectionId) =
    navigate(DatabaseSessionDestination(connectionId.value)) { launchSingleTop = true }

data class DatabaseSessionState(
    val name: String = "",
    val engine: String = "",
    val loading: Boolean = true,
    val running: Boolean = false,
    val needsPassword: Boolean = false,
    val result: SqlClient.Result? = null,
    val error: String? = null,
)

@HiltViewModel
class DatabaseSessionViewModel @Inject constructor(
    private val connections: ConnectionRepository,
    private val credentials: CredentialService,
) : ViewModel() {
    private val _state = MutableStateFlow(DatabaseSessionState())
    val state = _state.asStateFlow()
    private var config: DatabaseConfig? = null
    private var password: Secret? = null

    fun load(id: ConnectionId) = viewModelScope.launch {
        val connection = connections.get(id)
        val db = connection?.config as? DatabaseConfig
        config = db
        if (connection == null || db == null) {
            _state.update { it.copy(loading = false, error = "This database connection could not be found.") }
            return@launch
        }
        password?.wipe()
        password = db.credentialId?.let { credentials.secret(it) }
        connections.markConnected(id, java.time.Instant.now())
        _state.update {
            it.copy(
                name = connection.name,
                engine = db.engine.displayName,
                loading = false,
                error = null,
                needsPassword = db.engine != DatabaseEngine.SQLITE && db.credentialId == null,
            )
        }
    }

    fun execute(sql: String, enteredPassword: String) = viewModelScope.launch {
        val db = config ?: return@launch
        if (db.engine.support != EngineSupport.SUPPORTED) {
            _state.update { it.copy(error = "${db.engine.displayName} is not available in the SQL workspace yet.") }
            return@launch
        }
        if (sql.isBlank()) {
            _state.update { it.copy(error = "Enter a SQL statement to run.") }
            return@launch
        }
        _state.update { it.copy(running = true, error = null, result = null) }
        try {
            val result = withContext(Dispatchers.IO) {
                if (db.engine == DatabaseEngine.SQLITE) executeSqlite(db, sql) else SqlClient.execute(db, password?.reveal() ?: enteredPassword.takeIf { it.isNotEmpty() }, sql)
            }
            _state.update { it.copy(running = false, result = result) }
        } catch (e: Exception) {
            NexLog.w("Database") { "SQL operation failed (${e.javaClass.simpleName})" }
            _state.update { it.copy(running = false, error = e.message?.take(400) ?: "Database connection failed.") }
        }
    }

    override fun onCleared() {
        password?.wipe()
        password = null
    }

    private fun executeSqlite(config: DatabaseConfig, sql: String): SqlClient.Result {
        require(config.filePath.isNotBlank()) { "Choose a SQLite database file before connecting." }
        val started = System.nanoTime()
        val flags = if (config.readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
        SQLiteDatabase.openDatabase(config.filePath, null, flags).use { database ->
            val query = sql.trimStart().startsWith("SELECT", true) || sql.trimStart().startsWith("WITH", true) ||
                sql.trimStart().startsWith("PRAGMA", true) || sql.trimStart().startsWith("EXPLAIN", true)
            if (!query) {
                check(!config.readOnly) { "This connection is read-only." }
                database.execSQL(sql)
                return SqlClient.Result(emptyList(), emptyList(), 0, (System.nanoTime() - started) / 1_000_000)
            }
            database.rawQuery(sql, null).use { cursor ->
                val columns = (0 until cursor.columnCount).map(cursor::getColumnName)
                val rows = buildList {
                    while (cursor.moveToNext() && size < 500) {
                        add((0 until cursor.columnCount).map { index -> if (cursor.isNull(index)) "NULL" else cursor.getString(index) })
                    }
                }
                return SqlClient.Result(columns, rows, rows.size, (System.nanoTime() - started) / 1_000_000)
            }
        }
    }

    private companion object { val NETWORK_ENGINES = setOf(DatabaseEngine.POSTGRESQL, DatabaseEngine.MYSQL, DatabaseEngine.MARIADB) }
}

fun NavGraphBuilder.databaseSessionGraph(onBack: () -> Unit, onEdit: (ConnectionId) -> Unit) {
    composable<DatabaseSessionDestination> { entry ->
        val route = entry.toRoute<DatabaseSessionDestination>()
        val id = ConnectionId(route.connectionId)
        val viewModel: DatabaseSessionViewModel = hiltViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        LaunchedEffect(id) { viewModel.load(id) }
        DatabaseSessionScreen(state, { query, password -> viewModel.execute(query, password) }, onBack) { onEdit(id) }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DatabaseSessionScreen(
    state: DatabaseSessionState,
    onExecute: (String, String) -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    var sql by remember { mutableStateOf("SELECT 1;") }
    var password by remember { mutableStateOf("") }
    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(state.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.engine.isNotBlank()) Text(state.engine, style = MaterialTheme.typography.labelMedium)
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(com.nexcontrol.core.ui.R.string.ui_back))
                }
            },
            actions = {
                IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.action_edit)) }
            },
        )
    }) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding().verticalScroll(rememberScrollState()).padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (state.loading) CircularProgressIndicator()
            Text("SQL workspace", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = sql,
                onValueChange = { sql = it },
                label = { Text("SQL query") },
                minLines = 5,
                textStyle = CodeTextStyle,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.needsPassword) OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Database password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(onClick = { onExecute(sql, password) }, enabled = !state.running && !state.loading) { Text(if (state.running) "Running…" else "Run query") }
                if (state.running) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            state.result?.let { result ->
                Text("${result.affectedRows} rows · ${result.elapsedMillis} ms", style = MaterialTheme.typography.labelLarge)
                if (result.columns.isNotEmpty()) {
                    Text(result.columns.joinToString("   │   "), style = CodeTextStyle, color = MaterialTheme.colorScheme.primary)
                    result.rows.forEach { row -> Text(row.joinToString("   │   "), style = CodeTextStyle) }
                    if (result.rows.size == 500) Text("Showing the first 500 rows.", style = MaterialTheme.typography.bodySmall)
                } else if (state.error == null) Text("Statement completed.")
            }
        }
    }
}
