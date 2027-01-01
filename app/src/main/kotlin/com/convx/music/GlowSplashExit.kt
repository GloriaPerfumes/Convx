package com.convx.music

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.splashscreen.SplashScreen

/**
 * Animate the actual native splash as the already-drawn app is revealed. The Android
 * animated vector can be skipped or finish early on some launchers; this explicit exit
 * animation is independent of it and never waits for network, playback or a timer.
 */
internal fun SplashScreen.installGlowExitAnimation() {
    setOnExitAnimationListener { provider ->
        if (!ValueAnimator.areAnimatorsEnabled()) {
            provider.remove()
            return@setOnExitAnimationListener
        }

        val icon = provider.iconView
        val splash = provider.view
        // A short two-beat motion followed by a zoom/fade onto the live screen.
        val scaleX = ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, 1.14f, 0.99f, 1.24f)
        val scaleY = ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, 1.14f, 0.99f, 1.24f)
        val rotation = ObjectAnimator.ofFloat(icon, View.ROTATION, 0f, -8f, 4f, 0f)
        listOf(scaleX, scaleY, rotation).forEach {
            it.duration = 480L
            it.interpolator = AccelerateDecelerateInterpolator()
        }
        val fade = ObjectAnimator.ofFloat(splash, View.ALPHA, 1f, 0f).apply {
            startDelay = 320L
            duration = 280L
            interpolator = DecelerateInterpolator()
        }

        AnimatorSet().apply {
            playTogether(scaleX, scaleY, rotation, fade)
            addListener(object : AnimatorListenerAdapter() {
                private var removed = false
                private fun removeSplash() {
                    if (removed) return
                    removed = true
                    provider.remove()
                }
                override fun onAnimationCancel(animation: Animator) = removeSplash()
                override fun onAnimationEnd(animation: Animator) = removeSplash()
            })
            start()
        }
    }
}
