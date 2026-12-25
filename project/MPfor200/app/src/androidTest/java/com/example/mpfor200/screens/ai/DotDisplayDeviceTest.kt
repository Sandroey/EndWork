package com.example.mpfor200.screens.ai

import android.graphics.Bitmap
import android.graphics.Color as Pixel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.server.AiNearbySpot
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiService
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Pipe
import okio.buffer
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.example.mpfor200.ui.effects.MosaicImage
import com.example.mpfor200.ui.theme.AppTheme
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DotDisplayDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun textArrivesBeforeTheServerFinishes() = runBlocking {
        val pipe = Pipe(8192)
        val seen = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor {
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(pipe.source.buffer().asResponseBody()).build()
        }.build()
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        val api = Retrofit.Builder().baseUrl("https://example.invalid/").client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi)).build().create(ApiService::class.java)
        val producer = launch(Dispatchers.IO) {
            pipe.sink.buffer().use { out ->
                out.writeUtf8("""{"kind":"tool","value":"意图识别"}""").writeUtf8("\n")
                out.writeUtf8("""{"kind":"text","value":"先去"}""").writeUtf8("\n").flush()
                val early = seen.await(5, TimeUnit.SECONDS)
                out.writeUtf8("""{"kind":"done","value":{"reply":"先去玄武湖","nearby_spots":[{"post_id":42,"name":"玄武湖"}]}}""")
                    .writeUtf8("\n").flush()
                assertTrue("流被缓冲到了完成后", early)
            }
        }
        val events = mutableListOf<String>()
        val reply = streamDotReply("Bearer fixture", AiChatRequest("好的"), api) { kind, value ->
            if (kind == "text" && value == "先去") seen.countDown()
            events += value
        }
        producer.join()
        assertEquals("意图识别", events.first())
        assertEquals("先去玄武湖", events.last())
        assertEquals(42, reply.nearby_spots.single().post_id)
    }

    private fun save(name: String, image: Bitmap) {
        val inst = InstrumentationRegistry.getInstrumentation()
        if (InstrumentationRegistry.getArguments().getString("dotPreview") != "true") return
        val preview = Bitmap.createScaledBitmap(image, 420, image.height * 420 / image.width, true)
        File(inst.targetContext.cacheDir, "dot-$name.png").outputStream().use {
            preview.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun fittedPhotoKeepsBarsClearAndUsesTheme() {
        val input = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Pixel.RED) }
        var dark by mutableStateOf(false)
        compose.setContent {
            NegativeSpaceTheme(if (dark) AppTheme.BLACK else AppTheme.WHITE) {
                MosaicImage(input, "加载预览", Modifier.size(250.dp, 430.dp).background(Color(0xff121214)).testTag("photo"),
                    ContentScale.Fit, sizeHint = Size(400f, 300f), generating = true)
            }
        }
        compose.mainClock.autoAdvance = false
        for (night in listOf(false, true)) {
            compose.runOnUiThread { dark = night }
            compose.mainClock.advanceTimeBy(300)
            val image = compose.onNodeWithTag("photo").captureToImage().asAndroidBitmap()
            val x = image.width / 2
            val y = image.height / 2
            val edge = image.width * 3 / 8
            assertEquals(0xff121214.toInt(), image.getPixel(x, y - edge - 3))
            assertEquals(0xff121214.toInt(), image.getPixel(x, y + edge + 3))
            for (row in 0 until image.height) {
                val pixel = image.getPixel(x, row)
                assertFalse("图片边缘露出红色测试底图 y=$row",
                    Pixel.red(pixel) > 185 && Pixel.green(pixel) < 65 && Pixel.blue(pixel) < 65)
            }
            val intensities = (8 until image.width step 15).map {
                val c = image.getPixel(it, y)
                (Pixel.red(c) + Pixel.green(c) + Pixel.blue(c)) / 3
            }
            assertTrue(intensities.distinct().size > 3)
            if (night) assertTrue(intensities.average() < 100) else assertTrue(intensities.average() > 170)
            save(if (night) "dark" else "light", image)
        }
    }

    @Test fun dotShowsSeparateMessagesAndForwardsTheTappedSpotAndPreset() {
        var spotId: Int? = null
        var selected = ""
        val turn = DotChatTurn("想拍夜景", "日落前先到湖边踩点。\n\n日落后拍一组城墙和灯光的倒影。",
            toolsUsed = listOf("意图识别", "附近打卡地"),
            nearbySpots = listOf(AiNearbySpot("玄武湖 · 环湖步道", post_count = 3, tip = "社区实拍", post_id = 42)),
            actions = listOf(CapturePreset.Night.action()))
        compose.setContent {
            NegativeSpaceTheme(AppTheme.WHITE) {
                Column(Modifier.fillMaxWidth().background(Color(0xfff1f2f7)).padding(16.dp).testTag("chat")) {
                    DotChatAiBlock(turn, { selected = it.extra }, { spotId = it.post_id })
                }
            }
        }
        compose.onNodeWithText("日落前先到湖边踩点。").assertIsDisplayed()
        compose.onNodeWithText("日落后拍一组城墙和灯光的倒影。").assertIsDisplayed()
        compose.onNodeWithContentDescription("查看工具").performClick()
        compose.onNodeWithText("检索社区", substring = true).assertIsDisplayed()
        compose.onNodeWithText("玄武湖 · 环湖步道").performClick()
        compose.onNodeWithText("进入夜景拍摄").performClick()
        compose.runOnIdle {
            assertEquals(42, spotId)
            assertEquals("night", selected)
        }
        save("chat", compose.onNodeWithTag("chat").captureToImage().asAndroidBitmap())
    }
}
