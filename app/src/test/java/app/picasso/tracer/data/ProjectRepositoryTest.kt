package app.picasso.tracer.data

import app.picasso.tracer.domain.model.LineColor
import app.picasso.tracer.data.local.LayerEntity
import app.picasso.tracer.data.local.ProjectDao
import app.picasso.tracer.data.local.ProjectEntity
import app.picasso.tracer.domain.model.OverlayTransform
import app.picasso.tracer.domain.model.PicassoSettings
import app.picasso.tracer.domain.model.ThemeMode
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory ProjectDao so repository mapping is tested on the JVM without Room. */
private class FakeProjectDao : ProjectDao {
    private val rows = MutableStateFlow<List<ProjectEntity>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<ProjectEntity>> = rows

    override suspend fun getById(id: Long): ProjectEntity? = rows.value.find { it.id == id }

    override suspend fun upsert(entity: ProjectEntity): Long {
        val id = if (entity.id == 0L) nextId++ else entity.id
        val fixed = entity.copy(id = id)
        rows.update { list ->
            (list.filterNot { it.id == id } + fixed).sortedByDescending { it.updatedAt }
        }
        return id
    }

    override suspend fun deleteById(id: Long) {
        rows.update { list -> list.filterNot { it.id == id } }
        layers.update { list -> list.filterNot { it.projectId == id } }
    }

    private val layers = MutableStateFlow<List<LayerEntity>>(emptyList())
    private var nextLayerId = 1L

    override fun observeLayers(projectId: Long) = layers.map { list ->
        list.filter { it.projectId == projectId }.sortedBy { it.sortOrder }
    }

    override suspend fun upsertLayer(entity: LayerEntity): Long {
        val id = if (entity.id == 0L) nextLayerId++ else entity.id
        layers.update { list -> list.filterNot { it.id == id } + entity.copy(id = id) }
        return id
    }

    override suspend fun updateLayer(entity: LayerEntity) {
        layers.update { list -> list.map { if (it.id == entity.id) entity else it } }
    }

    override suspend fun getLayers(projectId: Long) = layers.value.filter { it.projectId == projectId }

    override suspend fun getLayerById(id: Long) = layers.value.find { it.id == id }

    override suspend fun deleteLayerById(id: Long) {
        layers.update { list -> list.filterNot { it.id == id } }
    }
}

/** Records deletions instead of touching the filesystem. */
private class FakeImageFiles : ImageFiles {
    val deleted = mutableListOf<String>()
    override suspend fun delete(path: String) {
        deleted += path
    }
}

/** In-memory settings so creation defaults are tested without DataStore. */
private class FakeSettingsRepository(
    initial: PicassoSettings = PicassoSettings(),
) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<PicassoSettings> = state.asStateFlow()

    override suspend fun setLineColor(color: LineColor) {
        state.update { it.copy(lineColor = color) }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        state.update { it.copy(themeMode = mode) }
    }

    override suspend fun setDefaultOpacity(opacity: Float) {
        state.update { it.copy(defaultOpacity = opacity) }
    }

    override suspend fun setDefaultGrid(rows: Int, cols: Int) {
        state.update { it.copy(defaultGridRows = rows, defaultGridCols = cols) }
    }

    override suspend fun setTutorialCompleted() {
        state.update { it.copy(tutorialCompleted = true) }
    }

    override suspend fun setAccount(email: String, name: String) {
        state.update { it.copy(accountEmail = email, accountName = name) }
    }

    override suspend fun clearAccount() {
        state.update { it.copy(accountEmail = null, accountName = null) }
    }

    override suspend fun setProUnlocked(unlocked: Boolean) {
        state.update { it.copy(proUnlocked = unlocked) }
    }

    override suspend fun setTrainingLevel(level: app.picasso.tracer.domain.model.HelpLevel?) {
        state.update { it.copy(trainingLevel = level) }
    }

    override suspend fun setRecordingSpeed(speed: app.picasso.tracer.camera.RecordingSpeed) {
        state.update { it.copy(recordingSpeed = speed) }
    }
}

