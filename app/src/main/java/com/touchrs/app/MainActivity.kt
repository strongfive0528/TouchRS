package com.touchrs.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.touchrs.app.ui.MainViewModel
import com.touchrs.app.ui.screens.HomeScreen
import com.touchrs.app.ui.screens.ProfilesScreen
import com.touchrs.app.ui.screens.RegionEditorScreen
import com.touchrs.app.ui.screens.TuningScreen
import com.touchrs.app.ui.theme.TouchRsTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            TouchRsTheme(
                seedColorRgb = settings.themeSeedColorRgb,
                useDynamicColor = settings.useDynamicColor,
            ) {
                TouchRsRootScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionsAndBackend()
    }
}

private enum class TouchRsTab(val label: String, val icon: ImageVector) {
    HOME("控制", Icons.Rounded.Dashboard),
    REGION("区域", Icons.Rounded.CropFree),
    TUNING("调校", Icons.Rounded.Tune),
    PROFILES("配置", Icons.Rounded.FolderCopy),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchRsRootScreen(viewModel: MainViewModel) {
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tabs = TouchRsTab.entries

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("TouchRS") },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier.padding(innerPadding)
        when (tabs[selectedTabIndex]) {
            TouchRsTab.HOME -> HomeScreen(viewModel, contentModifier)
            TouchRsTab.REGION -> RegionEditorScreen(viewModel, contentModifier)
            TouchRsTab.TUNING -> TuningScreen(viewModel, contentModifier)
            TouchRsTab.PROFILES -> ProfilesScreen(viewModel, contentModifier)
        }
    }
}
