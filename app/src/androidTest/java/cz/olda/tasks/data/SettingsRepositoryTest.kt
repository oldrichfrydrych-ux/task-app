package cz.olda.tasks.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.data.entity.SettingEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The choices the app remembers. Room's own flows need a real database, so this runs on the phone
 * against an in-memory one, the way `TaskRepositoryTest` does.
 */
@RunWith(AndroidJUnit4::class)
class SettingsRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: SettingsRepository

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repo = SettingsRepository(db.settingDao())
    }

    @After
    fun close() {
        db.close()
    }

    @Test
    fun anAbsentFlagReadsAsItsDefault() = runBlocking {
        assertFalse(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false).first())
        assertTrue(repo.observeBoolean("whatever", default = true).first())
    }

    @Test
    fun aFlagIsRememberedAndCanBeChangedBack() = runBlocking {
        repo.setBoolean(SettingsRepository.HIDE_REPEATS, true)
        assertTrue(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false).first())
        repo.setBoolean(SettingsRepository.HIDE_REPEATS, false)
        assertFalse(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false).first())
    }

    @Test
    fun twoFlagsDoNotCollide() = runBlocking {
        repo.setBoolean(SettingsRepository.HIDE_REPEATS, true)
        assertFalse(repo.observeBoolean(SettingsRepository.NOTIFICATIONS_ASKED, default = false).first())
    }

    /** A value a later phase wrote in another shape must not be able to break a screen. */
    @Test
    fun anUnreadableValueReadsAsTheDefault() = runBlocking {
        db.settingDao().put(SettingEntity(SettingsRepository.HIDE_REPEATS, "perhaps"))
        assertTrue(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = true).first())
        assertFalse(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false).first())
    }

    // Phase 4. Sync keeps four kinds of thing here: a high-water mark per Google list, the
    // signed-in account, and when the last run happened and what went wrong with it.

    @Test
    fun anAbsentStringReadsAsItsDefault() = runBlocking {
        assertNull(repo.observeString(SettingsRepository.SYNC_ACCOUNT, default = null).first())
        assertEquals("x", repo.observeString("whatever", default = "x").first())
    }

    @Test
    fun aStringIsRememberedAndCanBeReplaced() = runBlocking {
        repo.setString(SettingsRepository.SYNC_ACCOUNT, "a@example.com")
        assertEquals("a@example.com", repo.getString(SettingsRepository.SYNC_ACCOUNT))
        repo.setString(SettingsRepository.SYNC_ACCOUNT, "b@example.com")
        assertEquals("b@example.com", repo.getString(SettingsRepository.SYNC_ACCOUNT))
    }

    /** Clearing matters: Task 13's account reset drops every mark rather than blanking each one. */
    @Test
    fun aNullValueRemovesTheSetting() = runBlocking {
        repo.setString(SettingsRepository.SYNC_ACCOUNT, "a@example.com")
        repo.setString(SettingsRepository.SYNC_ACCOUNT, null)
        assertNull(repo.getString(SettingsRepository.SYNC_ACCOUNT))
    }

    @Test
    fun stringsAndBooleansDoNotCollide() = runBlocking {
        repo.setBoolean(SettingsRepository.HIDE_REPEATS, true)
        assertNull(repo.getString(SettingsRepository.SYNC_ACCOUNT))
        assertTrue(repo.observeBoolean(SettingsRepository.HIDE_REPEATS, default = false).first())
    }

    /** The priority colours Settings → Colours sets; they used to be saved nowhere at all. */
    @Test
    fun aPriorityColourIsRememberedPerPriority() = runBlocking {
        repo.setPriorityColour(1, "#123456")

        assertEquals("#123456", repo.observePriorityColour(1, "#FFFFFF").first())
        assertEquals("the others keep theirs", "#FFFFFF", repo.observePriorityColour(2, "#FFFFFF").first())
    }

    @Test
    fun anUnsetPriorityColourReadsAsItsPreset() = runBlocking {
        assertEquals("#D43D3D", repo.observePriorityColour(1, "#D43D3D").first())
    }

    @Test
    fun aMarkKeyIsPerList() {
        assertNotEquals(SettingsRepository.syncMarkKey("a"), SettingsRepository.syncMarkKey("b"))
    }

    /**
     * The theme is sixteen rows and the app reads them blocking, before its first frame, so they
     * come back in one query. Against the real SQL, because a fake that filters with Kotlin's
     * `startsWith` proves nothing about `LIKE`.
     */
    @Test
    fun readsEveryThemeRowInOneGo() = runBlocking {
        repo.setString(SettingsRepository.THEME_ID, "carbon")
        repo.setString(SettingsRepository.customThemeKey(dark = false, role = "paper"), "#FFEEDD")
        repo.setBoolean(SettingsRepository.HIDE_REPEATS, true)
        assertEquals(
            mapOf(
                SettingsRepository.THEME_ID to "carbon",
                SettingsRepository.customThemeKey(dark = false, role = "paper") to "#FFEEDD",
            ),
            repo.readTheme(),
        )
    }

    @Test
    fun theThemeFlowSeesAColourWrittenAfterIt() = runBlocking {
        assertEquals(emptyMap<String, String>(), repo.observeTheme().first())
        repo.setString(SettingsRepository.THEME_ID, "mist")
        assertEquals(mapOf(SettingsRepository.THEME_ID to "mist"), repo.observeTheme().first())
    }

    @Test
    fun anUnwrittenSwipeMappingIsTwoNulls() = runBlocking {
        assertEquals(null to null, repo.observeSwipeActions().first())
    }

    @Test
    fun bothSidesOfTheSwipeComeBackInOneFlow() = runBlocking {
        repo.setString(SettingsRepository.GESTURE_SWIPE_RIGHT, "delete")
        repo.setString(SettingsRepository.GESTURE_SWIPE_LEFT, "tomorrow")
        assertEquals("delete" to "tomorrow", repo.observeSwipeActions().first())
    }

    @Test
    fun theSwipeFlowSeesASideWrittenAfterIt() = runBlocking {
        assertEquals(null to null, repo.observeSwipeActions().first())
        repo.setString(SettingsRepository.GESTURE_SWIPE_RIGHT, "none")
        assertEquals("none" to null, repo.observeSwipeActions().first())
    }
}
