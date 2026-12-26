package com.mybuds.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

private const val KEY_FINISH = "finish"

private val Context.look: SharedPreferences get() = getSharedPreferences("look", Context.MODE_PRIVATE)

/** The colour of the user's own buds, drawn in the app and on the widget. */
fun Context.savedFinish(): Finish = Finish.entries.find { it.name == look.getString(KEY_FINISH, null) } ?: Finish.GRAY

fun Context.saveFinish(finish: Finish) = look.edit { putString(KEY_FINISH, finish.name) }
