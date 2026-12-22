package com.sitright.app.ui

sealed interface Screen {
    data object Home : Screen
    data object ManagedApps : Screen
    data object Settings : Screen
    data object Profiles : Screen
    data class Enrollment(val profileId: Long, val profileName: String) : Screen
    data object Records : Screen
}