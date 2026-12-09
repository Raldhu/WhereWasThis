package com.example.wherewasthis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.wherewasthis.ui.library.LibraryScreen
import com.example.wherewasthis.ui.library.LibraryViewModel
import com.example.wherewasthis.ui.player.PlayerScreen
import com.example.wherewasthis.ui.player.PlayerViewModel
import com.example.wherewasthis.ui.search.GlobalSearchScreen
import com.example.wherewasthis.ui.search.GlobalSearchViewModel
import com.example.wherewasthis.ui.theme.WhereWasThisTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as WhereWasThisApp
        val container = app.container
        setContent {
            WhereWasThisTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = "library") {
                    composable("library") {
                        val vm: LibraryViewModel = viewModel(factory = viewModelFactory {
                            initializer { LibraryViewModel(container.api, container.serverPrefs) }
                        })
                        LibraryScreen(
                            vm,
                            onOpen = { nav.navigate("player/${it.id}") },
                            onSearch = { nav.navigate("search") },
                        )
                    }
                    composable("search") {
                        val vm: GlobalSearchViewModel = viewModel(factory = viewModelFactory {
                            initializer { GlobalSearchViewModel(container.api) }
                        })
                        GlobalSearchScreen(
                            vm,
                            onBack = { nav.popBackStack() },
                            onOpenAt = { hit -> nav.navigate("player/${hit.mediaId}?t=${hit.matchMs}") },
                        )
                    }
                    composable(
                        "player/{id}?t={t}",
                        arguments = listOf(
                            navArgument("id") { type = NavType.LongType },
                            navArgument("t") { type = NavType.LongType; defaultValue = 0L }, // start position, ms
                        ),
                    ) { entry ->
                        val id = entry.arguments!!.getLong("id")
                        val t = entry.arguments!!.getLong("t")
                        // Scoped to this back-stack entry: leaving the screen releases the player.
                        val vm: PlayerViewModel = viewModel(factory = viewModelFactory {
                            initializer { PlayerViewModel(app, container.api, id, t) }
                        })
                        PlayerScreen(vm, onBack = { nav.popBackStack() })
                    }
                }
            }
        }
    }
}
