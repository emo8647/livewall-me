package com.example.livewall

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder

// ---- AYARLAR ----
private const val LOCK_SCALE = 1.10f      // kilit ekranında duruş yakınlığı
private const val PUSH_SCALE = 1.7f       // açılırken maksimum yakınlaşma
private const val MAX_BLUR = 28f          // açılırken maksimum bulanıklık
private const val PUSH_MS = 380f          // yakınlaşma süresi
private const val BACK_MS = 600f          // ana ekrana geri oturma süresi
private const val BASE_SMOOTH = 0.15f     // kilit <-> ana ekran yumuşatma

class LiveWallService : WallpaperService() {
    override fun onCreateEngine(): Engine = E()

    inner class E : Engine() {
        private val choreo = Choreographer.getInstance()
        private val node = RenderNode("wall")
        private var bmp: Bitmap? = null
        private var visible = false
        private var w = 1
        private var h = 1
        private var base = LOCK_SCALE
        private var baseT = LOCK_SCALE
        private var animStart = -1L
        private var zoomExt = 0f
        private var lastScale = -1f
        private var lastBlur = -1f

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        animStart = -1L
                        baseT = LOCK_SCALE; base = LOCK_SCALE
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        animStart = SystemClock.uptimeMillis()
                        baseT = 1f
                        kick()
                    }
                }
            }
        }

        private val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                draw()
                if (visible) choreo.postFrameCallback(this)
            }
        }

        private fun kick() {
            if (visible) {
                choreo.removeFrameCallback(cb)
                choreo.postFrameCallback(cb)
            }
        }

        private fun locked(): Boolean {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            return km.isKeyguardLocked
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            val o = BitmapFactory.Options().apply { inScaled = false }
            bmp = BitmapFactory.decodeResource(resources, R.drawable.stock, o)
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, f: Int, width: Int, height: Int) {
            w = width; h = height; lastScale = -1f
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            choreo.removeFrameCallback(cb)
            if (v) {
                baseT = if (locked()) LOCK_SCALE else 1f
                if (animStart < 0) base = baseT
                lastScale = -1f
                choreo.postFrameCallback(cb)
            }
        }

        // Samsung gönderirse yedek olarak kullanılır
        override fun onZoomChanged(z: Float) { zoomExt = z.coerceIn(0f, 1f) }

        override fun onDestroy() {
            choreo.removeFrameCallback(cb)
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
            bmp?.recycle()
            super.onDestroy()
        }

        private fun draw() {
            val b = bmp ?: return
            base += (baseT - base) * BASE_SMOOTH

            var scale = base
            var blur = 0f

            if (animStart >= 0) {
                val t = (SystemClock.uptimeMillis() - animStart).toFloat()
                if (t < PUSH_MS) {
                    val p = t / PUSH_MS
                    val e = p * p
                    scale = 1f + (PUSH_SCALE - 1f) * e
                    blur = MAX_BLUR * e
                } else if (t < PUSH_MS + BACK_MS) {
                    val p = (t - PUSH_MS) / BACK_MS
                    val e = 1f - (1f - p) * (1f - p) * (1f - p)
                    scale = PUSH_SCALE + (1f - PUSH_SCALE) * e
                    blur = MAX_BLUR * (1f - e)
                } else {
                    animStart = -1L
                    base = 1f
                    scale = 1f
                }
            } else if (zoomExt > 0.01f) {
                scale = base + (PUSH_SCALE - base) * zoomExt * 0.5f
                blur = MAX_BLUR * zoomExt * 0.5f
            }

            if (scale == lastScale && blur == lastBlur) return
            lastScale = scale; lastBlur = blur

            node.setPosition(0, 0, w, h)
            val rc = node.beginRecording()
            val fit = maxOf(w / b.width.toFloat(), h / b.height.toFloat())
            val m = Matrix()
            m.postScale(fit, fit)
            m.postTranslate((w - b.width * fit) / 2f, (h - b.height * fit) / 2f)
            m.postScale(scale, scale, w / 2f, h / 2f)
            rc.drawBitmap(b, m, null)
            node.endRecording()
            node.setRenderEffect(
                if (blur > 0.5f) RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP) else null
            )

            val c = surfaceHolder.lockHardwareCanvas() ?: return
            try {
                c.drawRenderNode(node)
            } finally {
                surfaceHolder.unlockCanvasAndPost(c)
            }
        }
    }
}
