package com.itimetable.lab

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.itimetable.lab.integration.CourseWidgetService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run first in a fresh instrumentation process, without preloading Repository or an Activity. */
@RunWith(AndroidJUnit4::class)
class ColdWidgetBindingTest {
    @Test
    fun bindingACollectionFactoryDoesNotBlockTheMainThread() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val connected = CountDownLatch(1)
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    if (service != null) connected.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            }
        val intent =
            Intent(context, CourseWidgetService::class.java)
                .setData(Uri.parse("itimetable://tests/cold-widget/${System.nanoTime()}"))
        val bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        try {
            assertTrue("Factory service can bind without loading data on the UI thread", bound)
            assertTrue(
                "Cold factory creation must return promptly",
                connected.await(4, TimeUnit.SECONDS),
            )
            val responsive = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post { responsive.countDown() }
            assertTrue(
                "Main thread remains responsive after binding",
                responsive.await(2, TimeUnit.SECONDS),
            )
        } finally {
            if (bound) context.unbindService(connection)
        }
    }
}
