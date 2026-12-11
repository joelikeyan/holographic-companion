package com.cortana.hologram

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.cortana.hologram.room.CameraPose
import com.cortana.hologram.room.RoomCamera
import dev.offlineagent.ui.MainActivity as AgentActivity
import kotlin.math.cos
import kotlin.math.sin

class CompanionRoomActivity : Activity() {
    private lateinit var scene: RoomScene

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(11, 14, 32))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left + dp(20), bars.top + dp(12), bars.right + dp(20), bars.bottom + dp(12))
                insets
            }
        }
        content.addView(TextView(this).apply {
            text = "Companion room"
            textSize = 26f
            setTextColor(Color.WHITE)
        })
        scene = RoomScene(this).apply {
            angle = savedInstanceState?.getFloat("orbit") ?: .46f
            zoom = savedInstanceState?.getFloat("zoom") ?: 1f
        }
        content.addView(scene, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(LinearLayout(this).apply {
            addView(button("Rotate left") { scene.orbit(-.32f) }, weightedButton())
            addView(button("Rotate right") { scene.orbit(.32f) }, weightedButton())
        })
        content.addView(button("Task console") { openConsole("Task") })
        content.addView(button("Evidence explorer") { openConsole("Evidence") })
        content.addView(button("Local models") { openConsole("Models") })
        content.addView(button(getString(R.string.workspace_title)) { startActivity(Intent(this, WorkspaceActivity::class.java)) })
        setContentView(content)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putFloat("orbit", scene.angle)
        outState.putFloat("zoom", scene.zoom)
        super.onSaveInstanceState(outState)
    }

    private fun openConsole(tab: String) {
        startActivity(Intent(this, AgentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(AgentActivity.EXTRA_OPEN_TAB, tab))
        finish()
    }

    private fun weightedButton() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        minHeight = dp(48)
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private class RoomScene(context: Context) : View(context) {
        private data class Vertex(val x: Float, val y: Float, val z: Float)
        private data class Face(val vertices: List<Vertex>, val color: Int)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var lastX = 0f
        var angle = .46f
        var zoom = 1f
        private val camera = RoomCamera(180f * resources.displayMetrics.density)
        private var twoFingers = false

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun orbit(delta: Float) {
            angle = (angle + delta) % (2f * Math.PI.toFloat())
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0xff151839.toInt(),
                0xff0b0e20.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
            for (axis in -6..6) {
                val c = axis.toFloat()
                line(canvas, Vertex(c, 0f, -6f), Vertex(c, 0f, 6f))
                line(canvas, Vertex(-6f, 0f, c), Vertex(6f, 0f, c))
            }
            val faces =
                pedestal(-2.7f, -.8f, 0xff4375c9.toInt()) +
                    pedestal(0f, 1.5f, 0xff815bc1.toInt()) +
                    pedestal(2.7f, -.8f, 0xff38a1a7.toInt())
            faces.sortedByDescending { face -> face.vertices.map(::depth).average() }.forEach { face ->
                val points = face.vertices.map(::project)
                val shape = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                    close()
                }
                paint.color = face.color
                canvas.drawPath(shape, paint)
            }
        }

        private fun pedestal(x: Float, z: Float, color: Int): List<Face> {
            val r = .67f
            val height = if (x == 0f) 1.8f else 1.2f
            val floor = listOf(Vertex(x - r, 0f, z - r), Vertex(x + r, 0f, z - r),
                Vertex(x + r, 0f, z + r), Vertex(x - r, 0f, z + r))
            val top = floor.map { it.copy(y = height) }
            val shade = Color.rgb((Color.red(color) * .7f).toInt(), (Color.green(color) * .7f).toInt(),
                (Color.blue(color) * .7f).toInt())
            return floor.indices.map { i ->
                val next = (i + 1) % floor.size
                Face(listOf(floor[i], floor[next], top[next], top[i]), if (i % 2 == 0) color else shade)
            } + Face(top, color)
        }

        private fun depth(vertex: Vertex) = vertex.z * cos(angle) + vertex.x * sin(angle)

        private fun project(vertex: Vertex): PointF {
            val x = vertex.x * cos(angle) - vertex.z * sin(angle)
            val z = depth(vertex)
            val size = minOf(width, height) * .97f * zoom / (16f + z)
            return PointF(width * .5f + x * size, height * .56f + (z * .48f - vertex.y) * size)
        }

        private fun line(canvas: Canvas, a: Vertex, b: Vertex) {
            val from = project(a)
            val to = project(b)
            paint.strokeWidth = 1.4f
            paint.color = 0xff34426a.toInt()
            canvas.drawLine(from.x, from.y, to.x, to.y, paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 2) {
                    twoFingers = true
                    camera.begin(CameraPose(angle, zoom), event.getX(1) - event.x, event.getY(1) - event.y)
                }
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (twoFingers && event.pointerCount == 2) {
                    camera.update(event.getX(1) - event.x, event.getY(1) - event.y)?.let {
                        angle = it.angle
                        zoom = it.zoom
                        invalidate()
                    }
                } else if (event.pointerCount == 1) {
                    orbit((event.x - lastX) * .008f)
                }
                lastX = event.x
                true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2) {
                    lastX = event.getX(1 - event.actionIndex)
                    endGesture()
                }
                true
            }
            MotionEvent.ACTION_UP -> { endGesture(); performClick(); true }
            MotionEvent.ACTION_CANCEL -> { endGesture(); true }
            else -> super.onTouchEvent(event)
        }

        private fun endGesture() {
            camera.end()
            twoFingers = false
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
