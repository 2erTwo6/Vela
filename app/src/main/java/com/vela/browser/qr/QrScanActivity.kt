package com.vela.browser.qr

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Camera
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vela.browser.*

/**
 * Full-screen QR scanner.
 *
 * Uses the platform camera (no CameraX / Play Services) and decodes frames with ZXing on a
 * background worker thread.  A system image picker is offered as well, so the feature keeps
 * working on devices without a usable camera.
 */
class QrScanActivity : Activity(), SurfaceHolder.Callback, Camera.PreviewCallback {

    companion object {
        const val EXTRA_RESULT = "qr_scan_result"
        private const val REQ_CAMERA = 901
        private const val REQ_PICK_IMAGE = 902
        private const val KEY_PERMISSION_REQUESTED = "qr_permission_requested"
        private const val KEY_PERMISSION_DENIED = "qr_permission_denied"
    }

    private lateinit var root: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private lateinit var overlay: ScanOverlayView
    private lateinit var topBar: LinearLayout
    private lateinit var hint: TextView
    private lateinit var statePanel: LinearLayout
    private lateinit var stateTitle: TextView
    private lateinit var stateMessage: TextView
    private lateinit var statePrimary: TextView
    private lateinit var stateSecondary: TextView
    private lateinit var torchButton: ImageView

    // Camera objects and all Camera API calls live on the camera thread. The volatile copies
    // below are the only state the UI thread needs while drawing the preview/overlay.
    private var camera: Camera? = null
    private var cameraInfo: Camera.CameraInfo? = null
    private var previewing = false
    @Volatile
    private var displayOrientation = 90
    @Volatile
    private var previewWidth = 0
    @Volatile
    private var previewHeight = 0
    @Volatile
    private var surfaceReady = false
    @Volatile
    private var paused = false
    @Volatile
    private var handled = false
    @Volatile
    private var cameraFailed = false
    @Volatile
    private var flashOn = false
    @Volatile
    private var hasFlash = false
    private var permissionRequested = false
    private var permissionDenied = false
    private var lastFrameAt = 0L

    private val cameraThread = HandlerThread("vela-qr-camera").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val workerThread = HandlerThread("vela-qr-scan").apply { start() }
    private val worker = Handler(workerThread.looper)

    // =====================================================================================
    // Lifecycle
    // =====================================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Vela_Dark)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        // Needs the decor view created by setContentView() before touching the insets controller.
        setupSystemBars()
        permissionRequested =
            savedInstanceState?.getBoolean(KEY_PERMISSION_REQUESTED) == true
        permissionDenied =
            savedInstanceState?.getBoolean(KEY_PERMISSION_DENIED) == true
        surfaceView.holder.addCallback(this)

