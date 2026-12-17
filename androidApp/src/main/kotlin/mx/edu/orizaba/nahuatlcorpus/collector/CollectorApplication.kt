package mx.edu.orizaba.nahuatlcorpus.collector

import android.app.Application
import mx.edu.orizaba.nahuatlcorpus.collector.platform.initializeFirebase

class CollectorApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initializeFirebase(this)
    }
}
