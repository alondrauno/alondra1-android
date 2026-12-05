package com.alondra1.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.alondra1.app.navigation.HeyGendaRoot
import kotlinx.coroutines.flow.MutableSharedFlow

class MainActivity : ComponentActivity() {
    private val newIntents = MutableSharedFlow<Intent>(extraBufferCapacity = 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as HeyGendaApp).container
        if (savedInstanceState == null) {
            invite(intent)
        }
        setContent {
            // Dev builds carry a DEV badge in the screen header (design/Components.kt AppHeader), so test data is never
            // mistaken for real data without the badge covering anything.
            HeyGendaRoot(container, newIntents)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (invite(intent)) return // Lists opens on the invitation (AppNavigation follows SharedInvites)
        newIntents.tryEmit(intent)
    }

    /**
     * A shared-list invitation link (the email's Web link through App Links, or the app's own scheme from the Web join
     * page): its code waits for the Lists screen, which shows the invitation; nothing is joined without the person
     * choosing. The link is then removed from the activity, so it is not handled twice.
     */
    private fun invite(intent: Intent?): Boolean {
        val token = com.alondra1.app.domain.SharedLists.inviteFromLink(intent?.dataString, BuildConfig.WEB_HOST, BuildConfig.LINK_SCHEME) ?: return false
        com.alondra1.app.features.shared.SharedInvites.pending.value = token
        intent?.data = null
        return true
    }

}
