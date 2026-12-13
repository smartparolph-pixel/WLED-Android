package ca.cgagnier.wlednativeandroid

import android.app.Application
import ca.cgagnier.wlednativeandroid.service.demo.DemoMode
import ca.cgagnier.wlednativeandroid.widget.WidgetPreviewPublisher
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DevicesApplication : Application() {
    @Inject
    lateinit var demoMode: DemoMode

    override fun onCreate() {
        super.onCreate()
        WidgetPreviewPublisher.publishIfNeeded(this)
        demoMode.resumeIfOn()
    }
}
