package com.evati.part1

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.evati.part1.ui.EvatiNavGraph
import com.evati.part1.ui.theme.EvatiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as EvatiApplication
        setContent {
            EvatiTheme {
                EvatiNavGraph(app = app)
            }
        }
    }
}
