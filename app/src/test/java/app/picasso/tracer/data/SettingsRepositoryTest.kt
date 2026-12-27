package app.picasso.tracer.data

import app.picasso.tracer.domain.model.LineColor
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import app.picasso.tracer.BuildConfig
import app.picasso.tracer.camera.RecordingSpeed
import app.picasso.tracer.domain.model.PicassoSettings
import app.picasso.tracer.domain.model.ThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testScope = TestScope(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        testScope.cancel()
    }

    private fun repository(): SettingsRepositoryImpl {
        val dataStore = PreferenceDataStoreFactory.create(
            // Okio storage replaces the file on every system; the default can't overwrite it on Windows.
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
                File(tempFolder.root, "settings.preferences_pb").toOkioPath()
            },
            scope = testScope,
        )
        return SettingsRepositoryImpl(dataStore)
    }

    @Test
    fun `fresh store emits defaults`() = runTest {
        val repo = repository()

        // The pro edition is unlocked out of the box.
        assertEquals(PicassoSettings(proUnlocked = BuildConfig.PRO_BUILD), repo.settings.first())
    }

    @Test
    fun `tutorial flag persists`() = runTest {
        val repo = repository()
        assertEquals(false, repo.settings.first().tutorialCompleted)
        repo.setTutorialCompleted()
        assertEquals(true, repo.settings.first().tutorialCompleted)
    }

    @Test
    fun `pro flag persists`() = runTest {
        val repo = repository()
        // The pro edition ships unlocked; the base edition starts locked.
        assertEquals(BuildConfig.PRO_BUILD, repo.settings.first().proUnlocked)
        repo.setProUnlocked(true)
        assertEquals(true, repo.settings.first().proUnlocked)
    }

    @Test
    fun `setters persist and coerce`() = runTest {
        val repo = repository()

        repo.setThemeMode(ThemeMode.DARK)
        repo.setDefaultOpacity(9f)
        repo.setDefaultGrid(99, -4)

        val settings = repo.settings.first()
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals(1f, settings.defaultOpacity, 0.001f)
        assertEquals(8, settings.defaultGridRows)
        assertEquals(1, settings.defaultGridCols)
    }

    @Test
    fun `training level persists and clears`() = runTest {
        val repo = repository()
        assertEquals(null, repo.settings.first().trainingLevel)
        repo.setTrainingLevel(app.picasso.tracer.domain.model.HelpLevel.OUTLINE)
        assertEquals(app.picasso.tracer.domain.model.HelpLevel.OUTLINE, repo.settings.first().trainingLevel)
        repo.setTrainingLevel(null)
        assertEquals(null, repo.settings.first().trainingLevel)
    }

    @Test
    fun `recording speed defaults to 32x and persists`() = runTest {
        val repo = repository()
        assertEquals(RecordingSpeed.X32, repo.settings.first().recordingSpeed)
        repo.setRecordingSpeed(RecordingSpeed.X8)
        assertEquals(RecordingSpeed.X8, repo.settings.first().recordingSpeed)
        repo.setRecordingSpeed(RecordingSpeed.NORMAL)
        assertEquals(RecordingSpeed.NORMAL, repo.settings.first().recordingSpeed)
    }

    @Test
    fun `line color defaults to dark and persists`() = runTest {
        val repo = repository()
        assertEquals(LineColor.DARK, repo.settings.first().lineColor)
        repo.setLineColor(LineColor.WHITE)
        assertEquals(LineColor.WHITE, repo.settings.first().lineColor)
    }
}
