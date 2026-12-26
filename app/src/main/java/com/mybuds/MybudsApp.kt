package com.mybuds

import android.app.Application
import android.content.Context
import com.mybuds.quick.BudsWidget
import kotlinx.coroutines.MainScope

class MybudsApp : Application() {
    val hub by lazy { BudsHub(this) }

    override fun onCreate() {
        super.onCreate()
        BudsWidget.follow(this, MainScope())
    }
}

val Context.hub: BudsHub get() = (applicationContext as MybudsApp).hub
