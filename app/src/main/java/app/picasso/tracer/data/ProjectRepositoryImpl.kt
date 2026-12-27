package app.picasso.tracer.data

import app.picasso.tracer.data.local.LayerEntity
import app.picasso.tracer.data.local.ProjectDao
import app.picasso.tracer.data.local.ProjectEntity
import app.picasso.tracer.domain.model.OverlayLayer
import app.picasso.tracer.domain.model.CornerWarp
import app.picasso.tracer.domain.model.OverlayTransform
import app.picasso.tracer.domain.model.Project
import app.picasso.tracer.domain.model.Tags
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.domain.model.GuideType
import app.picasso.tracer.domain.repository.ProjectRepository
import app.picasso.tracer.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProjectRepositoryImpl @Inject constructor(
    private val dao: ProjectDao,
    private val settings: SettingsRepository,
    private val imageFiles: ImageFiles,
) : ProjectRepository {

    override fun observeProjects(): Flow<List<Project>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getProject(id: Long): Project? =
        dao.getById(id)?.toDomain()

    override suspend fun createProject(imagePath: String, name: String): Long {
        val now = System.currentTimeMillis()
        val defaults = settings.settings.first()
        return dao.upsert(
            ProjectEntity(
                imagePath = imagePath,
                name = name,
                createdAt = now,
                updatedAt = now,
                opacity = defaults.defaultOpacity,
                gridRows = defaults.defaultGridRows,
                gridCols = defaults.defaultGridCols,
            ),
        )
    }

    override suspend fun updateProject(project: Project) {
        dao.upsert(project.toEntity(updatedAt = System.currentTimeMillis()))
    }

    override suspend fun setFavorite(id: Long, favorite: Boolean) {
        dao.getById(id)?.copy(favorite = favorite)?.let { dao.upsert(it) }
    }

    override suspend fun setTags(id: Long, tags: List<String>) {
        dao.getById(id)?.copy(tags = Tags.encode(tags))?.let { dao.upsert(it) }
    }

    override suspend fun deleteProject(id: Long) {
        // Layer rows cascade away with the project; read their files first.
        val layerPaths = dao.getLayers(id).map { it.imagePath }
        dao.deleteById(id)
        layerPaths.forEach { imageFiles.delete(it) }
    }

    override fun observeLayers(projectId: Long): Flow<List<OverlayLayer>> =
        dao.observeLayers(projectId).map { list -> list.map { it.toDomain() } }

    override suspend fun addLayer(
        projectId: Long,
        imagePath: String,
        name: String,
        transform: OverlayTransform,
        filter: TraceFilter,
    ): Long {
        val now = System.currentTimeMillis()
        // New layers go on top of the stack.
        val top = dao.getLayers(projectId).maxOfOrNull { it.sortOrder } ?: 0
        return dao.upsertLayer(
            OverlayLayer(
                projectId = projectId,
                imagePath = imagePath,
                name = name,
                createdAt = now,
                transform = transform,
                filter = filter,
                sortOrder = top + 1,
            ).toEntity(),
        )
    }

    override suspend fun deleteLayer(layer: OverlayLayer) {
        dao.deleteLayerById(layer.id)
        imageFiles.delete(layer.imagePath)
    }

    override suspend fun reorderLayers(projectId: Long, orderedIds: List<Long>) {
        val stored = dao.getLayers(projectId).associateBy { it.id }
        orderedIds.forEachIndexed { index, id ->
            val entity = stored[id] ?: return@forEachIndexed
            if (entity.sortOrder != index + 1) dao.updateLayer(entity.copy(sortOrder = index + 1))
        }
    }

    override suspend fun updateLayer(layer: OverlayLayer) {
        dao.updateLayer(layer.toEntity())
    }
}

fun LayerEntity.toDomain(): OverlayLayer = OverlayLayer(
    id = id,
    projectId = projectId,
    imagePath = imagePath,
    name = name,
    createdAt = createdAt,
    opacity = opacity,
    transform = OverlayTransform(
        offsetX = offsetX,
        offsetY = offsetY,
        scale = scale,
        rotationDeg = rotationDeg,
        flipH = flipH,
        flipV = flipV,
        warp = CornerWarp.decode(cornerWarp),
    ),
    filter = runCatching { TraceFilter.valueOf(filter) }.getOrDefault(TraceFilter.ORIGINAL),
    visible = visible,
    sortOrder = sortOrder,
)

fun OverlayLayer.toEntity(): LayerEntity = LayerEntity(
    id = id,
    projectId = projectId,
    imagePath = imagePath,
    name = name,
    createdAt = createdAt,
    opacity = opacity,
    offsetX = transform.offsetX,
    offsetY = transform.offsetY,
    scale = transform.scale,
    rotationDeg = transform.rotationDeg,
    flipH = transform.flipH,
    flipV = transform.flipV,
    cornerWarp = transform.warp.encode(),
    filter = filter.name,
    visible = visible,
    sortOrder = sortOrder,
)

fun ProjectEntity.toDomain(): Project = Project(
    id = id,
    imagePath = imagePath,
    name = name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    transform = OverlayTransform(
        offsetX = offsetX,
        offsetY = offsetY,
        scale = scale,
        rotationDeg = rotationDeg,
        flipH = flipH,
        flipV = flipV,
        warp = CornerWarp.decode(cornerWarp),
    ),
    opacity = opacity,
    filter = runCatching { TraceFilter.valueOf(filter) }.getOrDefault(TraceFilter.ORIGINAL),
    gridVisible = gridVisible,
    gridRows = gridRows,
    gridCols = gridCols,
    guideType = runCatching { GuideType.valueOf(guideType) }.getOrDefault(GuideType.GRID),
    favorite = favorite,
    baseVisible = baseVisible,
    tags = Tags.decode(tags),
    brightness = brightness,
    contrast = contrast,
)

fun Project.toEntity(updatedAt: Long): ProjectEntity = ProjectEntity(
    id = id,
    imagePath = imagePath,
    name = name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    offsetX = transform.offsetX,
    offsetY = transform.offsetY,
    scale = transform.scale,
    rotationDeg = transform.rotationDeg,
    flipH = transform.flipH,
    flipV = transform.flipV,
    cornerWarp = transform.warp.encode(),
    opacity = opacity,
    filter = filter.name,
    gridVisible = gridVisible,
    gridRows = gridRows,
    gridCols = gridCols,
    guideType = guideType.name,
    favorite = favorite,
    baseVisible = baseVisible,
    tags = Tags.encode(tags),
    brightness = brightness,
    contrast = contrast,
)
