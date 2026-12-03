package cz.olda.tasks.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.ui.sound.SoundLevel
import cz.olda.tasks.ui.theme.AppTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The one switch the whole sound design gets. Three levels, and the middle one is the default -
 * a fresh install should tick and finish a day out loud without being asked, and stay quiet about
 * everything else.
 */
class SoundSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsRepository

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        settings = SettingsRepository(db.settingDao())
    }

    @After fun close() = db.close()

    private fun stored() = runBlocking { settings.getString(SettingsRepository.SOUNDS) }

    /** Shows the section seeded from what is stored, writing every pick straight through. */
    private fun show() {
        rule.setContent {
            AppTheme {
                var level by mutableStateOf(SoundLevel.fromStored(stored()))
                SoundSection(
                    current = level,
                    onPick = {
                        level = it
                        runBlocking { settings.setString(SettingsRepository.SOUNDS, it.stored) }
                    },
                )
            }
        }
    }

    @Test fun theRowOpensOnImportant() {
        assertEquals("nothing stored before he has chosen", null, stored())
        show()
        rule.onNodeWithTag("sounds-important").assertIsSelected()
    }

    @Test fun pickingOffStoresOff() {
        show()
        rule.onNodeWithTag("sounds-off").performClick()
        rule.runOnIdle {
            assertEquals("off", stored())
        }
        rule.onNodeWithTag("sounds-off").assertIsSelected()
    }

    @Test fun theStoredChoiceSurvivesLeavingTheScreen() {
        runBlocking { settings.setString(SettingsRepository.SOUNDS, SoundLevel.All.stored) }
        show()
        rule.onNodeWithTag("sounds-all").assertIsSelected()
    }
}
