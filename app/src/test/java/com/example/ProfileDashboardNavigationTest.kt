package com.example

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.model.PublicProfile
import com.example.ui.screens.ActivityNotificationsScreen
import com.example.ui.screens.ProfileScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Navigation regression tests for Profile → Professional Dashboard (the Activity route) → Back.
 *
 * The graph mirrors MainActivity: Home is the start destination, Profile is a top-level tab, and
 * the dashboard is the Activity route. The Profile destination renders the real [ProfileScreen] and
 * its real banner, and the dashboard is the real [ActivityNotificationsScreen]. Back is exercised
 * through the screen's own BackHandler and onBack wiring, both for the toolbar arrow and the system
 * Back button.
 *
 * Limitation: the one line in MainActivity that wires the banner to navigation
 * (`onOpenActivity = { navController.openProfileDashboard() }`) lives in a private composable that
 * needs the full app and Firebase to compose, so these tests supply the same lambda themselves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ProfileDashboardNavigationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    /** Scroll state of the stub Profile. Captured from inside the destination, so it is the real one. */
    private var profileListState: LazyListState? = null

    private fun setGraph(profileContent: @Composable (NavHostController) -> Unit) {
        composeTestRule.setContent {
            MaterialTheme {
                navController = rememberNavController()
                NavHost(navController = navController, startDestination = ROUTE_HOME) {
                    composable(ROUTE_HOME) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text("home screen", modifier = Modifier.testTag("home_screen"))
                            Button(
                                onClick = { navController.navigateToTopLevel(ROUTE_PROFILE) },
                                modifier = Modifier.testTag("go_profile")
                            ) {
                                Text("Go to profile")
                            }
                        }
                    }

                    composable(ROUTE_PROFILE) {
                        profileContent(navController)
                    }

                    composable(ROUTE_ACTIVITY) {
                        ActivityNotificationsScreen(
                            activities = emptyList(),
                            followingIds = emptySet(),
                            followerIds = emptySet(),
                            profileByUid = emptyMap(),
                            onToggleFollow = {},
                            onOpenProfile = {},
                            onOpenReels = {},
                            onOpenExplore = {},
                            onBack = {
                                // Same logic as MainActivity's Activity onBack.
                                if (!navController.popBackStack()) {
                                    navController.navigateToTopLevel(ROUTE_HOME)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    private fun node(tag: String) = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)

    /** Switches to the Profile tab. Each test asserts on its own Profile tags. */
    private fun goToProfile() {
        node("go_profile").performClick()
        composeTestRule.waitForIdle()
    }

    private fun pressSystemBack() {
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
    }

    /** The real ProfileScreen, with the same banner→dashboard lambda MainActivity supplies. */
    private val realProfileWithDashboard: @Composable (NavHostController) -> Unit = { nav ->
        ProfileScreen(
            currentUserId = "me_1",
            userEmail = "alex@example.com",
            defaultDisplayName = "Alex",
            myProfile = PublicProfile(
                userId = "me_1",
                displayName = "Alex Morgan",
                username = "alex.morgan"
            ),
            onOpenActivity = { nav.openProfileDashboard() }
        )
    }

    private fun tapProfileDashboardBanner() {
        node("profile_insights_banner").performScrollTo().performClick()
        node("activity_screen").assertIsDisplayed()
    }

    @Test
    fun bannerThenToolbarBackArrowReturnsToProfileNotHome() {
        setGraph(realProfileWithDashboard)
        goToProfile()
        tapProfileDashboardBanner()

        node("activity_back_button").performClick()

        node("profile_screen").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("home_screen", useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("activity_screen", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(ROUTE_PROFILE, navController.currentDestination?.route)
    }

    @Test
    fun bannerThenSystemBackReturnsToProfileNotHome() {
        setGraph(realProfileWithDashboard)
        goToProfile()
        tapProfileDashboardBanner()

        pressSystemBack()

        node("profile_screen").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("home_screen", useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("activity_screen", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(ROUTE_PROFILE, navController.currentDestination?.route)
    }

    @Test
    fun profileCounterAndScrollPositionArePreservedAcrossDashboardRoundTrip() {
        setGraph { nav ->
            ProfileStub(
                onOpenDashboard = { nav.openProfileDashboard() },
                onListState = { profileListState = it }
            )
        }
        goToProfile()
        node("bump_counter").performClick()
        composeTestRule.onNodeWithText("Count 1", useUnmergedTree = true).assertIsDisplayed()

        node("profile_list").performScrollToIndex(120)
        composeTestRule.waitForIdle()
        val scrollBefore = profileListState?.firstVisibleItemIndex ?: -1
        assertTrue("Profile list should have scrolled before opening the dashboard", scrollBefore > 0)

        // The dashboard button lives in the first LazyColumn item and is off-screen after the
        // scroll assertion above. Navigate through the same route helper directly so this test
        // measures saved-state restoration rather than trying to tap an off-screen node.
        composeTestRule.runOnUiThread { navController.openProfileDashboard() }
        composeTestRule.waitForIdle()
        node("activity_screen").assertIsDisplayed()
        pressSystemBack()

        // Check the restored list position before scrolling back to the counter at the top.
        // The counter is in the first LazyColumn item and is correctly not displayed at item 120.
        // profileListState is re-captured on the restored composition, so this reads the live state.
        assertEquals(scrollBefore, profileListState?.firstVisibleItemIndex)

        node("profile_list").performScrollToIndex(0)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Count 1", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun repeatedDashboardOpenDoesNotStackDuplicateDashboards() {
        setGraph(realProfileWithDashboard)
        goToProfile()
        // Two opens in the same frame, as a double tap can produce. launchSingleTop must
        // collapse them into one dashboard entry.
        composeTestRule.runOnUiThread {
            navController.openProfileDashboard()
            navController.openProfileDashboard()
        }
        composeTestRule.waitForIdle()
        node("activity_screen").assertIsDisplayed()

        pressSystemBack()

        node("profile_screen").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("activity_screen", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun bannerWiredToTopLevelNavigationDropsProfileFromBackStack() {
        // Documents the original bug. The banner used the tab helper, which pops the stack back to
        // Home, so Back from the dashboard lands on Home. Kept as a guard against regressions.
        setGraph { nav ->
            ProfileScreen(
                currentUserId = "me_1",
                userEmail = "alex@example.com",
                defaultDisplayName = "Alex",
                myProfile = PublicProfile(userId = "me_1", displayName = "Alex Morgan", username = "alex.morgan"),
                onOpenActivity = { nav.navigateToTopLevel(ROUTE_ACTIVITY) }
            )
        }
        goToProfile()
        tapProfileDashboardBanner()

        pressSystemBack()

        node("home_screen").assertIsDisplayed()
    }
}

/**
 * Minimal Profile stand-in with a saveable counter and a long list. Its list state is created inside
 * the destination, so it is saved and restored by the NavHost like the real Profile's state.
 */
@Composable
private fun ProfileStub(
    onOpenDashboard: () -> Unit,
    onListState: (LazyListState) -> Unit
) {
    val listState = rememberLazyListState()
    // Keep screen state at the destination level. A LazyColumn item can leave composition when
    // scrolled off-screen, so state owned by a child inside that item is not a reliable
    // representation of profile state across navigation.
    var count by rememberSaveable { mutableStateOf(0) }
    SideEffect { onListState(listState) }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("profile_list")
    ) {
        item {
            Column {
                Button(onClick = onOpenDashboard, modifier = Modifier.testTag("open_dashboard")) {
                    Text("Professional dashboard")
                }
                Button(
                    onClick = { count++ },
                    modifier = Modifier.testTag("bump_counter")
                ) {
                    Text("Count $count")
                }
            }
        }
        items(200) { index ->
            Text("Post $index")
        }
    }
}
