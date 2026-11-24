package com.example.exporter

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import com.example.domain.exporter.currentDevicePdfPageSize
import com.example.domain.exporter.pixelsToPdfPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevicePdfPageSizeTest {

    @Test
    fun pixelsToPdfPointsDividesByDensityAndClampsTinyDensity() {
        assertEquals(360f, pixelsToPdfPoints(1080, 3.0f), 0.01f)
        assertEquals(1000f, pixelsToPdfPoints(100, 0.0f), 0.01f)
        assertEquals(1000f, pixelsToPdfPoints(100, -2.0f), 0.01f)
    }

    @Test
    fun api30PlusActivityContextReturnsPositiveFinitePdfPageSize() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val wrapped = ContextWrapper(activity)
        val size = currentDevicePdfPageSize(wrapped)
        assertNotNull(size)
        assertTrue(size!!.widthPt.isFinite() && size.widthPt > 0f)
        assertTrue(size.heightPt.isFinite() && size.heightPt > 0f)
    }

    @Test
    fun api29ActivityContextReturnsPositiveFinitePdfPageSize() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val originalSdk = Build.VERSION.SDK_INT
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 29)
            val size = currentDevicePdfPageSize(activity)
            assertNotNull(size)
            assertTrue(size!!.widthPt.isFinite() && size.widthPt > 0f)
            assertTrue(size.heightPt.isFinite() && size.heightPt > 0f)
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", originalSdk)
        }
    }

    @Test
    fun contextWithoutWindowManagerReturnsNull() {
        val base = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val brokenContext = object : ContextWrapper(base) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.WINDOW_SERVICE) null else super.getSystemService(name)
        }
        assertNull(currentDevicePdfPageSize(brokenContext))
    }
}
