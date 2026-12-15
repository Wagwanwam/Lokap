package vn.nhom2.lokap.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** Có widget đầu tiên thì bật làm mới định kỳ; gỡ widget cuối thì tắt và xoá ảnh đã lưu. */
class FriendPhotoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FriendPhotoWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        FriendPhotoWidgetWorker.schedulePeriodic(context)
        FriendPhotoWidgetWorker.enqueueNow(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        FriendPhotoWidgetWorker.cancel(context)
        WidgetSnapshotStore.clear(context)
    }
}
