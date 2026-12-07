package cz.olda.tasks.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import androidx.compose.ui.graphics.toArgb
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.theme.ListPalette
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.parseHex
import cz.olda.tasks.ui.theme.toHex
import kotlinx.coroutines.runBlocking
import java.time.Clock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Inbox widget: what it draws, where its two taps go, and what it does with a database that
 * has nothing in it yet.
 *
 * The plan's last case asked for the database file to be deleted. It is not deleted here, and
 * never will be: this phone is Olda's own, and that file is his real tasks. An in-memory database
 * is the same state - a schema with no rows in it - without being the same loss.
 */
@RunWith(AndroidJUnit4::class)
class InboxWidgetTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val palette = widgetPaletteOf(ThemeCatalog.paper.light)
    private var database: AppDatabase? = null

    @After
    fun closeTheDatabase() {
        database?.close()
    }

    /** A database of its own, never the app's: his tasks are not test fixtures. */
    private fun freshDatabase(seeded: Boolean): AppDatabase {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val built = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .apply { if (seeded) addCallback(AppDatabase.seedInbox("Inbox")) }
            .build()
        database = built
        return built
    }

    private fun inflate(
        content: InboxWidgetContent,
        from: Context = context,
        inboxListId: Long = 1L,
        dotColor: Int = palette.accent,
    ): View {
        var inflated: View? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            inflated = inboxWidgetViews(from, 11, content, inboxListId, palette, dotColor)
                .apply(from, FrameLayout(from))
        }
        return inflated!!
    }

    /**
     * How tall the widget's rows actually want to be, in dp.
     *
     * [laidOutAt]'s `EXACTLY` cannot answer this question at all: it tells the view what height it
     * has, so the view always "fits" and whatever does not fit is quietly clipped. Asked with a
     * ceiling far above anything a launcher gives, the body says what it needed.
     */
    private fun View.contentHeightDp(widthDp: Int): Int {
        val body = findViewById<View>(R.id.widget_inbox_body)
        val density = resources.displayMetrics.density
        body.measure(
            MeasureSpec.makeMeasureSpec((widthDp * density).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((2_000 * density).toInt(), MeasureSpec.AT_MOST),
        )
        return (body.measuredHeight / density).toInt()
    }

    private fun View.laidOutAt(widthDp: Int, heightDp: Int): View {
        val density = resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        val h = (heightDp * density).toInt()
        measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
        layout(0, 0, w, h)
        return this
    }

    private fun View.textOf(id: Int) = findViewById<TextView>(id).text.toString()

    /** That the system read `inbox_widget_info.xml`; see the same case in `QuickAddWidgetTest`. */
    @Test
    fun theLauncherIsOfferedTheWidgetWithItsOwnSizeAndLayout() {
        val info = AppWidgetManager.getInstance(context)
            .getInstalledProvidersForPackage(context.packageName, null)
            .firstOrNull { it.provider.className == InboxWidgetProvider::class.java.name }

        assertNotNull("the picker must be offered the widget at all", info)
        assertEquals(R.layout.widget_inbox, info!!.initialLayout)
        assertTrue("a size no launcher can fit is a widget nobody can place", info.minWidth > 0)
        assertTrue(info.minHeight > 0)
    }

    @Test
    fun theCountAndTheFirstThreeTitlesAreDrawn() {
        val view = inflate(inboxWidgetContent(listOf("A", "B", "C", "D")))

        assertEquals("4", view.textOf(R.id.widget_inbox_count))
        assertEquals("A", view.textOf(R.id.widget_inbox_row_1))
        assertEquals("B", view.textOf(R.id.widget_inbox_row_2))
        assertEquals("C", view.textOf(R.id.widget_inbox_row_3))
        assertEquals(context.getString(R.string.widget_inbox_more, 1), view.textOf(R.id.widget_inbox_more))
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_inbox_more).visibility)
    }

    /** Review Focus 2: a widget on an Inbox with nothing in it says so, rather than drawing a 0 and three blanks. */
    @Test
    fun anEmptyInboxSaysSo() {
        val view = inflate(inboxWidgetContent(emptyList()))

        assertEquals(context.getString(R.string.inbox_empty), view.textOf(R.id.widget_inbox_row_1))
        assertEquals(View.GONE, view.findViewById<View>(R.id.widget_inbox_more).visibility)
    }

    /** The spec's section 1 decision: the + pins the Inbox explicitly rather than trusting the default. */
    @Test
    fun theBodyOpensTheInboxTabAndThePlusPinsTheInboxList() {
        assertEquals(Destination.Inbox, inboxBodyIntent(context).opensTab())

        val add = inboxAddIntent(context, inboxListId = 42L)
        assertTrue(add.opensQuickAdd())
        assertEquals(42L, add.pinnedList())
    }

    /**
     * Review Focus 5: two instances of this widget, and two taps within one of them. A shared
     * request code would hand one target the other's pending intent - and the body and the + do
     * different things, so that is a tap that does the wrong job.
     */
    @Test
    fun twoInstancesDoNotShareARequestCode() {
        assertNotEquals(
            widgetRequestCode(WidgetKind.INBOX_BODY, 1),
            widgetRequestCode(WidgetKind.INBOX_BODY, 2),
        )
        assertNotEquals(
            widgetRequestCode(WidgetKind.INBOX_BODY, 1),
            widgetRequestCode(WidgetKind.INBOX_ADD, 1),
        )
        assertNotEquals(
            widgetRequestCode(WidgetKind.QUICK_ADD, 1),
            widgetRequestCode(WidgetKind.INBOX_BODY, 1),
        )
    }

    /**
     * Review Focus 4: a 2x2 box with every text size doubled. A long title must be cut with an
     * ellipsis rather than wrapped into rows that push the count and the + out of the widget.
     */
    @Test
    fun aLongTitleIsNotClippedMidWordAtTheLargestFontScale() {
        val huge = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { fontScale = 2f },
        )
        val long = "Zavolat na úřad kvůli tomu papíru, co přišel v pátek"

        val view = inflate(inboxWidgetContent(listOf(long, long, long)), from = huge)
            .laidOutAt(widthDp = 160, heightDp = 160)
        val row = view.findViewById<TextView>(R.id.widget_inbox_row_1)

        assertEquals("a title must not wrap", 1, row.lineCount)
        assertTrue(
            "a cut title must end in an ellipsis, not mid-word",
            row.layout.getEllipsisCount(0) > 0,
        )
        assertEquals("the widget must still be the box it was given", 160, (view.height / view.resources.displayMetrics.density).toInt())
    }

    /**
     * Review Focus 4's other half, which the case above cannot see.
     *
     * A row that does not fit is not a row that wraps - it is a row drawn outside the widget,
     * where the launcher clips it. So the widget has to ask for fewer rows, which is what
     * [rowsThatFit] is for: the box the launcher gave, and the text size Olda chose.
     *
     * 110 dp is this widget's own declared minimum, so it is a box a resize can really produce,
     * and `fontScale` 2 is the top of Android's accessibility slider.
     */
    @Test
    fun theRowsFitTheBoxAtEveryTextSize() {
        val scales = listOf(1f to context, 2f to context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { fontScale = 2f },
        ))
        val boxes = listOf(110, 160)
        val four = listOf("A", "B", "C", "D")

        scales.forEach { (scale, from) ->
            boxes.forEach { box ->
                val shown = rowsThatFit(heightDp = box, fontScale = scale, titles = four.size)
                val wanted = inflate(inboxWidgetContent(four, shown = shown), from = from)
                    .contentHeightDp(widthDp = box)

                assertTrue(
                    "at ${scale}x in a $box dp box the widget asks for $wanted dp of rows",
                    wanted <= box,
                )
            }
        }
    }

    /**
     * Review Focus 2 proper: the widget's own read path against a database with nothing in it -
     * which is what a widget placed before the app was ever opened finds.
     */
    @Test
    fun theWidgetReadsAnEmptyDatabaseWithoutThrowing() {
        val seeded = freshDatabase(seeded = true)

        val read = runBlocking {
            inboxWidgetRead(
                TaskRepository(seeded.taskDao(), Clock.systemUTC()),
                ListRepository(seeded.listDao(), seeded.groupDao(), seeded.headingDao()),
            )
        }

        assertEquals(emptyList<String>(), read.titles)
        assertTrue("a seeded database has an Inbox to pin", read.inboxListId > 0L)
    }

    /**
     * Review Focus 3, the half that was missing: the dot is the Inbox's own colour.
     *
     * Every other surface in the app draws an Inbox task with the Inbox's blue - the ring on a
     * row, the block in the Day view, the glance - because they all read `listColorHex`. The
     * widget drew the app's coral accent instead, which is the one colour the Inbox is not.
     *
     * A `ColorFilter` has no public getter for its colour, so the evidence is the pixel, as in
     * `QuickAddWidgetTest`.
     */
    @Test
    fun theDotIsTheInboxesOwnColourRatherThanTheAppsAccent() {
        val blue = parseHex(ListPalette[0].light.toHex())!!.toArgb()
        assertNotEquals("the case is vacuous if they are the same colour", palette.accent, blue)

        val view = inflate(inboxWidgetContent(listOf("A")), dotColor = blue)
            .laidOutAt(widthDp = 160, heightDp = 160)
        val dot = view.findViewById<View>(R.id.widget_inbox_dot)
        val drawn = Bitmap.createBitmap(dot.width, dot.height, Bitmap.Config.ARGB_8888)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { dot.draw(Canvas(drawn)) }

        assertEquals(blue, drawn.getPixel(dot.width / 2, dot.height / 2))
    }

    /** And that the colour comes out of the database rather than being guessed at. */
    @Test
    fun theReadCarriesTheInboxesOwnColour() {
        val seeded = freshDatabase(seeded = true)

        val read = runBlocking {
            inboxWidgetRead(
                TaskRepository(seeded.taskDao(), Clock.systemUTC()),
                ListRepository(seeded.listDao(), seeded.groupDao(), seeded.headingDao()),
            )
        }

        assertEquals(ListPalette[0].light.toHex(), read.inboxColorHex)
    }

    /**
     * A database that throws, which is what a widget refresh during a restore from Settings can
     * find. The read runs outside any lifecycle, so a throw there is not a lost refresh but a
     * dead process - "Tasks keeps stopping", for having a widget on the home screen.
     *
     * A closed database is the honest way to produce it: Room's own `IllegalStateException`,
     * raised by the real query, rather than a fake repository that throws where we expect.
     */
    @Test
    fun aDatabaseThatThrowsDrawsAnEmptyWidgetRatherThanKillingTheProcess() {
        val closed = freshDatabase(seeded = true)
        val tasks = TaskRepository(closed.taskDao(), Clock.systemUTC())
        val lists = ListRepository(closed.listDao(), closed.groupDao(), closed.headingDao())
        closed.close()

        val read = runBlocking { inboxWidgetReadOrEmpty(tasks, lists) }

        assertEquals(emptyList<String>(), read.titles)
        assertEquals(0L, read.inboxListId)
    }

    /** And with no Inbox row at all, which is what a database mid-migration or mid-restore can be. */
    @Test
    fun theWidgetReadsADatabaseWithNoInboxRowWithoutThrowing() {
        val bare = freshDatabase(seeded = false)

        val read = runBlocking {
            inboxWidgetRead(
                TaskRepository(bare.taskDao(), Clock.systemUTC()),
                ListRepository(bare.listDao(), bare.groupDao(), bare.headingDao()),
            )
        }

        assertEquals(emptyList<String>(), read.titles)
    }
}