        if (hasCameraPermission()) {
            hideStatePanel()
        } else {
            showPermissionPanel()
            if (!permissionRequested) requestCameraPermission()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_PERMISSION_REQUESTED, permissionRequested)
        outState.putBoolean(KEY_PERMISSION_DENIED, permissionDenied)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        paused = false
        overlay.start()
        if (hasCameraPermission()) {
            if (!cameraFailed) {
                hideStatePanel()
                scheduleCameraSync()
            } else {
                showCameraErrorPanel()
            }
        } else {
            showPermissionPanel()
        }
    }

    override fun onPause() {
        paused = true
        overlay.stop()
        cameraHandler.post { closeCamera() }
        super.onPause()
    }

    override fun onDestroy() {
        cameraHandler.post { closeCamera() }
        overlay.stop()
        cameraThread.quitSafely()
        workerThread.quitSafely()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        cameraHandler.post {
            val info = cameraInfo
            if (info != null && camera != null) {
                displayOrientation = computeDisplayOrientation(info)
                try {
                    camera?.setDisplayOrientation(displayOrientation)
                } catch (_: Throwable) {
                }
            }
            runOnUiThread { updatePreviewLayout() }
        }
        overlay.invalidate()
    }

    private fun setupSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            window.insetsController?.apply {
                // The scanner is always dark, so keep the system bar icons light.
                setSystemBarsAppearance(
                    0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_DEFAULT
            }
        } else {
            window.statusBarColor = Color.BLACK
            window.navigationBarColor = Color.BLACK
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = 0
        }
    }

    // =====================================================================================
    // UI
    // =====================================================================================

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surfaceView = SurfaceView(this)
        root.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        overlay = ScanOverlayView(this)
        root.addView(
            overlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        hint = TextView(this).apply {
            text = "将二维码放入框内，即可自动扫描"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = roundBg(0x99000000.toInt(), dp(20))
            setPadding(dp(16), dp(9), dp(16), dp(9))
        }
        root.addView(
            hint,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(36)
                leftMargin = dp(24)
                rightMargin = dp(24)
            }
        )

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x99000000.toInt())
        }
        topBar.addView(
            iconButton(R.drawable.ic_ui_toolbar_back, "返回") { finish() },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        topBar.addView(
            TextView(this).apply {
                text = "扫描二维码"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(4), 0, dp(4), 0)
            },
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )
        torchButton = iconButton(R.drawable.ic_ui_flashlight, "打开闪光灯") { toggleTorch() }
        torchButton.visibility = View.GONE
        topBar.addView(torchButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        topBar.addView(
            iconButton(R.drawable.ic_image, "从相册选择图片") { pickImage() },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        root.addView(
            topBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        statePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(0xFF0E0E10.toInt())
            setPadding(dp(32), dp(120), dp(32), dp(80))
            isClickable = true
            visibility = View.GONE
        }
        statePanel.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_ui_menu_scan)
                setColorFilter(0xFF8FA9FF.toInt())
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(dp(64), dp(64))
        )
        stateTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(8))
        }
        statePanel.addView(
            stateTitle,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        stateMessage = TextView(this).apply {
            setTextColor(0xB3FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            maxWidth = dp(300)
        }
        statePanel.addView(
            stateMessage,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        statePrimary = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = roundBg(0xFF6F8DE1.toInt(), dp(22))
            setPadding(dp(24), dp(12), dp(24), dp(12))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
        }
        statePanel.addView(
            statePrimary,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(26)
                leftMargin = dp(8)
                rightMargin = dp(8)
            }
        )
        stateSecondary = TextView(this).apply {
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(14))
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
        }
        statePanel.addView(
            stateSecondary,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        )
        root.addView(
            statePanel,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // The state panel fills the window, so keep the navigation bar above it for the back button.
        topBar.bringToFront()

        setContentView(root)

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                topBar.setPadding(
                    bars.left.coerceAtLeast(dp(4)),
                    bars.top,
                    bars.right.coerceAtLeast(dp(4)),
                    0
                )
                val hintLp = hint.layoutParams as FrameLayout.LayoutParams
                hintLp.leftMargin = dp(24) + bars.left
                hintLp.rightMargin = dp(24) + bars.right
                hintLp.bottomMargin = dp(36) + bars.bottom
                hint.layoutParams = hintLp
                statePanel.setPadding(
                    dp(32) + bars.left,
                    bars.top + dp(96),
                    dp(32) + bars.right,
                    bars.bottom + dp(64)
                )
                insets
            }
            root.requestApplyInsets()
        }
    }

    private fun iconButton(iconRes: Int, description: String, onClick: () -> Unit): ImageView {
        return ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(Color.WHITE)
            setPadding(dp(13), dp(13), dp(13), dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            isFocusable = true
            foreground = ripple(true)
            contentDescription = description
            setOnClickListener { onClick() }
        }
    }

    private fun showStatePanel(
        title: String,
        message: String,
        primary: String,
        onPrimary: () -> Unit,
        secondary: String,
        onSecondary: () -> Unit
    ) {
        stateTitle.text = title
        stateMessage.text = message
        statePrimary.text = primary
        statePrimary.setOnClickListener { onPrimary() }
        stateSecondary.text = secondary
        stateSecondary.setOnClickListener { onSecondary() }
        statePanel.visibility = View.VISIBLE
        hint.visibility = View.GONE
    }

    private fun hideStatePanel() {
        if (statePanel.visibility != View.GONE) statePanel.visibility = View.GONE
        if (hint.visibility != View.VISIBLE) hint.visibility = View.VISIBLE
    }

    // =====================================================================================
    // Permission / gallery fallback
    // =====================================================================================

    private fun hasCameraPermission(): Boolean =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun requestCameraPermission() {
        permissionRequested = true
        cameraFailed = false
        try {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        } catch (_: Throwable) {
            showCameraErrorPanel()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAMERA) return
        if (hasCameraPermission()) {
            hideStatePanel()
            scheduleCameraSync()
        } else {
            permissionDenied = true
            showPermissionPanel()
        }
    }

    private fun showPermissionPanel() {
        if (::statePanel.isInitialized.not() || isFinishing) return
        val permanentlyDenied =
            permissionDenied && permissionRequested &&
                !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        showStatePanel(
            title = "需要相机权限",
            message = "开启相机权限后即可使用相机扫描二维码，也可以从相册选择图片识别。",
            primary = if (permanentlyDenied) "去设置" else "允许使用相机",
            onPrimary = {
                if (permanentlyDenied) openAppSettings() else requestCameraPermission()
            },
            secondary = "从相册选择图片",
            onSecondary = { pickImage() }
        )
    }

    private fun showCameraErrorPanel() {
        showStatePanel(
            title = "无法使用相机",
            message = "请检查相机是否被其他应用占用，或改从相册选择图片识别二维码。",
            primary = "重试",
            onPrimary = {
                cameraFailed = false
                hideStatePanel()
                scheduleCameraSync()
            },
            secondary = "从相册选择图片",
            onSecondary = { pickImage() }
        )
    }

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Throwable) {
            toast("无法打开系统设置")
        }
    }

    private fun pickImage() {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(intent, "选择图片"), REQ_PICK_IMAGE)
        } catch (_: Throwable) {
            toast("无法打开相册")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_IMAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        AppToast.show(this, "正在识别图片中的二维码…", 4000L)
        Thread({
            val text = QrCode.decodeImageUri(applicationContext, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (text != null) finishWithResult(text)
                else toast("未在图片中识别到二维码")
            }
        }, "vela-qr-image").start()
    }

    // =====================================================================================
    // Camera
    // =====================================================================================

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        scheduleCameraSync()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The preview buffer is sized when the camera opens; no action is needed here.
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        cameraHandler.post { closeCamera() }
    }

    /** Queue a camera sync on the camera thread so opening/configuring never blocks the UI. */
    private fun scheduleCameraSync() {
        cameraHandler.post { syncCamera() }
    }

    private fun syncCamera() {
        if (handled || paused || !surfaceReady || cameraFailed || !hasCameraPermission()) {
            closeCamera()
            return
        }
        if (camera != null) return
        if (openCamera()) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed && !handled) {
                    hideStatePanel()
                    updateTorchButton()
                    updatePreviewLayout()
                    root.post { updatePreviewLayout() }
                }
            }
        } else {
            cameraFailed = true
            runOnUiThread {
                if (!isFinishing && !isDestroyed && !handled) showCameraErrorPanel()
            }
        }
    }

    private fun openCamera(): Boolean {
        if (camera != null) return true
        val count = try {
            Camera.getNumberOfCameras()
        } catch (_: Throwable) {
            0
        }
        if (count <= 0) return false

        var chosen = -1
        var info: Camera.CameraInfo? = null
        for (i in 0 until count) {
            val ci = Camera.CameraInfo()
            try {
                Camera.getCameraInfo(i, ci)
            } catch (_: Throwable) {
                continue
            }
            if (ci.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                chosen = i
                info = ci
                break
            }
        }
        if (chosen < 0) {
            for (i in 0 until count) {
                val ci = Camera.CameraInfo()
                try {
                    Camera.getCameraInfo(i, ci)
                } catch (_: Throwable) {
                    continue
                }
                chosen = i
                info = ci
                break
            }
        }
        if (chosen < 0 || info == null) return false

        val cam = try {
            Camera.open(chosen)
        } catch (_: Throwable) {
            null
        } ?: return false

        return try {
            camera = cam
            cameraInfo = info
            displayOrientation = computeDisplayOrientation(info)
            configureCamera(cam)
            cam.setDisplayOrientation(displayOrientation)
            cam.setPreviewCallbackWithBuffer(this)
            val buffer = ByteArray(previewWidth * previewHeight * 3 / 2)
            cam.addCallbackBuffer(buffer)
            cam.setPreviewDisplay(surfaceView.holder)
            previewing = true
            cam.startPreview()
            hasFlash = try {
                cam.parameters.supportedFlashModes?.contains(Camera.Parameters.FLASH_MODE_TORCH) == true
            } catch (_: Throwable) {
                false
            }
            flashOn = false
            true
        } catch (_: Throwable) {
            closeCamera()
            false
        }
    }

    private fun configureCamera(cam: Camera) {
        val params = cam.parameters
        val size = choosePreviewSize(params.supportedPreviewSizes) ?: params.previewSize
        if (size != null) {
            params.setPreviewSize(size.width, size.height)
            params.previewFormat = android.graphics.ImageFormat.NV21
        }
        cam.setParameters(params)

        val actual = cam.parameters.previewSize
        if (actual != null) {
            previewWidth = actual.width
            previewHeight = actual.height
        }
        if (previewWidth <= 0 || previewHeight <= 0) {
            previewWidth = size?.width ?: 640
            previewHeight = size?.height ?: 480
        }

        // Continuous autofocus is optional; ignore devices that reject the combination.
        try {
            val focus = cam.parameters
            val modes = focus.supportedFocusModes
            val mode = when {
                modes == null -> null
                modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) ->
                    Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO) ->
                    Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
                modes.contains(Camera.Parameters.FOCUS_MODE_AUTO) ->
                    Camera.Parameters.FOCUS_MODE_AUTO
                else -> null
            }
            if (mode != null) {
                focus.focusMode = mode
                cam.setParameters(focus)
            }
        } catch (_: Throwable) {
        }
    }

    private fun choosePreviewSize(sizes: List<Camera.Size>?): Camera.Size? {
        if (sizes.isNullOrEmpty()) return null
        val capped = sizes.filter {
            it.width > 0 && it.height > 0 && maxOf(it.width, it.height) in 640..1280
        }
        val pool = capped.ifEmpty { sizes }
        // Prefer a ~16:9 preview: it fills a modern phone screen with less center-cropping while
        // staying in a resolution range that decodes comfortably on the worker thread.
        return pool.maxByOrNull { s ->
            val ratio = maxOf(s.width, s.height).toFloat() / minOf(s.width, s.height)
            val aspectScore = if (ratio in 1.55f..1.9f) 1.0f else 0.75f
            (s.width.toLong() * s.height * (aspectScore * 1000f)).toLong()
        }
    }

    private fun computeDisplayOrientation(info: Camera.CameraInfo): Int {
        @Suppress("DEPRECATION")
        val rotation = windowManager.defaultDisplay.rotation
        val degrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            (info.orientation + degrees) % 360
        } else {
            (info.orientation - degrees + 360) % 360
        }
    }

    private fun updatePreviewLayout() {
        if (previewWidth <= 0 || previewHeight <= 0) return
        if (root.width <= 0 || root.height <= 0) return
        val swapped = displayOrientation % 180 != 0
        val pw = if (swapped) previewHeight else previewWidth
        val ph = if (swapped) previewWidth else previewHeight
        val previewAspect = pw.toFloat() / ph
        val parentAspect = root.width.toFloat() / root.height
        val lp = surfaceView.layoutParams as FrameLayout.LayoutParams
        if (parentAspect > previewAspect) {
            lp.height = root.height
            lp.width = (root.height * previewAspect).toInt().coerceAtLeast(1)
        } else {
            lp.width = root.width
            lp.height = (root.width / previewAspect).toInt().coerceAtLeast(1)
        }
        lp.gravity = Gravity.CENTER
        surfaceView.layoutParams = lp
    }

    /** Runs on the camera thread only. */
    private fun closeCamera() {
        val cam = camera
        camera = null
        previewing = false
        flashOn = false
        if (cam != null) {
            try {
                cam.setPreviewCallbackWithBuffer(null)
            } catch (_: Throwable) {
            }
            try {
                cam.stopPreview()
            } catch (_: Throwable) {
            }
            try {
                cam.release()
            } catch (_: Throwable) {
            }
        }
        runOnUiThread {
            if (!isFinishing && !isDestroyed && ::torchButton.isInitialized) updateTorchButton()
        }
    }

    private fun toggleTorch() {
        if (!hasFlash || camera == null) return
        cameraHandler.post {
            val cam = camera
            if (cam == null || !hasFlash) return@post
            val next = !flashOn
            try {
                val params = cam.parameters
                params.flashMode = if (next) {
                    Camera.Parameters.FLASH_MODE_TORCH
                } else {
                    Camera.Parameters.FLASH_MODE_OFF
                }
                cam.setParameters(params)
                flashOn = next
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) updateTorchButton()
                }
            } catch (_: Throwable) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) toast("无法切换闪光灯")
                }
            }
        }
    }

    private fun updateTorchButton() {
        if (!::torchButton.isInitialized) return
        torchButton.visibility = if (hasFlash) View.VISIBLE else View.GONE
        torchButton.setColorFilter(if (flashOn) 0xFF8FA9FF.toInt() else Color.WHITE)
        torchButton.contentDescription = if (flashOn) "关闭闪光灯" else "打开闪光灯"
    }

    override fun onPreviewFrame(data: ByteArray?, cam: Camera?) {
        if (data == null || cam == null || handled || paused) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameAt < 55L) {
            try {
                cam.addCallbackBuffer(data)
            } catch (_: Throwable) {
            }
            return
        }
        lastFrameAt = now
        val w = previewWidth
        val h = previewHeight
        // Only one preview buffer is queued, so at most one decode runs at a time.
        worker.post {
            if (handled) return@post
            val text = QrCode.decodeFrame(data, w, h)
            if (text != null) {
                runOnUiThread {
                    if (!handled && !paused && !isFinishing && !isDestroyed) finishWithResult(text)
                }
            } else {
                // Re-arm the single preview buffer on the camera thread.
                cameraHandler.post {
                    if (!handled && !paused && previewing && camera === cam) {
                        try {
                            cam.addCallbackBuffer(data)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
    }

    private fun finishWithResult(text: String) {
        if (handled) return
        handled = true
        cameraHandler.post { closeCamera() }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                root.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            } else {
                root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            }
        } catch (_: Throwable) {
        }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, text))
        finish()
    }

    // =====================================================================================
    // Scan frame overlay
    // =====================================================================================

    private class ScanOverlayView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val frame = RectF()
        private val scrimPaint = Paint().apply {
            color = 0x99000000.toInt()
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x4DFFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8FA9FF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val outsidePath = Path()
        private val cornerPath = Path()
        private var progress = 0f
        private var animator: ValueAnimator? = null
        private var animating = false

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            val size = minOf(w * 0.72f, h * 0.56f)
            val left = (w - size) / 2f
            val top = (h * 0.44f - size / 2f).coerceAtLeast(0f)
            frame.set(left, top, left + size, top + size)
            linePaint.shader = LinearGradient(
                frame.left + 14f * density, 0f,
                frame.right - 14f * density, 0f,
                0x008FA9FF, 0xFF8FA9FF.toInt(), Shader.TileMode.CLAMP
            )
            // start() may have been called before the first layout pass.
            if (animating && animator == null) startAnimator()
        }

        override fun onDraw(canvas: Canvas) {
            if (frame.isEmpty) return
            val radius = 18f * density
            outsidePath.rewind()
            outsidePath.fillType = Path.FillType.EVEN_ODD
            outsidePath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            outsidePath.addRoundRect(frame, radius, radius, Path.Direction.CW)
            canvas.drawPath(outsidePath, scrimPaint)
            canvas.drawRoundRect(frame, radius, radius, borderPaint)

            val leg = 28f * density
            val corners = arrayOf(
                floatArrayOf(frame.left, frame.top, 1f, 1f),
                floatArrayOf(frame.right, frame.top, -1f, 1f),
                floatArrayOf(frame.left, frame.bottom, 1f, -1f),
                floatArrayOf(frame.right, frame.bottom, -1f, -1f)
            )
            for (c in corners) {
                canvas.save()
                canvas.translate(c[0], c[1])
                canvas.scale(c[2], c[3])
                cornerPath.rewind()
                cornerPath.moveTo(0f, radius + leg)
                cornerPath.lineTo(0f, radius)
                cornerPath.quadTo(0f, 0f, radius, 0f)
                cornerPath.lineTo(radius + leg, 0f)
                canvas.drawPath(cornerPath, cornerPaint)
                canvas.restore()
            }

            if (animating) {
                val top = frame.top + 16f * density
                val bottom = frame.bottom - 16f * density
                val y = top + (bottom - top) * progress
                canvas.save()
                canvas.clipRect(frame.left + 12f * density, frame.top, frame.right - 12f * density, frame.bottom)
                canvas.drawLine(frame.left + 14f * density, y, frame.right - 14f * density, y, linePaint)
                canvas.restore()
            }
        }

        fun start() {
            if (animating) return
            animating = true
            if (frame.isEmpty) {
                invalidate()
                return
            }
            startAnimator()
        }

        private fun startAnimator() {
            if (!animating || animator != null || frame.isEmpty) return
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2200L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stop() {
            animating = false
            animator?.cancel()
            animator = null
            invalidate()
        }

        override fun onDetachedFromWindow() {
            stop()
            super.onDetachedFromWindow()
        }
    }
}
