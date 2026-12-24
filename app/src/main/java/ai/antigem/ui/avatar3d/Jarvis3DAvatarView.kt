package ai.antigem.ui.avatar3d

import ai.antigem.R
import ai.antigem.data.avatar3d.JarvisCompanionBrain.AvatarPose
import ai.antigem.data.jarvis.JarvisAvatar
import ai.antigem.data.jarvis.JarvisPreferences
import android.annotation.SuppressLint
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sin
import android.graphics.Color as AndroidColor

internal fun isWorkingPose(pose: AvatarPose): Boolean =
    pose == AvatarPose.WORKING_LAPTOP || pose == AvatarPose.SEARCHING_WEB

/**
 * Multi-mode talking companion renderer (default: Amani Anime 2D, 3D WebGL, or Custom gallery photos).
 * Supports live audio-driven mouth animation (lip-sync), natural blinking, and adaptive framing:
 * - Speaking / Listening / Idle / Done: Head-only close-up portrait inside circular audio aura
 * - Working / Searching on PC: Upper half-body sitting at the laptop with clean bottom fade
 */
@Composable
fun Jarvis3DAvatarView(
    pose: AvatarPose,
    voiceLevel: Float,
    micLevel: Float,
    theme: String,
    compact: Boolean,
    paused: Boolean,
    statusText: String,
    modifier: Modifier = Modifier
) {
    val style by JarvisPreferences.avatarStyle.state.collectAsState()
    val autoFraming by JarvisPreferences.avatarAutoFraming.state.collectAsState()
    val customImgs by JarvisAvatar.shown.collectAsState()
    val working = isWorkingPose(pose)
    val headOnly = autoFraming && !working

    val frameShape = if (headOnly) CircleShape else RoundedCornerShape(18.dp)
    val framedModifier = modifier.let {
        val m = if (statusText.isNotBlank()) it.semantics { contentDescription = statusText } else it
        m.clip(frameShape)
    }

    when {
        style == "3d" -> WebGLThreeAvatarView(
            pose = pose,
            voiceLevel = voiceLevel,
            micLevel = micLevel,
            theme = theme,
            compact = compact,
            paused = paused,
            autoFraming = autoFraming,
            statusText = statusText,
            modifier = framedModifier
        )
        style == "custom" && customImgs != null && !customImgs!!.isEmpty -> CustomPhotoAvatarView(
            imgs = customImgs!!,
            pose = pose,
            voiceLevel = voiceLevel,
            micLevel = micLevel,
            theme = theme,
            compact = compact,
            paused = paused,
            autoFraming = autoFraming,
            statusText = statusText,
            modifier = framedModifier
        )
        else -> Anime2DTalkingAvatarView(
            pose = pose,
            voiceLevel = voiceLevel,
            micLevel = micLevel,
            theme = theme,
            compact = compact,
            paused = paused,
            autoFraming = autoFraming,
            statusText = statusText,
            modifier = framedModifier
        )
    }
}


