package com.nexa.demo

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.gyf.immersionbar.ktx.immersionBar
import com.nexa.demo.databinding.ActivityWelcomeBinding
import com.nexa.demo.ui.ObsidianDotGridDrawable
import com.nexa.demo.utils.inflate

/**
 * First welcome screen matching the Clinical Obsidian Stitch redesign.
 */
class WelcomeActivity : AppCompatActivity() {

    private val binding: ActivityWelcomeBinding by inflate()
    private var isNavigating = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersionBar {
            statusBarColorInt(Color.parseColor("#08090C"))
            navigationBarColorInt(Color.parseColor("#08090C"))
            statusBarDarkFont(false)
            navigationBarDarkIcon(false)
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        // Apply crisp 16dp dotted obsidian background across full screen (edge-to-edge)
        binding.welcomeRoot.background = ObsidianDotGridDrawable(resources.displayMetrics.density)

        // Respect status bar and gesture navigation insets without clipping the dot-grid background
        ViewCompat.setOnApplyWindowInsetsListener(binding.welcomeSafeArea) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // Use bundled offline Doto SemiBold for the display headline
        binding.tvWelcomeHeadline.typeface = ResourcesCompat.getFont(this, R.font.doto_semibold)
        binding.btnGetStarted.setTextColor(Color.BLACK)

        // Tactile active:scale-95 press feedback matching the Stitch CTA interaction
        val pressInterpolator = DecelerateInterpolator()
        binding.btnGetStarted.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.95f)
                        .scaleY(0.95f)
                        .alpha(0.95f)
                        .setDuration(100L)
                        .setInterpolator(pressInterpolator)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setDuration(120L)
                        .setInterpolator(pressInterpolator)
                        .start()
                }
            }
            false
        }

        binding.btnGetStarted.setOnClickListener {
            if (isNavigating) return@setOnClickListener
            isNavigating = true
            startActivity(Intent(this, MainActivity::class.java))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(
                    OVERRIDE_TRANSITION_OPEN,
                    android.R.anim.fade_in,
                    android.R.anim.fade_out
                )
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
            finish()
        }
    }
}
