package com.example

import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController

/**
 * Switches between top-level (bottom bar) destinations. The back stack is reset to the start
 * destination so that tabs do not pile up on top of each other.
 */
fun NavHostController.navigateToTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Opens the Professional Dashboard (the Activity screen) from the Profile destination.
 *
 * This pushes onto the current back stack instead of going through [navigateToTopLevel], so the
 * Profile entry stays underneath it. Back returns to the same Profile instance, with its state and
 * scroll position intact. `launchSingleTop` stops a second tap from stacking another copy.
 */
fun NavHostController.openProfileDashboard() {
    navigate(ROUTE_ACTIVITY) {
        launchSingleTop = true
    }
}
