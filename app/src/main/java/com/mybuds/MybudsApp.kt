package com.mybuds

import android.app.Application
import android.content.Context

class MybudsApp : Application() {
    val hub by lazy { BudsHub(this) }
}

val Context.hub: BudsHub get() = (applicationContext as MybudsApp).hub
