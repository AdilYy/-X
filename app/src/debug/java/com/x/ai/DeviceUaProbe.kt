package com.x.ai

import java.net.HttpURLConnection
import java.net.URL

/** Debug中的设备默认HTTP请求头探针。 */
object DeviceUaProbe {
    @JvmStatic fun main(args: Array<String>) {
        val code = try { request(args); 0 }
        catch (error: Throwable) { error.printStackTrace(); 1 }
        System.out.flush()
        kotlin.system.exitProcess(code)
    }

    private fun request(args: Array<String>) {
        val url = URL(args.single())
        require(url.host == "127.0.0.1" && url.path == "/ua-probe")
        val http = url.openConnection() as HttpURLConnection
        http.connectTimeout = 5000
        http.readTimeout = 5000
        try {
            println("vmAgent=" + System.getProperty("http.agent"))
            println("response=" + http.responseCode)
            println(http.inputStream.bufferedReader().use { it.readText() })
        } finally { http.disconnect() }
    }
}
