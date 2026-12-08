package com.togetha.map

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private lateinit var services: AndroidAppServices

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        services = AndroidAppServices(this)
        setContent { TogethaMap(services.bridge) }
    }

    override fun onResume() {
        super.onResume()
        services.resumeTracking()
    }
}
