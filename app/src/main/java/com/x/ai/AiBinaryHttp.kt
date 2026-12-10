package com.x.ai

import com.x.api.ApiRequest
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 可取消的图片二进制下载。 */
internal object AiBinaryHttp {
    fun request(call: AiCall, address: String, headers: Map<String, String>): ByteArray {
        ApiRequest.address(address); call.check(); call.beforeRequest()
        val http = URL(address).openConnection() as HttpURLConnection
        val detach = call.attach(AiCancellation { http.disconnect() })
        try {
            http.instanceFollowRedirects = false
            http.connectTimeout = 15_000; http.readTimeout = 300_000
            http.requestMethod = "GET"
            headers.forEach(http::setRequestProperty)
            call.check()
            require(http.responseCode in 200..299) { "媒体请求失败（HTTP ${http.responseCode}）" }
            return http.inputStream.use { input -> ByteArrayOutputStream().use { output ->
                val buffer = ByteArray(16_384)
                while (true) {
                    call.check()
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size().toLong() + count <= 32L * 1024 * 1024) { "媒体文件超过本地处理容量" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray().also { require(it.isNotEmpty()) { "媒体返回为空" } }
            } }
        } catch (error: Exception) { call.check(); throw error }
        finally { detach(); http.disconnect() }
    }
}
