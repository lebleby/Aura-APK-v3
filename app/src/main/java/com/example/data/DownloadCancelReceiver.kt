package com.example.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * İndirme bildirimindeki İptal ("X") düğmesine dokunulduğunda aktif indirmeyi durdurur,
 * kısmi dosyaları temizler ve bildirimi kapatır.
 */
class DownloadCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == MediaDownloadManager.ACTION_CANCEL_DOWNLOAD) {
            val taskId = intent.getStringExtra(MediaDownloadManager.EXTRA_TASK_ID)
            MediaDownloadManager.requestGlobalCancel(context, taskId)
        }
    }
}
