package com.example.mpfor200.screens.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.ExifInterface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.server.ApiClient
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PostPhotoResolutionTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun withPhoto(width: Int, height: Int, check: (File) -> Unit) {
        val file = File.createTempFile("photo-test", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
            check(file)
        } finally {
            file.delete()
        }
    }

    @Test fun albumAndFeedDecodeSameDetailAfterCardWasCached() = withPhoto(4096, 1024) { photo ->
        val uri = Uri.fromFile(photo)
        val published = ImageIo.decodeForPost(context, uri)
        assertEquals(4096, published.width)
        val jpeg = ImageIo.compressToJpeg(published, ImageIo.POST_LONG_EDGE, 95)
        published.recycle()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(jpeg.toResponseBody("image/jpeg".toMediaType())).build()
        }.build()
        val loader = ImageLoader.Builder(context).okHttpClient(client).allowHardware(false).build()
        try {
            val url = "https://fixture.invalid/${photo.name}"
            runBlocking {
                suspend fun decodedSize(request: ImageRequest): Pair<Int, Int> {
                    val result = loader.execute(request) as SuccessResult
                    val bitmap = (result.drawable as BitmapDrawable).bitmap
                    return bitmap.width to bitmap.height
                }
                val card = ImageRequest.Builder(context).data(url).size(512, 512).scale(Scale.FIT).build()
                assertEquals(512 to 128, decodedSize(card))
                val gallery = decodedSize(zoomedPhotoRequest(context, uri, 1080, 2400))
                assertEquals(4096 to 1024, gallery)
                assertEquals(gallery, decodedSize(zoomedPhotoRequest(context, url, 1080, 2400)))
            }
        } finally {
            loader.shutdown()
        }
    }

    @Test fun publicationHonorsOrientationAndCapsOversizePhotos() = withPhoto(6144, 1536) { photo ->
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val decoded = ImageIo.decodeForPost(context, Uri.fromFile(photo))
        assertEquals(1024 to 4096, decoded.width to decoded.height)
        decoded.recycle()
    }

    @Test fun publicationKeepsSmallPhotosAtTheirNativeSize() = withPhoto(600, 800) { photo ->
        val decoded = ImageIo.decodeForPost(context, Uri.fromFile(photo))
        assertEquals(600 to 800, decoded.width to decoded.height)
        decoded.recycle()
    }

    @Test fun onlySeedPhotoUrlsRequestALargerRendition() {
        val seed = "https://images.unsplash.com/photo-1?w=900"
        assertEquals(seed.replace("900", "4096"), ApiClient.viewerImageUrl(seed))
        for (url in listOf("https://example.org/p.jpg?w=900", "$seed&other=1")) {
            assertEquals(url, ApiClient.viewerImageUrl(url))
        }
    }
}
