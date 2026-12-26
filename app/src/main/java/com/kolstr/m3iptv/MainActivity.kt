package com.kolstr.m3iptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.kolstr.m3iptv.ui.LiveViewModel
import com.kolstr.m3iptv.ui.M3IptvApp
import com.kolstr.m3iptv.ui.theme.M3IptvTheme

class MainActivity : ComponentActivity() {
    private val viewModel: LiveViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            M3IptvTheme {
                M3IptvApp(viewModel)
            }
        }
    }
}