/** أماني (the avatar عبد الجليل chose) as a base64 WebP asset; decoded once. Falls back to the old sprite if unreadable. */
private var amaniBitmap: ImageBitmap? = null
private var amaniTried = false
@Composable
private fun amaniImage(): ImageBitmap? {
    val context = LocalContext.current
    return remember {
        if (!amaniTried) {
            amaniTried = true
            amaniBitmap = runCatching {
                val b64 = context.assets.open("amani/idle.b64").bufferedReader().readText().trim()
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
        amaniBitmap
    }
}

@Composable
private fun Anime2DTalkingAvatarView(
    pose: AvatarPose,
    voiceLevel: Float,
    micLevel: Float,
    theme: String,
    compact: Boolean,
    paused: Boolean,
    autoFraming: Boolean,
    statusText: String,
    modifier: Modifier = Modifier
) {
    val accent = remember(theme) { themeAccentColor(theme) }
    val tint = remember(pose, accent) { poseColor(pose, accent) }

    var phaseSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(paused) {
        if (paused) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos).coerceIn(0L, 50_000_000L)) / 1_000_000_000f
                    phaseSec = (phaseSec + dt) % 600f
                }
                lastNanos = now
            }
        }
    }

    val rawAudioLevel = when (pose) {
        AvatarPose.SPEAKING -> voiceLevel.coerceIn(0f, 1f)
        AvatarPose.LISTENING -> micLevel.coerceIn(0f, 1f)
        else -> 0f
    }
    val smoothAudio by animateFloatAsState(
        targetValue = rawAudioLevel,
        animationSpec = tween(durationMillis = 75),
        label = "animeAudioLevel"
    )

    val working = isWorkingPose(pose)
    val headOnly = autoFraming && !working

    // Adaptive camera framing on 384x384 sprites (TransformOrigin.Center -> ty = (0.5 - focusY) * scale)
    val targetScale = when {
        !autoFraming -> 1.0f
        headOnly -> 2.42f
        else -> 1.36f
    }
    val targetFocusY = when {
        !autoFraming -> 0.50f
        headOnly -> 0.21f
        else -> 0.37f
    }
    val camScale by animateFloatAsState(targetScale, tween(280), label = "camScale")
    val camFocusY by animateFloatAsState(targetFocusY, tween(280), label = "camFocusY")

    // Live audio-driven syllable lip-sync mouth openness (0f closed -> 1f open)
    val syllableWave = abs(sin(phaseSec * 15.8f)) * 0.58f + abs(sin(phaseSec * 9.1f)) * 0.42f
    val rawMouthOpen = if (pose == AvatarPose.SPEAKING && !paused) {
        (0.18f + smoothAudio * 0.62f + syllableWave * (0.28f + smoothAudio * 0.55f)).coerceIn(0.05f, 1f)
    } else {
        0f
    }
    val mouthOpen by animateFloatAsState(rawMouthOpen, tween(55), label = "mouthLipSync")

    // Gentle blink every ~4.1s
    val blinkCycle = phaseSec % 4.1f
    val blinkClosure = if (!paused && !working && blinkCycle in 3.92f..4.06f) {
        val mid = abs((blinkCycle - 3.99f) / 0.07f).coerceIn(0f, 1f)
        (1f - mid) * 0.22f
    } else 0f

    // Pose-specific kinematics
    val motionScale = if (compact) 0.7f else 1f
    var offsetYFactor = 0f
    var offsetXFactor = 0f
    var rotZ = 0f
    var scaleBoost = 1f
    var auraPulse = 0.5f

    if (!paused) {
        when (pose) {
            AvatarPose.IDLE -> {
                val breath = sin(phaseSec * 2.1f)
                offsetYFactor = breath * 0.012f * motionScale
                rotZ = sin(phaseSec * 1.15f) * 1.1f
                scaleBoost = 1f + (breath * 0.012f)
                auraPulse = 0.45f + 0.15f * sin(phaseSec * 1.6f)
            }
            AvatarPose.LISTENING -> {
                val nod = sin(phaseSec * 3.4f)
                offsetYFactor = (-0.010f + nod * 0.008f) * motionScale
                rotZ = -2.2f + sin(phaseSec * 2.0f) * 1.1f
                scaleBoost = 1.02f + smoothAudio * 0.045f
                auraPulse = 0.55f + smoothAudio * 0.42f + 0.08f * sin(phaseSec * 4.5f)
            }
            AvatarPose.SPEAKING -> {
                val bounce = abs(sin(phaseSec * 6.8f))
                offsetYFactor = (-0.008f - bounce * (0.010f + smoothAudio * 0.018f)) * motionScale
                rotZ = sin(phaseSec * 3.8f) * (1.2f + smoothAudio * 2.4f)
                scaleBoost = 1.015f + smoothAudio * 0.05f + bounce * 0.01f
                auraPulse = 0.60f + smoothAudio * 0.40f
            }
            AvatarPose.WORKING_LAPTOP -> {
                val tap = sin(phaseSec * 8.5f)
                offsetYFactor = abs(tap) * 0.010f * motionScale
                offsetXFactor = sin(phaseSec * 4.2f) * 0.008f * motionScale
                rotZ = tap * 0.9f
                scaleBoost = 1.0f + sin(phaseSec * 2.4f) * 0.008f
                auraPulse = 0.52f + 0.22f * abs(sin(phaseSec * 3.0f))
            }
            AvatarPose.SEARCHING_WEB -> {
                val scan = sin(phaseSec * 2.4f)
                offsetXFactor = scan * 0.016f * motionScale
                offsetYFactor = sin(phaseSec * 3.6f) * 0.010f * motionScale
                rotZ = scan * 3.0f
                scaleBoost = 1.02f + 0.015f * sin(phaseSec * 2.8f)
                auraPulse = 0.56f + 0.24f * sin(phaseSec * 4.0f)
            }
            AvatarPose.ALERT_DONE -> {
                val hop = abs(sin(phaseSec * 5.2f))
                offsetYFactor = -hop * 0.022f * motionScale
                rotZ = sin(phaseSec * 5.2f) * 2.8f
                scaleBoost = 1.03f + hop * 0.025f
                auraPulse = 0.72f + 0.25f * hop
            }
        }
    }

    val totalScaleY = scaleBoost * camScale * (1f - blinkClosure * 0.08f)
    val totalScaleX = scaleBoost * camScale

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AvatarAuraCanvas(pose, accent, tint, auraPulse, smoothAudio, compact)

        val spritePad = if (headOnly || !autoFraming) 0.dp else if (compact) 2.dp else 4.dp
        val softBottomModifier = if (autoFraming && working) {
            Modifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.White,
                            0.74f to Color.White,
                            0.98f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        } else {
            Modifier
        }

        val transformModifier = Modifier
            .fillMaxSize()
            .padding(spritePad)
            .then(softBottomModifier)
            .graphicsLayer {
                val fittedSide = minOf(size.width, size.height)
                val baseShiftY = (0.5f - camFocusY) * camScale
                transformOrigin = TransformOrigin.Center
                translationX = fittedSide * offsetXFactor
                translationY = fittedSide * (baseShiftY + offsetYFactor)
                rotationZ = rotZ
                scaleX = totalScaleX
                scaleY = totalScaleY
            }

        Crossfade(
            targetState = pose,
            animationSpec = tween(durationMillis = 200),
            modifier = transformModifier,
            label = "animeAvatarPose"
        ) { currentPose ->
            if (currentPose == AvatarPose.SPEAKING) {
                Box(Modifier.fillMaxSize()) {
                    // Closed-mouth layer underneath + syllable-driven open-mouth layer above = live lip-sync
                    val amani = amaniImage()
                    if (amani != null) Image(bitmap = amani, contentDescription = statusText.ifBlank { null }, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else Image(
                        painter = painterResource(id = R.drawable.avatar_anime_idle),
                        contentDescription = statusText.ifBlank { null },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (amani != null) Image(bitmap = amani, contentDescription = null, contentScale = ContentScale.Fit, alpha = mouthOpen, modifier = Modifier.fillMaxSize())
                    else Image(
                        painter = painterResource(id = R.drawable.avatar_anime_speaking),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        alpha = mouthOpen,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                val amani = amaniImage()
                if (amani != null) Image(bitmap = amani, contentDescription = statusText.ifBlank { null }, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                else Image(
                    painter = painterResource(id = poseDrawableRes(currentPose)),
                    contentDescription = statusText.ifBlank { null },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun CustomPhotoAvatarView(
    imgs: JarvisAvatar.Images,
    pose: AvatarPose,
    voiceLevel: Float,
    micLevel: Float,
    theme: String,
    compact: Boolean,
    paused: Boolean,
    autoFraming: Boolean,
    statusText: String,
    modifier: Modifier = Modifier
) {
    val accent = remember(theme) { themeAccentColor(theme) }
    val tint = remember(pose, accent) { poseColor(pose, accent) }
    val working = isWorkingPose(pose)
    val rawAudioLevel = when (pose) {
        AvatarPose.SPEAKING -> voiceLevel.coerceIn(0f, 1f)
        AvatarPose.LISTENING -> micLevel.coerceIn(0f, 1f)
        else -> 0f
    }
    val smoothAudio by animateFloatAsState(rawAudioLevel, tween(75), label = "customAudio")
    val slot = when (pose) {
        AvatarPose.SPEAKING -> JarvisAvatar.Slot.SPEAKING
        AvatarPose.LISTENING -> JarvisAvatar.Slot.LISTENING
        AvatarPose.WORKING_LAPTOP, AvatarPose.SEARCHING_WEB -> JarvisAvatar.Slot.THINKING
        AvatarPose.ALERT_DONE -> JarvisAvatar.Slot.ATTENTION
        AvatarPose.IDLE -> JarvisAvatar.Slot.IDLE
    }
    val bmp: ImageBitmap = imgs[slot] ?: imgs[JarvisAvatar.Slot.IDLE] ?: return

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AvatarAuraCanvas(pose, accent, tint, if (paused) 0.4f else 0.65f + smoothAudio * 0.35f, smoothAudio, compact)
        Image(
            bitmap = bmp,
            contentDescription = statusText.ifBlank { null },
            contentScale = if (autoFraming && working) ContentScale.Crop else ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 3.dp else 6.dp)
                .clip(if (autoFraming && !working) CircleShape else RoundedCornerShape(16.dp))
                .graphicsLayer {
                    val pulse = 1f + if (pose == AvatarPose.SPEAKING) smoothAudio * 0.07f else if (pose == AvatarPose.LISTENING) smoothAudio * 0.05f else 0f
                    scaleX = pulse
                    scaleY = pulse
                }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun WebGLThreeAvatarView(
    pose: AvatarPose,
    voiceLevel: Float,
    micLevel: Float,
    theme: String,
    compact: Boolean,
    paused: Boolean,
    autoFraming: Boolean,
    statusText: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pageReady by remember { mutableStateOf(false) }
    var lastPushMs by remember { mutableLongStateOf(0L) }
    var lastStaticSig by remember { mutableStateOf("") }

    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    val webView = remember(context) {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            setOnTouchListener { _, _ -> false }

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                allowFileAccess = false
                allowContentAccess = false
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? = request?.url?.let { assetLoader.shouldInterceptRequest(it) }

                override fun onPageFinished(view: WebView?, url: String?) {
                    pageReady = true
                }
            }

            loadUrl("https://appassets.androidplatform.net/assets/jarvis3d/index.html")
        }
    }

    LaunchedEffect(paused) {
        if (paused) webView.onPause() else webView.onResume()
    }

    LaunchedEffect(pageReady, pose, voiceLevel, micLevel, theme, compact, paused, autoFraming, statusText) {
        if (!pageReady) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val staticSig = "${pose.name}|$theme|$compact|$paused|$autoFraming|$statusText"
        val isAudioActive = pose == AvatarPose.SPEAKING || pose == AvatarPose.LISTENING
        if (staticSig == lastStaticSig && isAudioActive && now - lastPushMs < 40L) return@LaunchedEffect
        lastStaticSig = staticSig
        lastPushMs = now

        val payload = JSONObject().apply {
            put("pose", pose.name)
            put("level", voiceLevel.toDouble())
            put("micLevel", micLevel.toDouble())
            put("theme", theme)
            put("compact", compact)
            put("paused", paused)
            put("autoFraming", autoFraming)
            put("status", statusText.take(48))
        }.toString()

        webView.evaluateJavascript("window.jarvis3d && window.jarvis3d.update($payload);", null)
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.onPause()
                webView.destroy()
            }
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier
    )
}

@Composable
private fun AvatarAuraCanvas(
    pose: AvatarPose,
    accent: Color,
    tint: Color,
    auraPulse: Float,
    smoothAudio: Float,
    compact: Boolean
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val minDim = size.minDimension
        if (minDim > 1f) {
            val radius = (minDim * 0.49f).coerceAtLeast(1f)
            val alphaCore = (0.36f * auraPulse).coerceIn(0.08f, 0.58f)
            val alphaMid = (0.15f * auraPulse).coerceIn(0.04f, 0.30f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tint.copy(alpha = alphaCore),
                        accent.copy(alpha = alphaMid),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )

            if (pose == AvatarPose.LISTENING || pose == AvatarPose.SPEAKING || pose == AvatarPose.ALERT_DONE) {
                val ringRadius = minDim * (0.44f + smoothAudio * 0.045f)
                drawCircle(
                    color = tint.copy(alpha = (0.32f + smoothAudio * 0.45f).coerceIn(0.18f, 0.80f)),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = (if (compact) 1.7f else 2.4f).dp.toPx())
                )
            }
        }
    }
}

private fun poseDrawableRes(pose: AvatarPose): Int = when (pose) {
    AvatarPose.IDLE -> R.drawable.avatar_anime_idle
    AvatarPose.LISTENING -> R.drawable.avatar_anime_listening
    AvatarPose.SPEAKING -> R.drawable.avatar_anime_speaking
    AvatarPose.WORKING_LAPTOP -> R.drawable.avatar_anime_working
    AvatarPose.SEARCHING_WEB -> R.drawable.avatar_anime_searching
    AvatarPose.ALERT_DONE -> R.drawable.avatar_anime_done
}
