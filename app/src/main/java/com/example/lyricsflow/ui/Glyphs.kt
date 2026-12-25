@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.lyricsflow.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.lyricsflow.BuildConfig
import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.*
import com.example.lyricsflow.overlay.LyricsOverlayService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject


@Composable
fun Glyph(kind: String, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(22.dp)) {
        val k = size.width / 24
        fun line(a: Float, b: Float, c: Float, d: Float) =
            drawLine(color, Offset(a * k, b * k), Offset(c * k, d * k), 1.6f * k, StrokeCap.Round)
        fun path(vararg xy: Float) {
            val p = Path()
            p.moveTo(xy[0] * k, xy[1] * k)
            for (i in 2 until xy.size step 2) p.lineTo(xy[i] * k, xy[i + 1] * k)
            drawPath(
                p,
                color,
                style = Stroke(1.6f * k, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        when (kind) {
            "logo" -> {
                listOf(4f to 12f, 9f to 6f, 14f to 3f, 19f to 9f).forEach { (x, y) ->
                    drawRoundRect(
                        color,
                        Offset(x * k, y * k),
                        Size(2.6f * k, (22 - y) * k),
                        CornerRadius(k),
                    )
                }
            }
            "home" ->
                path(
                    3f,
                    11f,
                    12f,
                    3f,
                    21f,
                    11f,
                    21f,
                    21f,
                    15f,
                    21f,
                    15f,
                    14f,
                    9f,
                    14f,
                    9f,
                    21f,
                    3f,
                    21f,
                    3f,
                    11f,
                )
            "user" -> {
                drawCircle(color, 4 * k, Offset(12 * k, 7 * k), style = Stroke(1.6f * k))
                drawArc(
                    color,
                    180f,
                    180f,
                    false,
                    Offset(4 * k, 13 * k),
                    Size(16 * k, 16 * k),
                    style = Stroke(1.6f * k),
                )
            }
            "back" -> {
                line(20f, 12f, 4f, 12f)
                path(10f, 6f, 4f, 12f, 10f, 18f)
            }
            "comment" -> {
                drawRoundRect(
                    color,
                    Offset(3 * k, 3 * k),
                    Size(18 * k, 15 * k),
                    CornerRadius(5 * k),
                    style = Stroke(1.6f * k),
                )
                path(4f, 15f, 3f, 22f, 9f, 18f)
                line(8f, 8f, 16f, 8f)
                line(8f, 12f, 13f, 12f)
            }
            "window" -> {
                drawRoundRect(
                    color,
                    Offset(3 * k, 4 * k),
                    Size(18 * k, 16 * k),
                    CornerRadius(3 * k),
                    style = Stroke(1.6f * k),
                )
                line(3f, 9f, 21f, 9f)
                drawCircle(color, k, Offset(7 * k, 6.5f * k))
            }
            "refresh" -> {
                drawArc(
                    color,
                    40f,
                    290f,
                    false,
                    Offset(4 * k, 4 * k),
                    Size(16 * k, 16 * k),
                    style = Stroke(1.6f * k),
                )
                path(21f, 4f, 21f, 10f, 15f, 10f)
            }
            "play" -> {
                val p =
                    Path().apply {
                        moveTo(8 * k, 4 * k)
                        lineTo(21 * k, 12 * k)
                        lineTo(8 * k, 20 * k)
                        close()
                    }
                drawPath(p, color)
            }
            "pause" -> {
                drawRect(color, Offset(7 * k, 4 * k), Size(3 * k, 16 * k))
                drawRect(color, Offset(14 * k, 4 * k), Size(3 * k, 16 * k))
            }
            "chevron" -> path(9f, 6f, 15f, 12f, 9f, 18f)
            "heart" -> {
                path(
                    12f,
                    21f,
                    3f,
                    12f,
                    3f,
                    6f,
                    7f,
                    3f,
                    12f,
                    7f,
                    17f,
                    3f,
                    21f,
                    6f,
                    21f,
                    12f,
                    12f,
                    21f,
                )
            }
            "check" -> path(4f, 12f, 9f, 17f, 20f, 6f)
            "minus" -> line(6f, 12f, 18f, 12f)
            else -> {
                drawCircle(color, 9 * k, Offset(12 * k, 12 * k), style = Stroke(1.6f * k))
                line(12f, 11f, 12f, 17f)
                drawCircle(color, k, Offset(12 * k, 7 * k))
            }
        }
    }
}


@Composable
fun LandscapeCover(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            Brush.verticalGradient(listOf(Color(0xffb6b9a7), Color(0xffdcceb7), Color(0xff9eac94)))
        )
        drawCircle(Color(0xfff5dfb6).copy(alpha = .8f), w * .12f, Offset(w * .68f, h * .29f))
        fun hill(y: Float, color: Color, phase: Float) {
            val p =
                Path().apply {
                    moveTo(-w * .1f, h * y)
                    cubicTo(w * .18f, h * (y - phase), w * .38f, h * (y + .05f), w * .56f, h * y)
                    cubicTo(
                        w * .8f,
                        h * (y + .1f),
                        w * .9f,
                        h * (y - .08f),
                        w * 1.1f,
                        h * (y - .03f),
                    )
                    lineTo(w * 1.1f, h)
                    lineTo(-w * .1f, h)
                    close()
                }
            drawPath(p, color)
        }
        hill(.60f, Color(0xffa5ae94), .3f)
        hill(.71f, Color(0xff82967f), .22f)
        hill(.83f, Color(0xff5e7867), .2f)
        hill(.96f, Color(0xff39534a), .22f)
        drawOval(
            Color(0xffe1dcc8).copy(alpha = .25f),
            Offset(w * .03f, h * .65f),
            Size(w * .86f, h * .045f),
        )
        val p =
            Path().apply {
                moveTo(w * .19f, h * 1.05f)
                quadraticTo(w * .2f, h * .73f, w * .165f, h * .47f)
            }
        drawPath(p, Color(0xff293f37), style = Stroke(w * .007f))
        listOf(
                floatArrayOf(.18f, .81f, .04f, .70f),
                floatArrayOf(.18f, .73f, .32f, .64f),
                floatArrayOf(.17f, .64f, .07f, .55f),
                floatArrayOf(.17f, .58f, .27f, .49f),
                floatArrayOf(.165f, .52f, .12f, .47f),
            )
            .forEach { a ->
                drawLine(
                    Color(0xff293f37),
                    Offset(w * a[0], h * a[1]),
                    Offset(w * a[2], h * a[3]),
                    w * .004f,
                    StrokeCap.Round,
                )
            }
        drawLine(
            Color(0xff3f5145),
            Offset(w * .50f, h * .36f),
            Offset(w * .52f, h * .35f),
            w * .004f,
        )
        drawLine(
            Color(0xff3f5145),
            Offset(w * .52f, h * .35f),
            Offset(w * .54f, h * .36f),
            w * .004f,
        )
    }
}
