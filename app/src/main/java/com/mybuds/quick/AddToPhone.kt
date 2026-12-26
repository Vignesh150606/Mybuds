package com.mybuds.quick

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.mybuds.R
import com.mybuds.automation.PauseTile
import com.mybuds.hub

/** Asks Android to add the widget and the tiles. Android shows its own question each time. */
object AddToPhone {
    fun widget(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val preview = Bundle().apply {
            putParcelable(
                AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,
                BudsWidget.draw(context, BudsStatus.of(context.hub)),
            )
        }
        val asked = manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(BudsWidget.component(context), preview, null)
        if (!asked) say(context, "Hold an empty spot on your home screen, then choose Widgets and Mybuds.")
    }

    fun noiseTile(context: Context) = tile(context, NoiseModeTile::class.java, R.string.noise_tile_label, R.drawable.ic_mode_anc)

    fun roomTile(context: Context) = tile(context, RoomTile::class.java, R.string.room_tile_label, R.drawable.ic_room)

    fun pauseTile(context: Context) = tile(context, PauseTile::class.java, R.string.tile_label, R.drawable.ic_buds)

    private fun tile(context: Context, tile: Class<out TileService>, @StringRes label: Int, @DrawableRes icon: Int) {
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, tile), context.getString(label), Icon.createWithResource(context, icon), context.mainExecutor,
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> say(context, "It's already in your quick settings.")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED, StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                else -> say(context, "Swipe down twice, edit your quick settings, and drag the tile in.")
            }
        }
    }

    private fun say(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
