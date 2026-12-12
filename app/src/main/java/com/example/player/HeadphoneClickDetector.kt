package com.example.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Kulaklık medya düğmesi çoklu tıklama algılayıcısı:
 * 1 tıklama -> oynat/duraklat, 2 tıklama -> sonraki, 3 tıklama -> önceki.
 */
class HeadphoneClickDetector(
    private val scope: CoroutineScope,
    private val multiClickWindowMs: Long = 520L,
    private val onSingleClick: () -> Unit,
    private val onDoubleClick: () -> Unit,
    private val onTripleClick: () -> Unit
) {
    private var clickCount = 0
    private var pendingJob: Job? = null

    /**
     * Bir kulaklık/medya basışı kaydeder ve zaman penceresi sonunda uygun aksiyonu tetikler.
     */
    fun registerClick() {
        clickCount += 1
        pendingJob?.cancel()

        if (clickCount >= 3) {
            clickCount = 0
            pendingJob = null
            onTripleClick()
            return
        }

        val snapshotCount = clickCount
        pendingJob = scope.launch {
            delay(multiClickWindowMs)
            val resolved = clickCount
            clickCount = 0
            pendingJob = null
            when (resolved) {
                1 -> onSingleClick()
                2 -> onDoubleClick()
                else -> if (snapshotCount >= 3) onTripleClick()
            }
        }
    }

    /**
     * Bekleyen zamanlayıcıyı iptal eder ve sayacı sıfırlar.
     */
    fun reset() {
        pendingJob?.cancel()
        pendingJob = null
        clickCount = 0
    }
}
