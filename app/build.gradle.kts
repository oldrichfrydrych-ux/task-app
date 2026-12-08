import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Release signing reads root-level `keystore.properties` (git-ignored). **One key for both this
// app and Do-day**, and that is not a preference: the shared Inbox is guarded by a `signature`
// permission, which Android grants only to an app carrying the *same* signing certificate. Two
// keys and the contract would work on the debug pair and nowhere else. How the key is made, where
// it is kept and what happens if it is lost is written down once, in Do-day's `docs/signing.md`.
//   storeFile=C:/Users/Oldas/keys/olda-release.p12
//   storePassword=...
//   keyAlias=olda
//   keyPassword=...
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val hasReleaseKey = keystoreProps.getProperty("storeFile") != null

// A half-written file, or one pointing at a key that has been moved, used to fail deep inside the
// signing task with a message about a null password. Say which line is wrong, before anything is
// built - an APK signed with the wrong key cannot be installed over one signed with the right
// one, so this is worth stopping for.
if (hasReleaseKey) {
    val blank = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
        .filter { keystoreProps.getProperty(it).isNullOrBlank() }
    require(blank.isEmpty()) {
        "keystore.properties has no ${blank.joinToString(", ")} - see Do-day's docs/signing.md"
    }
    val store = rootProject.file(keystoreProps.getProperty("storeFile"))
    require(store.exists()) {
        "keystore.properties points at ${store.absolutePath}, which is not there - see Do-day's docs/signing.md"
    }
}