class ProjectRepositoryTest {

    private val files = FakeImageFiles()

    private fun repository(
        settings: PicassoSettings = PicassoSettings(),
    ): ProjectRepositoryImpl =
        ProjectRepositoryImpl(FakeProjectDao(), FakeSettingsRepository(settings), files)

    @Test
    fun `create then get round-trips overlay state`() = runTest {
        val repo = repository()

        val id = repo.createProject("/img/a.jpg", "A")
        val project = repo.getProject(id)

        assertNotNull(project)
        assertEquals("/img/a.jpg", project!!.imagePath)
        assertEquals("A", project.name)
        assertEquals(OverlayTransform.initial(), project.transform)
        assertEquals(0.5f, project.opacity, 0.001f)
        assertEquals(TraceFilter.ORIGINAL, project.filter)
    }

    @Test
    fun `update persists transform opacity filter and grid`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        val original = repo.getProject(id)!!

        val updated = original.copy(
            transform = OverlayTransform(10f, 20f, 2.5f, 45f, flipH = true, flipV = false),
            opacity = 0.75f,
            filter = TraceFilter.EDGES,
            gridVisible = true,
            gridRows = 4,
            gridCols = 5,
        )
        repo.updateProject(updated)

        val reloaded = repo.getProject(id)!!
        assertEquals(10f, reloaded.transform.offsetX, 0.001f)
        assertEquals(20f, reloaded.transform.offsetY, 0.001f)
        assertEquals(2.5f, reloaded.transform.scale, 0.001f)
        assertEquals(45f, reloaded.transform.rotationDeg, 0.001f)
        assertTrue(reloaded.transform.flipH)
        assertEquals(0.75f, reloaded.opacity, 0.001f)
        assertEquals(TraceFilter.EDGES, reloaded.filter)
        assertTrue(reloaded.gridVisible)
        assertEquals(4, reloaded.gridRows)
        assertEquals(5, reloaded.gridCols)
    }

    @Test
    fun `observe lists most recently updated first`() = runTest {
        val repo = repository()
        val first = repo.createProject("/img/a.jpg", "A")
        val second = repo.createProject("/img/b.jpg", "B")

        // Touch the first project so it becomes most recent.
        repo.updateProject(repo.getProject(first)!!.copy(name = "A2"))

        val ids = repo.observeProjects().first().map { it.id }
        assertEquals(listOf(first, second), ids)
    }

    @Test
    fun `delete removes the project`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")

        repo.deleteProject(id)

        assertNull(repo.getProject(id))
        assertTrue(repo.observeProjects().first().isEmpty())
    }

    @Test
    fun `unknown filter names fall back to original`() = runTest {
        val dao = FakeProjectDao()
        dao.upsert(ProjectEntity(imagePath = "/x.jpg", name = "X", createdAt = 1, updatedAt = 2, filter = "NOPE"))
        val repo = ProjectRepositoryImpl(dao, FakeSettingsRepository(), files)

        val project = repo.getProject(1)!!

        assertEquals(TraceFilter.ORIGINAL, project.filter)
    }

    @Test
    fun `favorite round-trips through update`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        assertFalse(repo.getProject(id)!!.favorite)

        repo.updateProject(repo.getProject(id)!!.copy(favorite = true))

        assertTrue(repo.getProject(id)!!.favorite)
    }

    @Test
    fun `setFavorite preserves updatedAt`() = runTest {
        val repo = repository()
        val first = repo.createProject("/img/a.jpg", "A")
        repo.createProject("/img/b.jpg", "B")
        val before = repo.getProject(first)!!.updatedAt

        repo.setFavorite(first, true)
        repo.setFavorite(first, false)

        val reloaded = repo.getProject(first)!!
        assertFalse(reloaded.favorite)
        assertEquals(before, reloaded.updatedAt)
        // The DAO sorts by updatedAt, so an untouched timestamp keeps list order.
        assertEquals(2, repo.observeProjects().first().size)
    }

    @Test
    fun `createProject honors settings defaults`() = runTest {
        val repo = repository(
            PicassoSettings(defaultOpacity = 0.8f, defaultGridRows = 5, defaultGridCols = 6),
        )

        val project = repo.getProject(repo.createProject("/img/a.jpg", "A"))!!

        assertEquals(0.8f, project.opacity, 0.001f)
        assertEquals(5, project.gridRows)
        assertEquals(6, project.gridCols)
    }

    @Test
    fun `add and observe layers`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "Sketch")
        repo.createProject("/img/b.jpg", "B").let { repo.addLayer(it, "/img/other.jpg", "Other") }

        val layers = repo.observeLayers(project).first()

        assertEquals(listOf("Sketch"), layers.map { it.name })
    }

    @Test
    fun `deleteLayer removes the row and its image file`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "Sketch")
        val layer = repo.observeLayers(project).first().single()

        repo.deleteLayer(layer)

        assertTrue(repo.observeLayers(project).first().isEmpty())
        assertEquals(listOf("/img/l1.jpg"), files.deleted)
    }

    @Test
    fun `deleteProject removes its layer image files`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "Sketch")
        repo.addLayer(project, "/img/l2.jpg", "Values")

        repo.deleteProject(project)

        assertEquals(setOf("/img/l1.jpg", "/img/l2.jpg"), files.deleted.toSet())
        assertTrue(repo.observeLayers(project).first().isEmpty())
    }

    @Test
    fun `updateLayer persists opacity and name`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "Sketch")
        val layer = repo.observeLayers(project).first().single()

        repo.updateLayer(layer.copy(opacity = 0.4f, name = "Renamed"))

        val reloaded = repo.observeLayers(project).first().single()
        assertEquals("Renamed", reloaded.name)
        assertEquals(0.4f, reloaded.opacity, 0.001f)
    }

    @Test
    fun `a new layer starts with the given placement and filter`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        val placed = OverlayTransform(offsetX = 12f, offsetY = -3f, scale = 2f, rotationDeg = 45f, flipH = true)
        repo.addLayer(project, "/img/l1.jpg", "Sketch", placed, TraceFilter.GRAYSCALE)

        val layer = repo.observeLayers(project).first().single()

        assertEquals(placed, layer.transform)
        assertEquals(TraceFilter.GRAYSCALE, layer.filter)
        assertTrue(layer.visible)
    }

    @Test
    fun `a layer added without a placement starts at identity`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "Sketch")

        val layer = repo.observeLayers(project).first().single()

        assertEquals(OverlayTransform.initial(), layer.transform)
        assertEquals(TraceFilter.ORIGINAL, layer.filter)
    }

    @Test
    fun `updateLayer persists placement, filter and visibility`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "Sketch")
        val layer = repo.observeLayers(project).first().single()
        val moved = OverlayTransform(offsetX = 5f, offsetY = 6f, scale = 1.5f, rotationDeg = 90f, flipV = true)

        repo.updateLayer(layer.copy(transform = moved, filter = TraceFilter.HIGH_CONTRAST, visible = false))

        val reloaded = repo.observeLayers(project).first().single()
        assertEquals(moved, reloaded.transform)
        assertEquals(TraceFilter.HIGH_CONTRAST, reloaded.filter)
        assertFalse(reloaded.visible)
    }

    @Test
    fun `layers keep placements independent of each other and the project`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "One", OverlayTransform(offsetX = 1f), TraceFilter.ORIGINAL)
        repo.addLayer(project, "/img/l2.jpg", "Two", OverlayTransform(offsetX = 2f), TraceFilter.GRAYSCALE)

        val layers = repo.observeLayers(project).first()

        assertEquals(listOf(1f, 2f), layers.map { it.transform.offsetX })
        assertEquals(listOf(TraceFilter.ORIGINAL, TraceFilter.GRAYSCALE), layers.map { it.filter })
        assertEquals(OverlayTransform.initial(), repo.getProject(project)?.transform)
    }

    @Test
    fun `base visibility defaults on and persists`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        assertTrue(repo.getProject(id)!!.baseVisible)

        repo.updateProject(repo.getProject(id)!!.copy(baseVisible = false))

        assertFalse(repo.getProject(id)!!.baseVisible)
    }

    @Test
    fun `new layers go on top of the stack`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "One")
        repo.addLayer(project, "/img/l2.jpg", "Two")
        repo.addLayer(project, "/img/l3.jpg", "Three")

        val layers = repo.observeLayers(project).first()

        assertEquals(listOf("One", "Two", "Three"), layers.map { it.name })
        assertEquals(listOf(1, 2, 3), layers.map { it.sortOrder })
    }

    @Test
    fun `a layer added after a delete still goes on top`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "One")
        repo.addLayer(project, "/img/l2.jpg", "Two")
        repo.deleteLayer(repo.observeLayers(project).first().first())
        repo.addLayer(project, "/img/l3.jpg", "Three")

        assertEquals(listOf("Two", "Three"), repo.observeLayers(project).first().map { it.name })
    }

    @Test
    fun `reorderLayers saves the new stack order`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "One")
        repo.addLayer(project, "/img/l2.jpg", "Two")
        repo.addLayer(project, "/img/l3.jpg", "Three")
        val ids = repo.observeLayers(project).first().map { it.id }

        repo.reorderLayers(project, listOf(ids[2], ids[0], ids[1]))

        assertEquals(listOf("Three", "One", "Two"), repo.observeLayers(project).first().map { it.name })
    }

    @Test
    fun `reorderLayers ignores unknown ids and leaves placements alone`() = runTest {
        val repo = repository()
        val project = repo.createProject("/img/a.jpg", "A")
        repo.addLayer(project, "/img/l1.jpg", "One", OverlayTransform(offsetX = 4f), TraceFilter.GRAYSCALE)
        repo.addLayer(project, "/img/l2.jpg", "Two")
        val ids = repo.observeLayers(project).first().map { it.id }

        repo.reorderLayers(project, listOf(ids[1], 9_999L, ids[0]))

        val layers = repo.observeLayers(project).first()
        assertEquals(listOf("Two", "One"), layers.map { it.name })
        val one = layers.first { it.name == "One" }
        assertEquals(4f, one.transform.offsetX, 0.001f)
        assertEquals(TraceFilter.GRAYSCALE, one.filter)
    }

    @Test
    fun `tags default to none and persist cleaned`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        assertEquals(emptyList<String>(), repo.getProject(id)!!.tags)

        repo.setTags(id, listOf("  Faces ", "faces", "Hands", ""))

        assertEquals(listOf("Faces", "Hands"), repo.getProject(id)!!.tags)
    }

    @Test
    fun `setTags keeps the list order by not touching updatedAt`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        val before = repo.getProject(id)!!.updatedAt

        repo.setTags(id, listOf("WIP"))

        assertEquals(before, repo.getProject(id)!!.updatedAt)
    }

    @Test
    fun `setTags with an empty list clears them`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        repo.setTags(id, listOf("WIP"))

        repo.setTags(id, emptyList())

        assertEquals(emptyList<String>(), repo.getProject(id)!!.tags)
    }

    @Test
    fun `updateProject keeps the tags it was given`() = runTest {
        val repo = repository()
        val id = repo.createProject("/img/a.jpg", "A")
        repo.setTags(id, listOf("WIP"))

        repo.updateProject(repo.getProject(id)!!.copy(name = "Renamed"))

        assertEquals(listOf("WIP"), repo.getProject(id)!!.tags)
    }
}
