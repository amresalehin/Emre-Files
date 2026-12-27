package com.amresalehin.emrex

import androidx.test.core.app.ApplicationProvider
import com.arjun.gander.GanderRuntime
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = EmreApplication::class)
class MainActivityLaunchTest {

    @Test
    fun mainActivityCreatesAndResumesWithoutCrashing() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
            .visible()
        val activity = controller.get()
        assertNotNull(activity)
        controller.pause().stop().destroy()
    }

    @Test
    fun deferredWebViewWarmUpDoesNotThrow() {
        val context = ApplicationProvider.getApplicationContext<EmreApplication>()
        GanderRuntime.warmUpWebView(context)
    }
}
