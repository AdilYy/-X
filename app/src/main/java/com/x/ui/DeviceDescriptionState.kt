package com.x.ui

import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** 进程内共享的最终设备型号。 */
internal object DeviceDescriptionState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableDescription = MutableStateFlow<String?>(null)
    val description: StateFlow<String?> = mutableDescription.asStateFlow()

    init {
        scope.launch {
            val marketName = readMarketName()
            mutableDescription.value = deviceDescription(
                    Build.MANUFACTURER,
                    Build.MODEL,
                    Build.SUPPORTED_ABIS.firstOrNull(),
                    marketName
            )
        }
    }

    private fun readMarketName(): String? = runCatching {
        val process = ProcessBuilder("/system/bin/getprop", "ro.product.marketname")
                .redirectErrorStream(true)
                .start()
        try {
            if (process.waitFor(1, TimeUnit.SECONDS)) {
                process.inputStream.bufferedReader().use { it.readLine()?.trim() }
            } else {
                null
            }
        } finally {
            process.destroyForcibly()
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}
