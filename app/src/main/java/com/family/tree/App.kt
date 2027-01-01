package com.family.tree

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.family.tree.ui.AppUi
import dagger.hilt.android.*

@HiltAndroidApp class App : Application()

@AndroidEntryPoint class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) { super.onCreate(state); setContent { AppUi() } }
}