android {
    namespace = "cz.olda.tasks"
    compileSdk {
        // 37.2, not 37.0: Compose 1.13 (the BOM bumped on 1 December for Material 3 Expressive)
        // refuses to be compiled against anything below 37.1. What the app *runs* on is
        // unchanged — minSdk 29, targetSdk 37.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "cz.olda.tasks"
        minSdk = 29
        targetSdk = 37
        // One per phase that reaches the phone, so Android's app info says which build this is and
        // each new APK installs over the last. 22 / "0.19" is the Statistics screen, behind a
        // row in Settings: how much got done and how evenly, how much of it landed on the day it
        // was due, which lists the work went to, what is waiting now, and planned time finished
        // against planned time blocked out. Underneath it, a task ticked in Gmail is stamped with
        // the time Google says it was ticked rather than the time the phone found out, so a week of
        // counts is honest about when the work happened - the one change in this release that is
        // not on a screen of its own. 17 / "0.17" is the door to Do-day: a content
        // provider behind a signature permission that offers this app's dated tasks, its Inbox and
        // the standing goals Do-day keeps here from now on. Nothing in this app looks different
        // for it - the other app is what changes.
        // 16 / "0.16" is the fold reaching the strip it was
        // missing from: the Day view's overdue tasks, which on Olda's Today are nearly all of
        // them, had no fold at all - a ticked row was simply absent from the next list and the
        // gap shut in one frame. The holding now lives in FoldingRows.kt and both lists use it.
        // 15 / "0.15" never got a release; it is folded into this one. It is the fold a person
        // can follow: a
        // ticked row lost 90% of its height in four frames and had done since the animation was
        // written, which is what Olda saw the moment 0.14's notes told him to look at it. The two
        // sides of the fold now have their own springs - the exit critically damped, so it cannot
        // undershoot and sit invisibly at zero. 14 / "0.14" is the tidying pass: animations that
        // stop when they look stopped rather than running on for about a third of a second after
        // the last visible pixel has moved, and the due-day formatter built once per language
        // instead of once per date. A third finding - marking the screens' state classes
        // @Immutable - was withdrawn: the Compose compiler's own report says all 132 composables
        // are already skippable. 13 / "0.13" is the swipe pill settling: it is drawn
        // only inside the gap the thumb has opened, so the returning row wipes it away instead of
        // it floating over a row that has no background of its own and then vanishing all at once
        // - the first thing Olda saw when he used 0.12. 12 / "0.12" is gesta na řádku: two swipes
        // whose actions he picks in Nastavení, a long press with all four, a reschedule sheet, and
        // a gesture that slips one occurrence of a repeat while an edit still moves the series.
        // 11 / "0.11" is the app's own icon in place of
        // Android Studio's robot: the Today screen in miniature, the direction Olda picked out of
        // four, with a third layer drawn for themed icons - the one the template had pointing at
        // the foreground. 10 / "0.10" is the app's voice: six sounds of its
        // own, generated from the sound design's numbers, a three-way Zvuky setting, haptics on a
        // tick and a drop, and reminders ringing in the app's tone rather than Android's — which
        // cost a new notification channel, because a channel's sound cannot be changed once it
        // exists. 9 / "0.9" is the colour picker coming to the thumb:
        // tapping a priority's colour row scrolls its picker into view instead of opening it below
        // the bottom of the screen, and the Settings colour test is green again after eight days
        // red — it had been accusing a screen that worked. 8 / "0.8" was Phase 4 alive: the Google
        // Cloud project built, the first sync run against his account, and the edit-debounced run
        // no longer cancelling itself. 7 / "0.7" was the look settling: six themes with a custom
        // editor behind a Settings screen that can finally be opened, the add-task sheet rebuilt
        // as a page rather than a strip, and the task page as four cards with the priority back as
        // a colour. 6 / "0.6" was the Day view finished. 1.0 is for when it has replaced TickTick.
        // 21 / "0.18" is capture from anywhere: a 4x1 quick-add widget, a 2x2 Inbox widget, an
        // *Add task* tile in the quick-settings shade, and this app's name in every other app's
        // share sheet - four doors into the one sheet, none of which overwrites a draft already
        // in it. The widgets take their colours from the chosen theme's half and follow Room's
        // invalidation tracker instead of a timer, so a task ticked in Gmail reaches the home
        // screen. Underneath it, the sound player is no longer built on every process start,
        // which a widget's broadcast is.
        // 20 / "0.17.3" is the flick that did nothing: *Zítra* and *Přeplánovat* spring the row
        // back, which takes about 200 ms, and a second flick the same way inside that window was
        // swallowed whole - the latch that stops one flick firing eight times had not let go yet.
        // Underneath it, an edit that drops a slipped repeat is one write rather than two, so the
        // row can no longer be left holding its old date with no anchor.
        // 19 / "0.17.2" is the fold reaching the last task of a day - in Upcoming a day
        // whose only task was ticked went with it in one frame - and the Inbox's empty words
        // keeping their distance from a row that is still folding. Two defects the lazy-list
        // review had deferred, plus the swipe mapping no longer recomposing the whole app on
        // every pick in Settings. 18 / "0.17.1" was never published: it carried exactly what
        // 0.17 carried, and existed only so one file could be told from the other.
        versionCode = 22
        versionName = "0.19"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Without a release key (e.g. CI), fall back to the debug key so the APK is still
            // installable - which is what this app did by hand until Phase 4b.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
            optimization {
                enable = true
                // No packageScope. Listing androidx/kotlin/kotlinx here let R8 repackage
                // library classes across their own package boundaries, and the app died on
                // launch with "Class kotlin.collections.g extended by class xl is
                // inaccessible" - package-private access broken by the move. Verified by
                // building, signing and launching: with this line, it crashes; without it,
                // it starts.
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }
    buildFeatures {
        compose = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/**
 * The app's sounds are generated, not recorded: `ToneGenerator` writes them into `res/raw` from the
 * numbers in the Zvukový profil design. The files are committed, so this runs only when a tone is
 * being tuned — hence the exclude below, which keeps a normal test run from rewriting them.
 *
 * `ToneGeneratorWriter` is shaped as a test because that is how Gradle runs a class with the
 * module's own classpath. There is no ffmpeg, oggenc or Python on this PC, which is why the output
 * is WAV rather than the design's .ogg.
 */
// Inside afterEvaluate because the Android plugin registers `testDebugUnitTest` after this file is
// evaluated: reaching for it any earlier fails with "Task with name 'testDebugUnitTest' not found".
afterEvaluate {
    val unitTest = tasks.named<Test>("testDebugUnitTest")

    unitTest.configure {
        filter { excludeTestsMatching("cz.olda.tasks.sound.ToneGeneratorWriter") }
    }

    tasks.register<Test>("generateSounds") {
        group = "build"
        description = "Writes the app's sounds into app/src/main/res/raw from the tone generator."
        testClassesDirs = unitTest.get().testClassesDirs
        classpath = unitTest.get().classpath
        dependsOn(unitTest.get().dependsOn)
        filter { includeTestsMatching("cz.olda.tasks.sound.ToneGeneratorWriter") }
        // The point of the task is the side effect, so it never has nothing to do.
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(platform(libs.kotlinx.serialization.bom))
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.ktor.bom))
    testImplementation(libs.ktor.client.mock)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}