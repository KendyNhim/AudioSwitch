package dev.local.audioswitch

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView

/**
 * Dark pill above the navigation bar, same shape as OriginOS' own floating toast.
 * The island itself has no third-party API, so this is drawn as an accessibility
 * overlay from the service that already listens for the volume chord.
 */
class RouteFeedback(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private var view: View? = null
    private val hideTask = Runnable { hide() }

    fun show(state: RouteState) {
        main.post {
            hide()
            val wm = service.getSystemService(WindowManager::class.java) ?: return@post
            val pill = LayoutInflater.from(service).inflate(R.layout.overlay_feedback, null)
            pill.findViewById<ImageView>(R.id.feedback_icon).setImageResource(
                if (state == RouteState.SPEAKER) R.drawable.ic_notify_speaker else R.drawable.ic_notify_bluetooth
            )
            pill.findViewById<TextView>(R.id.feedback_title).setText(
                service.getString(
                    when (state) {
                        RouteState.SPEAKER -> R.string.feedback_speaker_title
                        RouteState.DEFAULT -> R.string.feedback_bluetooth_title
                        RouteState.UNKNOWN -> R.string.feedback_unknown_title
                    }
                )
            )
            pill.findViewById<TextView>(R.id.feedback_text).setText(
                service.getString(
                    when (state) {
                        RouteState.SPEAKER -> R.string.feedback_speaker_text
                        RouteState.DEFAULT -> R.string.feedback_bluetooth_text
                        RouteState.UNKNOWN -> R.string.feedback_unknown_text
                    }
                )
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = (92 * service.resources.displayMetrics.density).toInt()
            }
            try {
                wm.addView(pill, params)
                view = pill
                main.postDelayed(hideTask, 2000)
            } catch (_: Throwable) {
                view = null // window permission or token gone; the switch still happened
            }
        }
    }

    fun hide() {
        main.removeCallbacks(hideTask)
        view?.let { v ->
            try {
                service.getSystemService(WindowManager::class.java)?.removeView(v)
            } catch (_: Throwable) {
            }
        }
        view = null
    }
}
