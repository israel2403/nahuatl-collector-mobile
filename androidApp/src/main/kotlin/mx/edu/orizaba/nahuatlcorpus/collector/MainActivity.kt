package mx.edu.orizaba.nahuatlcorpus.collector

import android.os.Bundle
import android.content.Intent
import mx.edu.orizaba.nahuatlcorpus.collector.platform.receivePushTap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import mx.edu.orizaba.nahuatlcorpus.collector.platform.CollectorAndroidApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        receivePushTap(this, intent)
        setContent { CollectorAndroidApp(::finish) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receivePushTap(this, intent)
    }
}
