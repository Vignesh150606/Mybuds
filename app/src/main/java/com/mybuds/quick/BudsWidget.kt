package com.mybuds.quick

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.mybuds.MainActivity
import com.mybuds.R
import com.mybuds.hub
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import com.mybuds.ui.Finish
import com.mybuds.ui.Side
import com.mybuds.ui.budPicture
import com.mybuds.ui.savedFinish
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The battery of each bud, the time left and the noise modes, on the home screen. */
class BudsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = show(context)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MODE) return super.onReceive(context, intent)
        val mode = intent.getIntExtra(EXTRA_MODE, 0)
        if (BUTTONS.none { it.mode == mode }) return
        val switch = context.hub.quickMode.to(mode)
        // Keeps the app awake while it switches. Android allows a widget's tap ten seconds.
        val pending = goAsync()
        MainScope().launch {
            withTimeoutOrNull(HOLD_MS) { switch.join() }
            pending?.finish()
        }
    }

    internal class Button(val id: Int, val mode: Int)

    companion object {
        internal const val ACTION_MODE = "com.mybuds.WIDGET_MODE"
        internal const val EXTRA_MODE = "mode"
        private const val OPEN_APP = 10
        private const val HOLD_MS = 8_500L
        private const val BUD_HEIGHT_DP = 60

        internal val BUTTONS = listOf(
            Button(R.id.anc, ANC_MODE), Button(R.id.off, OFF_MODE), Button(R.id.transparency, TRANSPARENCY_MODE),
        )

        fun component(context: Context) = ComponentName(context, BudsWidget::class.java)

        /** Redraws the widget for as long as the app runs, only when something on it changes. */
        fun follow(context: Context, scope: CoroutineScope) = scope.launch {
            val hub = context.hub
            combine(hub.state, hub.quickMode.state, hub.headphones, BudsStatus::of).distinctUntilChanged().collect { show(context, it) }
        }

        fun show(context: Context, status: BudsStatus = BudsStatus.of(context.hub)) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(component(context))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, forEverySize(context, status))
        }

        /** Android picks the largest one that fits, also while the widget is being resized. */
        private fun forEverySize(context: Context, status: BudsStatus): RemoteViews {
            val finish = context.savedFinish()
            return RemoteViews(
                mapOf(
                    SizeF(180f, 80f) to draw(context, status, finish, small = true),
                    SizeF(290f, 130f) to draw(context, status, finish),
                ),
            )
        }

        /** [small] leaves out the drawings and names the buds with a letter instead. */
        internal fun draw(context: Context, status: BudsStatus, finish: Finish, small: Boolean = false) =
            RemoteViews(context.packageName, R.layout.widget_buds).apply {
                // Resources, not colours, so the widget follows the phone into dark mode by itself.
                setInt(android.R.id.background, "setBackgroundResource", ground(status.mode))
                setTextViewText(R.id.line, status.line)
                bud(context, status, Side.LEFT, status.left, finish.takeUnless { small }, R.id.left_bud, R.id.left_level, R.id.left_charging)
                bud(context, status, Side.RIGHT, status.right, finish.takeUnless { small }, R.id.right_bud, R.id.right_level, R.id.right_charging)
                for (button in BUTTONS) {
                    val chosen = button.mode == status.mode
                    setInt(button.id, "setBackgroundResource", if (chosen) R.drawable.widget_chosen else R.drawable.widget_choice)
                    setColor(button.id, "setTextColor", if (chosen) R.color.widget_on_chosen else R.color.widget_ink)
                    val name = modeName(button.mode)
                    setContentDescription(button.id, if (chosen) "$name, on" else name)
                    setOnClickPendingIntent(button.id, switchTo(context, button.mode))
                }
                setOnClickPendingIntent(
                    android.R.id.background,
                    PendingIntent.getActivity(
                        context, OPEN_APP, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }

        private fun RemoteViews.bud(
            context: Context, status: BudsStatus, side: Side, level: BatteryLevel?, finish: Finish?, picture: Int, text: Int, charging: Int,
        ) {
            val height = (BUD_HEIGHT_DP * context.resources.displayMetrics.density).toInt()
            setViewVisibility(picture, if (finish == null) View.GONE else View.VISIBLE)
            if (finish != null) setImageViewBitmap(picture, budPicture(side, finish, height))
            setInt(picture, "setImageAlpha", if (status.connected) 255 else 110)
            val shown = level?.let { "${it.percent}%" } ?: "–"
            setTextViewText(text, if (finish == null) "${side.label.first()} $shown" else shown)
            setViewVisibility(charging, if (level?.charging == true) View.VISIBLE else View.GONE)
            setContentDescription(
                text,
                "${side.label} bud, " + (level?.let { "${it.percent}%" } ?: "battery unknown"),
            )
        }

        /** The mode is the request code too. Without that Android would treat all three as the same tap. */
        private fun switchTo(context: Context, mode: Int) = PendingIntent.getBroadcast(
            context, mode,
            Intent(context, BudsWidget::class.java).setAction(ACTION_MODE).putExtra(EXTRA_MODE, mode)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun ground(mode: Int?) = when (mode) {
            ANC_MODE -> R.drawable.widget_ground_anc
            TRANSPARENCY_MODE -> R.drawable.widget_ground_transparency
            else -> R.drawable.widget_ground_off
        }
    }
}
