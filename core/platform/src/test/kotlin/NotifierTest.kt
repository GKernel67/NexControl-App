import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nexcontrol.core.domain.testing.InMemorySettingsRepository
import com.nexcontrol.core.model.NotificationCategory
import com.nexcontrol.core.platform.Notifier
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class NotifierTest {
    @Test
    fun createsOnePrivateChannelPerCategory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Notifier(context, InMemorySettingsRepository()).createChannels()
        val manager = context.getSystemService(NotificationManager::class.java)
        NotificationCategory.entries.forEach { category ->
            val channel = manager.getNotificationChannel(Notifier.channelId(category))
            assertEquals(android.app.Notification.VISIBILITY_PRIVATE, channel.lockscreenVisibility)
        }
    }
}
