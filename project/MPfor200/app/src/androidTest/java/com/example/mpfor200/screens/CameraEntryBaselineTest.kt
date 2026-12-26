package com.example.mpfor200.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.camera.view.PreviewView
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.SettingsManager
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 手动指定 -e cameraBaseline true。使用真实 Activity 和单调时钟，避开 Compose 测试时钟。
 * 只点两个 AI 开关。只写时长和取景控件尺寸，不读取相机像素、聊天或相册内容。
 */
class CameraEntryBaselineTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun photoToAiAndBackWithoutCapture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cameraBaseline") == "true")
        val context = inst.targetContext
        for (permission in listOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION)) {
            assumeTrue(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED)
        }
        SettingsManager.init(context)
        val coach = SettingsManager.aiCoachEnabled
        val voice = SettingsManager.aiCoachVoice
        val offline = ApiClient.offlineCheck
        val output = File(context.cacheDir, "camera-entry-baseline.csv")
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            SettingsManager.aiCoachVoice = false
            output.writeText("sample,photo_ms,enter_ai_ms,exit_ai_ms,view_width_px,view_height_px\n")
            repeat(5) { index ->
                val start = SystemClock.elapsedRealtime()
                ActivityScenario.launch(CameraActivity::class.java).use { scenario ->
                    val open = ready(scenario, "AI 一键处理")
                    val photoMs = SystemClock.elapsedRealtime() - start
                    // 控件出现后，额外等待预览收敛。等待时间不计入三个测量区间。
                    SystemClock.sleep(650)
                    val enter = SystemClock.elapsedRealtime()
                    scenario.onActivity { check(open()) }
                    val close = ready(scenario, "退出 AI 一键处理")
                    val aiMs = SystemClock.elapsedRealtime() - enter
                    SystemClock.sleep(650)
                    val exit = SystemClock.elapsedRealtime()
                    scenario.onActivity { check(close()) }
                    ready(scenario, "AI 一键处理")
                    val exitMs = SystemClock.elapsedRealtime() - exit
                    var size = ""
                    scenario.onActivity { activity ->
                        val preview = checkNotNull(activity.preview())
                        size = "${preview.width},${preview.height}"
                    }
                    output.appendText("${index + 1},$photoMs,$aiMs,$exitMs,$size\n")
                }
                SystemClock.sleep(500)
            }
        } finally {
            SettingsManager.aiCoachEnabled = coach
            SettingsManager.aiCoachVoice = voice
            ApiClient.offlineCheck = offline
        }
    }

    private fun CameraActivity.preview() = (window.decorView as ViewGroup).descendants
        .filterIsInstance<PreviewView>().firstOrNull()

    private fun button(node: SemanticsNode, label: String): (() -> Boolean)? {
        val config = node.config
        if (config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true &&
            !config.contains(SemanticsProperties.Disabled) && !node.boundsInWindow.isEmpty) {
            config.getOrNull(SemanticsActions.OnClick)?.action?.let { return it }
        }
        for (child in node.children) button(child, label)?.let { return it }
        return null
    }

    private fun ready(scenario: ActivityScenario<CameraActivity>, label: String): () -> Boolean {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        var stream: PreviewView.StreamState? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            var click: (() -> Boolean)? = null
            scenario.onActivity { activity ->
                stream = activity.preview()?.previewStreamState?.value
                if (stream == PreviewView.StreamState.STREAMING) {
                    val root = (activity.window.decorView as ViewGroup).descendants
                        .filterIsInstance<RootForTest>().firstOrNull()
                    click = root?.semanticsOwner?.rootSemanticsNode?.let { button(it, label) }
                }
            }
            click?.let { return it }
            SystemClock.sleep(25)
        }
        error("等待可点击的「$label」超时，取景流 $stream")
    }
}
