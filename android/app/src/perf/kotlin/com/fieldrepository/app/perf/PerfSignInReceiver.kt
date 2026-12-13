package com.fieldrepository.app.perf

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fieldrepository.app.data.TokenStore
import com.fieldrepository.app.ui.markWalkthroughSeen

class PerfSignInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val store = TokenStore(app)
        val token = intent.getStringExtra("token")
        if (token.isNullOrBlank()) {
            store.clear()
            resultCode = 2
            return
        }
        store.setToken(token)
        markWalkthroughSeen(app)
        resultCode = 1
    }
}
