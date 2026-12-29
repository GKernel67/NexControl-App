import com.nexcontrol.core.domain.ConnectionService
import com.nexcontrol.core.domain.CredentialService
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.testing.FakeRepositories
import com.nexcontrol.core.domain.testing.Fixtures
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.Folder
import com.nexcontrol.core.model.FolderId
import com.nexcontrol.core.security.AesGcmCipher
import com.nexcontrol.core.security.InMemorySecretStore
import com.nexcontrol.core.security.SecretVault
import com.nexcontrol.feature.connections.list.ConnectionsViewModel
import com.nexcontrol.feature.connections.list.KindFilter
import com.nexcontrol.feature.connections.list.TreeRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.ZoneOffset
import javax.crypto.KeyGenerator
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionsViewModelTest {
    private val repos = FakeRepositories()
    private lateinit var viewModel: ConnectionsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val clock = Clock.fixed(Fixtures.epoch, ZoneOffset.UTC)
        val vault = SecretVault(AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()), InMemorySecretStore())
        val credentials = CredentialService(repos.credentials, vault, repos.connections, repos.devices, repos.routines, clock)
        viewModel = ConnectionsViewModel(repos.connections, repos.folders, ConnectionService(repos.connections, credentials, clock), SessionRegistry())
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun buildsFolderTreeAndFilters() = runTest {
        val servers = Folder(FolderId("s"), "Servers")
        repos.folders.upsert(servers)
        repos.connections.upsert(Fixtures.connection("Web 1").copy(folderId = servers.id, favorite = true))
        repos.connections.upsert(Fixtures.connection("Orders", DatabaseConfig(DatabaseEngine.POSTGRESQL, host = "db")))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val rows = viewModel.state.value.rows
        assertTrue(rows.first() is TreeRow.Header, "favourites section first")
        assertTrue(rows.any { it is TreeRow.FolderRow && it.folder.name == "Servers" && it.count == 1 })

        viewModel.setFilter(KindFilter.DATABASE)
        advanceUntilIdle()
        assertEquals(listOf("Orders"), viewModel.state.value.rows.filterIsInstance<TreeRow.ConnectionRow>().map { it.connection.name })

        viewModel.setFilter(KindFilter.ALL)
        viewModel.setQuery("web")
        advanceUntilIdle()
        assertEquals(listOf("Web 1"), viewModel.state.value.rows.filterIsInstance<TreeRow.ConnectionRow>().map { it.connection.name })
    }

    @Test
    fun collapsingFolderHidesChildren() = runTest {
        val folder = Folder(FolderId("p"), "Production")
        repos.folders.upsert(folder)
        repos.connections.upsert(Fixtures.connection("db-1").copy(folderId = folder.id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        assertEquals(1, viewModel.state.value.rows.count { it is TreeRow.ConnectionRow })
        viewModel.toggleFolder(folder.id)
        advanceUntilIdle()
        assertEquals(0, viewModel.state.value.rows.count { it is TreeRow.ConnectionRow })
        assertEquals(repos.connections.observeAll().first().size, 1)
    }

    @Test
    fun favouriteAppearsTwiceWithUniqueKeys() = runTest {
        // Regression: an unfiled favourite is listed under Favourites and in the tree; duplicate LazyColumn keys crashed the tab.
        repos.connections.upsert(Fixtures.connection("build-server").copy(favorite = true))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val rows = viewModel.state.value.rows
        assertEquals(2, rows.count { it is TreeRow.ConnectionRow })
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun deleteIsDeferredUntilUndoWindowCloses() = runTest {
        val c = Fixtures.connection("old-box")
        repos.connections.upsert(c)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        viewModel.requestDelete(c.id)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.rows.none { it is TreeRow.ConnectionRow }, "hidden while undo is offered")
        assertEquals(1, repos.connections.observeAll().first().size, "not deleted yet")

        viewModel.undoDelete(c.id)
        advanceUntilIdle()
        assertEquals(1, viewModel.state.value.rows.count { it is TreeRow.ConnectionRow })

        viewModel.requestDelete(c.id)
        viewModel.commitDelete(c.id)
        advanceUntilIdle()
        assertEquals(0, repos.connections.observeAll().first().size)
    }
}
