package mx.edu.orizaba.nahuatlcorpus.collector

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.os.Bundle
import android.content.Intent
import android.view.View
import android.view.animation.AccelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import mx.edu.orizaba.nahuatlcorpus.collector.platform.CollectorAndroidApp
import mx.edu.orizaba.nahuatlcorpus.collector.platform.receivePushTap

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setOnExitAnimationListener(::revealApp)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        receivePushTap(this, intent)
        setContent { CollectorAndroidApp(::finish) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receivePushTap(this, intent)
    }

    // The logo grows a little and fades into the app. Short (under half a second), only when the app was not
    // already running, and skipped when the phone has animations turned off.
    private fun revealApp(splash: SplashScreenViewProvider) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            splash.remove()
            return
        }
        val icon: View = splash.iconView
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, LOGO_GROWTH),
                ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, LOGO_GROWTH),
                ObjectAnimator.ofFloat(splash.view, View.ALPHA, 1f, 0f),
            )
            duration = REVEAL_MILLIS
            interpolator = AccelerateInterpolator()
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = splash.remove()
            })
            start()
        }
    }

    private companion object {
        const val LOGO_GROWTH = 1.25f
        const val REVEAL_MILLIS = 400L
    }
}
