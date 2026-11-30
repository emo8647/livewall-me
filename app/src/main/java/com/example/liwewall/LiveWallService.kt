package com.example.livewall

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder

private const val SRC = """
uniform float2 res;
uniform float time;
uniform float2 touch;
uniform float press;
uniform float zoom;
uniform float scroll;

half4 main(float2 fc) {
    float2 uv = fc / res;
    uv = (uv - 0.5) * (1.0 - zoom * 0.3) + 0.5;
    uv.x += (scroll - 0.5) * 0.1;
    float2 d = uv - touch / res;
    d.x *= res.x / res.y;
    float r = length(d);
    float wave = sin(r * 30.0 - time * 4.0) * exp(-r * 5.0) * press;
    uv += normalize(d + 0.0001) * wave * 0.02;
    float t = time * 0.3;
    float3 col = 0.5 + 0.5 * cos(t + uv.xyx * 3.0 + float3(0.0, 2.0, 4.0));
    col += float3(0.4, 0.6, 1.0) * exp(-r * 6.0) * (0.3 + press);
    return half4(half3(col * 0.8), 1.0);
}
"""

class LiveWallService : WallpaperService() {
    override fun onCreateEngine(): Engine = E()

    inner class E : Engine() {
        private val shader = RuntimeShader(SRC)
        private val paint = Paint()
        private val choreo = Choreographer.getInstance()
        private val t0 = SystemClock.uptimeMillis()
        private var visible = false
        private var w = 1f
        private var h = 1f
        private var tx = 0f
        private var ty = 0f
        private var press = 0f
        private var pressT = 0f
        private var zoom = 0f
        private var zoomT = 0f
        private var scroll = 0.5f

        private val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                draw()
                if (visible) choreo.postFrameCallback(this)
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, f: Int, width: Int, height: Int) {
            w = width.toFloat(); h = height.toFloat()
            tx = w / 2; ty = h / 2
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            choreo.removeFrameCallback(cb)
            if (v) choreo.postFrameCallback(cb)
        }

        override fun onTouchEvent(e: MotionEvent) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    tx = e.x; ty = e.y; pressT = 1f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pressT = 0f
            }
        }

        override fun onZoomChanged(z: Float) { zoomT = z }

        override fun onOffsetsChanged(xo: Float, yo: Float, xs: Float, ys: Float, xp: Int, yp: Int) {
            scroll = xo
        }

        override fun onDestroy() {
            choreo.removeFrameCallback(cb)
            super.onDestroy()
        }

        private fun draw() {
            press += (pressT - press) * 0.12f
            zoom += (zoomT - zoom) * 0.15f
            shader.setFloatUniform("res", w, h)
            shader.setFloatUniform("time", (SystemClock.uptimeMillis() - t0) / 1000f)
            shader.setFloatUniform("touch", tx, ty)
            shader.setFloatUniform("press", press)
            shader.setFloatUniform("zoom", zoom)
            shader.setFloatUniform("scroll", scroll)
            paint.shader = shader
            val c = surfaceHolder.lockHardwareCanvas() ?: return
            try {
                c.drawRect(0f, 0f, w, h, paint)
            } finally {
                surfaceHolder.unlockCanvasAndPost(c)
            }
        }
    }
}