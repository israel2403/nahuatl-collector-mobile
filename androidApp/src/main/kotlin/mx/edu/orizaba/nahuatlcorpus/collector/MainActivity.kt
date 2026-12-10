package mx.edu.orizaba.nahuatlcorpus.collector

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import mx.edu.orizaba.nahuatlcorpus.collector.platform.CollectorAndroidApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { CollectorAndroidApp(::finish) }
    }
}
