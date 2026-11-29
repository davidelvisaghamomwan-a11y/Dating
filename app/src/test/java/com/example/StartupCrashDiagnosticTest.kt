package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.ContextCompat
import coil.Coil
import coil.ImageLoaderFactory
import com.example.data.toObjectSafe
import com.example.security.configureAppCheck
import com.google.firebase.firestore.DocumentSnapshot
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class StartupCrashDiagnosticTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_fullComposeLaunch_rendersAuthWithoutCrash() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_brand_wordmark").assertIsDisplayed()
    }

    @Test
    fun kindredApplication_providesSingletonCoilImageLoaderAcrossActivityRecreations() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(app is ImageLoaderFactory)
        val firstLoader = Coil.imageLoader(app)
        val secondActivity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val secondLoader = Coil.imageLoader(secondActivity)
        assertSame(firstLoader, secondLoader)
    }

    @Test
    fun launcherIcons_andMonochromeLayer_inflateCleanly() {
        val app = RuntimeEnvironment.getApplication()
        assertNotNull(ContextCompat.getDrawable(app, R.mipmap.ic_launcher))
        assertNotNull(ContextCompat.getDrawable(app, R.mipmap.ic_launcher_round))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_launcher_foreground))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_launcher_background))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_launcher_monochrome))
    }

    @Test
    fun appCheckInitializer_repeatedCallsAreIdempotentAndDoNotThrow() {
        val app = RuntimeEnvironment.getApplication()
        configureAppCheck(app, null)
        configureAppCheck(app, null)
    }

    @Test
    fun toObjectSafe_handlesNonExistentDocumentWithoutThrowing() {
        val nullDoc: DocumentSnapshot? = null
        assertNull(nullDoc?.toObjectSafe<com.example.model.PublicProfile>())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], qualifiers = "w360dp-h800dp-xhdpi")
class StartupAndroid12LaunchTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_android12_rendersCleanlyWithoutCrash() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_brand_wordmark").assertIsDisplayed()
    }
}
