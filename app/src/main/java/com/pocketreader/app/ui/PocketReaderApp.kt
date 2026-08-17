package com.pocketreader.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pocketreader.app.ui.theme.PocketReaderTheme

@Composable
fun PocketReaderApp() {
    val navController = rememberNavController()
    PocketReaderTheme {
        NavHost(navController = navController, startDestination = "library") {
            composable("library") {
                LibraryScreen(
                    onOpenBook = { id -> navController.navigate("reader/$id") },
                    onOpenDict = { navController.navigate("dictionary") },
                    onOpenSettings = { navController.navigate("settings") },
                )
            }
            composable(
                route = "reader/{bookId}",
                arguments = listOf(navArgument("bookId") { type = NavType.LongType }),
            ) { entry ->
                ReaderScreen(
                    bookId = entry.arguments?.getLong("bookId") ?: 0L,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("dictionary") {
                DictionaryScreen(onBack = { navController.popBackStack() })
            }
            composable("settings") {
                SettingsScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}