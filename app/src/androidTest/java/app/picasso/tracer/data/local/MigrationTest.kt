package app.picasso.tracer.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Upgrades a database made by the first release to the current version. Opening it with Room
 * checks every table, column and index against the entities, so a migration that drifts from
 * them fails here instead of on a user's phone.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    @After
    fun clean() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun firstReleaseUpgradesToCurrentAndKeepsProjects() {
        openAt(1).use { db ->
            db.execSQL(
                "INSERT INTO projects (id, imagePath, name, createdAt, updatedAt, offsetX, offsetY, " +
                    "scale, rotationDeg, flipH, flipV, opacity, filter, gridVisible, gridRows, gridCols) " +
                    "VALUES (1, '/refs/rose.jpg', 'Rose', 100, 200, 12.5, -4.0, 1.5, 30.0, 1, 0, 0.4, " +
                    "'OUTLINE', 1, 4, 5)",
            )
        }

        val project = withRoom { it.projectDao().getById(1) }

        assertNotNull(project)
        project!!
        assertEquals("Rose", project.name)
        assertEquals(1.5f, project.scale)
        // Pixel offsets became fractions of the camera view.
        assertEquals(12.5f / PicassoDatabase.cameraUnitPx(), project.offsetX, 1e-5f)
        assertEquals(0f, project.brightness)
        assertEquals(1f, project.contrast)
        assertEquals("OUTLINE", project.filter)
        assertEquals(4, project.gridRows)
        // Columns added later take their migration defaults.
        assertFalse(project.favorite)
        assertEquals("GRID", project.guideType)
        assertTrue(project.baseVisible)
        assertEquals("", project.tags)
        assertTrue(project.cornerWarp.isEmpty())
    }

    @Test
    fun layersFromBeforePerLayerPlacementCopyTheirProject() {
        openAt(4, migrateFrom1 = true).use { db ->
            db.execSQL(
                "INSERT INTO projects (id, imagePath, name, createdAt, updatedAt, offsetX, offsetY, " +
                    "scale, rotationDeg, flipH, flipV, opacity, filter, gridVisible, gridRows, gridCols, " +
                    "favorite, guideType) VALUES (1, '/refs/eye.jpg', 'Eye', 100, 200, 8.0, 9.0, 2.0, " +
                    "45.0, 0, 1, 0.5, 'GRAYSCALE', 0, 3, 3, 0, 'GRID')",
            )
            db.execSQL(
                "INSERT INTO layers (id, projectId, imagePath, name, createdAt) " +
                    "VALUES (10, 1, '/refs/a.jpg', 'Sketch', 300), (11, 1, '/refs/b.jpg', 'Values', 400)",
            )
        }

        val layers = withRoom { it.projectDao().getLayers(1) }.sortedBy { it.id }

        assertEquals(2, layers.size)
        layers.forEach { layer ->
            assertEquals(8.0f / PicassoDatabase.cameraUnitPx(), layer.offsetX, 1e-5f)
            assertEquals(2.0f, layer.scale)
            assertEquals(45.0f, layer.rotationDeg)
            assertTrue(layer.flipV)
            assertEquals("GRAYSCALE", layer.filter)
            assertEquals(1f, layer.opacity)
            // Existing layers start hidden so no project suddenly shows a stack.
            assertFalse(layer.visible)
        }
        // The stack keeps the order the layers were added in.
        assertEquals(listOf(1, 2), layers.map { it.sortOrder })
    }

    /** Opens the database at [version] as a plain SQLite file, the way that release left it. */
    private fun openAt(version: Int, migrateFrom1: Boolean = false): SupportSQLiteDatabase {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(DB_NAME)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(V1_PROJECTS)
                    if (migrateFrom1) {
                        PicassoDatabase.ALL_MIGRATIONS
                            .filter { it.endVersion <= version }
                            .forEach { it.migrate(db) }
                    }
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    private fun <T> withRoom(block: suspend (PicassoDatabase) -> T): T {
        val db = Room.databaseBuilder(context, PicassoDatabase::class.java, DB_NAME)
            .addMigrations(*PicassoDatabase.ALL_MIGRATIONS)
            .build()
        return try {
            runBlocking { block(db) }
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"

        /** The projects table exactly as Room created it in version 1. */
        const val V1_PROJECTS = "CREATE TABLE IF NOT EXISTS `projects` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `imagePath` TEXT NOT NULL, " +
            "`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
            "`offsetX` REAL NOT NULL, `offsetY` REAL NOT NULL, `scale` REAL NOT NULL, " +
            "`rotationDeg` REAL NOT NULL, `flipH` INTEGER NOT NULL, `flipV` INTEGER NOT NULL, " +
            "`opacity` REAL NOT NULL, `filter` TEXT NOT NULL, `gridVisible` INTEGER NOT NULL, " +
            "`gridRows` INTEGER NOT NULL, `gridCols` INTEGER NOT NULL)"
    }
}
