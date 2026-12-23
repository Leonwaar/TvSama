package fr.nekotv

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.hardware.Camera
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Local QR camera reader for pairing; the phone never needs an external scanner app.
 * The preview keeps the sensor's proportions (centre crop), follows the screen rotation,
 * focuses continuously and on touch, and can light the torch.
 */
@Suppress("DEPRECATION")
class PairQrScannerActivity : FragmentActivity(), SurfaceHolder.Callback {
    private var camera: Camera? = null
    private var cameraId = 0
    private var displayOrientation = 90
    private var previewWidth = 0
    private var previewHeight = 0
    private var continuousFocus = false
    private var torch = false
    private val handler = Handler(Looper.getMainLooper())
    // SurfaceView, not TextureView: camera frames go straight to the compositor. TextureView
    // crashed the render thread with some camera HALs (Waydroid) and costs a GPU copy per frame.
    private lateinit var preview: SurfaceView
    /** Clips the enlarged preview (centre crop) to the screen; touches and sizes are measured on it. */
    private lateinit var previewBox: FrameLayout
    private var surfaceReady = false
    private lateinit var frame: ViewfinderView
    private lateinit var message: TextView
    private lateinit var torchButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        preview = SurfaceView(this).apply { holder.addCallback(this@PairQrScannerActivity) }
        previewBox = FrameLayout(this).apply { clipChildren = true; addView(preview, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)) }
        frame = ViewfinderView(this)
        message = TextView(this).apply {
            text = "Visez le QR code affiché par la télévision"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(4))
        }
        val hint = TextView(this).apply {
            text = "Touchez l’image pour faire la mise au point"
            textSize = 13f
            setTextColor(0xB3FFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        fun pill(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(if (filled) Color.BLACK else Color.WHITE)
            minWidth = dp(120)
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(if (filled) Color.WHITE else 0x33FFFFFF)
            }
            isFocusable = true
            setOnClickListener { onClick() }
        }
        torchButton = pill("Lampe", false) { toggleTorch() }.apply { visibility = View.GONE }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(torchButton, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) })
            addView(pill("Annuler", true) { finish() })
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(message); addView(hint)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(previewBox, FrameLayout.LayoutParams(-1, -1))
            addView(frame, FrameLayout.LayoutParams(-1, -1))
            addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(actions, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(28) })
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(bars.left, bars.top, bars.right, 0)
            actions.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        // Rotation or resize: keep the centre crop right.
        previewBox.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) { if (camera == null) startCamera() else applyTransform() }
        }
        previewBox.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) { focusAt(event.x, event.y); view.performClick() }
            true
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == 1) {
            if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCamera()
            else message.text = "Autorisez la caméra pour scanner le QR code."
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) { surfaceReady = true; startCamera() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { surfaceReady = false; stopCamera() }
    override fun onPause() { stopCamera(); super.onPause() }
    override fun onResume() { super.onResume(); if (::preview.isInitialized && surfaceReady) startCamera() }

    private fun screenRotation(): Int = when (
        (if (android.os.Build.VERSION.SDK_INT >= 30) display?.rotation else windowManager.defaultDisplay.rotation) ?: Surface.ROTATION_0) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    private fun startCamera() {
        if (cameraPreviewUnsupported()) { message.text = "Caméra non prise en charge par Waydroid : scannez depuis un téléphone."; return }
        if (camera != null || !surfaceReady || previewBox.width == 0 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        var opened: Camera? = null
        try {
            val info = Camera.CameraInfo()
            cameraId = (0 until Camera.getNumberOfCameras()).firstOrNull {
                Camera.getCameraInfo(it, info); info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: 0
            Camera.getCameraInfo(cameraId, info)
            val device = Camera.open(cameraId)
            opened = device
            displayOrientation = cameraDisplayOrientation(info.orientation, screenRotation(), info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT)
            val parameters = device.parameters
            val sizes = parameters.supportedPreviewSizes.map { it.width to it.height }
            val (width, height) = choosePreviewSize(sizes, previewBox.width, previewBox.height, displayOrientation)
                ?: error("Aucun format caméra disponible")
            previewWidth = width; previewHeight = height
            parameters.setPreviewSize(width, height)
            parameters.previewFormat = ImageFormat.NV21
            val modes = parameters.supportedFocusModes.orEmpty()
            continuousFocus = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in modes || Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO in modes
            preferredFocusMode(modes)?.let { parameters.focusMode = it }
            if (parameters.isVideoStabilizationSupported) parameters.videoStabilization = false
            device.parameters = parameters
            torchButton.visibility = if (Camera.Parameters.FLASH_MODE_TORCH in parameters.supportedFlashModes.orEmpty()) View.VISIBLE else View.GONE
            device.setDisplayOrientation(displayOrientation)
            device.setPreviewDisplay(preview.holder)
            applyTransform()
            device.startPreview()
            camera = device
            if (!continuousFocus) scheduleAutoFocus()
            scanNextFrame()
        } catch (_: Exception) {
            if (camera == null) opened?.release()
            stopCamera()
            message.text = "Caméra indisponible sur cet appareil."
        }
    }

    /** Centre crop: the sensor image is enlarged without distortion until it covers the screen. */
    private fun applyTransform() {
        val boxWidth = previewBox.width; val boxHeight = previewBox.height
        if (previewWidth == 0 || boxWidth == 0) return
        val (scaleX, scaleY) = centerCropScale(previewWidth, previewHeight, boxWidth, boxHeight, displayOrientation)
        // The surface is made larger than the screen and centred; the box crops what overflows.
        val width = (boxWidth * scaleX).roundToInt(); val height = (boxHeight * scaleY).roundToInt()
        val params = preview.layoutParams as FrameLayout.LayoutParams
        if (params.width != width || params.height != height) preview.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.CENTER)
    }

    /** Cameras without continuous focus get a periodic refocus so a moving phone stays sharp. */
    private fun scheduleAutoFocus() {
        handler.postDelayed({
            val device = camera ?: return@postDelayed
            runCatching { device.autoFocus { _, _ -> scheduleAutoFocus() } }.onFailure { scheduleAutoFocus() }
        }, 1_500)
    }

    private fun focusAt(x: Float, y: Float) {
        val device = camera ?: return
        frame.showFocus(x, y)
        runCatching {
            val parameters = device.parameters
            if (Camera.Parameters.FOCUS_MODE_AUTO !in parameters.supportedFocusModes.orEmpty()) return
            val area = focusArea(x, y, previewBox.width, previewBox.height, previewWidth, previewHeight, displayOrientation)
            device.cancelAutoFocus()
            if (parameters.maxNumFocusAreas > 0) parameters.focusAreas = listOf(Camera.Area(area, 1000))
            if (parameters.maxNumMeteringAreas > 0) parameters.meteringAreas = listOf(Camera.Area(area, 1000))
            parameters.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
            device.parameters = parameters
            handler.removeCallbacksAndMessages(null)
            device.autoFocus { _, _ ->
                // Hold the tapped point a moment, then return to continuous focus.
                handler.postDelayed({ restoreFocus() }, 3_000)
            }
        }
    }

    private fun restoreFocus() {
        val device = camera ?: return
        runCatching {
            device.cancelAutoFocus()
            val parameters = device.parameters
            preferredFocusMode(parameters.supportedFocusModes.orEmpty())?.let { parameters.focusMode = it }
            if (parameters.maxNumFocusAreas > 0) parameters.focusAreas = null
            if (parameters.maxNumMeteringAreas > 0) parameters.meteringAreas = null
            device.parameters = parameters
        }
        if (!continuousFocus) scheduleAutoFocus()
    }

    private fun toggleTorch() {
        val device = camera ?: return
        runCatching {
            val parameters = device.parameters
            torch = !torch
            parameters.flashMode = if (torch) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF
            device.parameters = parameters
            torchButton.text = if (torch) "Éteindre" else "Lampe"
        }
    }

    private fun scanNextFrame() {
        val width = previewWidth
        val height = previewHeight
        camera?.setOneShotPreviewCallback { data, device ->
            Thread {
                val value = decodeQrFrame(data, width, height)
                runOnUiThread {
                    if (value != null) {
                        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_QR_VALUE, value))
                        finish()
                    } else if (camera === device) scanNextFrame()
                }
            }.start()
        }
    }

    private fun stopCamera() {
        handler.removeCallbacksAndMessages(null)
        camera?.let { device ->
            runCatching { device.cancelAutoFocus() }
            device.setPreviewCallback(null)
            device.stopPreview()
            device.release()
        }
        camera = null
        torch = false
        if (::torchButton.isInitialized) torchButton.text = "Lampe"
    }

    /** Darkens around a square target and draws its corners; shows where a touch focused. */
    private class ViewfinderView(context: android.content.Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val shade = Paint().apply { color = 0x99000000.toInt() }
        private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4 * density; strokeCap = Paint.Cap.ROUND
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2 * density }
        private var focus: Pair<Float, Float>? = null
        private val hide = Runnable { focus = null; invalidate() }

        fun showFocus(x: Float, y: Float) { focus = x to y; invalidate(); removeCallbacks(hide); postDelayed(hide, 1_200) }

        override fun onDraw(canvas: Canvas) {
            val side = minOf(width, height) * 0.68f
            val box = RectF((width - side) / 2, (height - side) / 2, (width + side) / 2, (height + side) / 2)
            val radius = 20 * density
            canvas.drawPath(Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                addRoundRect(box, radius, radius, Path.Direction.CW)
            }, shade)
            val arm = side * 0.14f
            for ((cx, cy) in listOf(box.left to box.top, box.right to box.top, box.left to box.bottom, box.right to box.bottom)) {
                val dx = if (cx == box.left) arm else -arm
                val dy = if (cy == box.top) arm else -arm
                canvas.drawLine(cx, cy + dy, cx, cy, corner)
                canvas.drawLine(cx, cy, cx + dx, cy, corner)
            }
            focus?.let { (x, y) -> canvas.drawCircle(x, y, 32 * density, ring) }
        }
    }

    companion object {
        const val EXTRA_QR_VALUE = "extra_qr_value"

        /** Rotation to apply to the sensor image so it is upright on screen. */
        internal fun cameraDisplayOrientation(sensor: Int, screen: Int, front: Boolean): Int =
            if (front) (360 - (sensor + screen) % 360) % 360 else (sensor - screen + 360) % 360

        /** Sharp enough for a QR code across the room, close to the screen's proportions, cheap to decode. */
        internal fun choosePreviewSize(sizes: List<Pair<Int, Int>>, viewWidth: Int, viewHeight: Int, orientation: Int): Pair<Int, Int>? {
            if (sizes.isEmpty()) return null
            val rotated = orientation % 180 != 0
            val (w, h) = if (rotated) viewHeight to viewWidth else viewWidth to viewHeight
            val target = if (w > 0 && h > 0) w.toDouble() / h else 16.0 / 9
            val usable = sizes.filter { (sw, sh) -> sw * sh in 640 * 480..1920 * 1080 }.ifEmpty { sizes }
            return usable.minByOrNull { (sw, sh) ->
                val area = sw.toDouble() * sh / (1280 * 720)
                // Too few pixels blurs a distant code more than extra pixels slow the decoder.
                abs(sw.toDouble() / sh - target) * 4 + if (area < 1) (1 - area) * 2 else (area - 1) / 2
            }
        }

        /** Per-axis TextureView scale that fills the view without distorting the image. */
        internal fun centerCropScale(previewWidth: Int, previewHeight: Int, viewWidth: Int, viewHeight: Int, orientation: Int): Pair<Float, Float> {
            val rotated = orientation % 180 != 0
            val bufferWidth = (if (rotated) previewHeight else previewWidth).toFloat()
            val bufferHeight = (if (rotated) previewWidth else previewHeight).toFloat()
            val scale = max(viewWidth / bufferWidth, viewHeight / bufferHeight)
            return bufferWidth * scale / viewWidth to bufferHeight * scale / viewHeight
        }

        /** A touched point mapped to the camera's -1000..1000 sensor coordinates. */
        internal fun focusArea(x: Float, y: Float, viewWidth: Int, viewHeight: Int, previewWidth: Int, previewHeight: Int, orientation: Int): Rect {
            val (scaleX, scaleY) = centerCropScale(previewWidth, previewHeight, viewWidth, viewHeight, orientation)
            // Position in the displayed (upright) image, -0.5..0.5 on each axis.
            val nx = (x - viewWidth / 2f) / (viewWidth * scaleX)
            val ny = (y - viewHeight / 2f) / (viewHeight * scaleY)
            val (u, v) = when (orientation) {
                90 -> ny to -nx
                180 -> -nx to -ny
                270 -> -ny to nx
                else -> nx to ny
            }
            val cx = (u * 2000).roundToInt().coerceIn(-900, 900)
            val cy = (v * 2000).roundToInt().coerceIn(-900, 900)
            return Rect(cx - 100, cy - 100, cx + 100, cy + 100)
        }

        internal fun preferredFocusMode(modes: List<String>): String? = listOf(
            Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE, Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO,
            Camera.Parameters.FOCUS_MODE_AUTO, Camera.Parameters.FOCUS_MODE_MACRO).firstOrNull { it in modes }

        internal fun decodeQrFrame(data: ByteArray, width: Int, height: Int): String? = try {
            val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
            val reader = QRCodeReader()
            runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source))).text }
                .getOrNull() ?: runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source.invert()))).text }
                .getOrNull() ?: reader.decode(BinaryBitmap(HybridBinarizer(source.rotateCounterClockwise()))).text
        } catch (_: Exception) { null }
    }
}

/**
 * Waydroid's emulated camera crashes its own graphics stack (render thread with TextureView, the
 * Wayland composer with SurfaceView), whatever the app does: no camera preview there.
 */
internal fun cameraPreviewUnsupported(device: String = android.os.Build.DEVICE.orEmpty(), product: String = android.os.Build.PRODUCT.orEmpty()) =
    device.contains("waydroid", ignoreCase = true) || product.contains("waydroid", ignoreCase = true)
