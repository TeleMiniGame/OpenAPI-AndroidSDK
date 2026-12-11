package com.unite.sdk.network

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.unite.sdk.GameSlotSdk
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import org.json.JSONObject

object HttpUtil {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
    // Component authentication is endpoint-bound; do not forward credentials or trust redirects.
    private val componentClient = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private val TAG = "mlog"
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    fun request(
        method: String,
        url: String,
        params: Map<String, Any>? = null,
        extraHeaders: Map<String, String>? = null,
        callback: (Result<String>) -> Unit
    ) {
        val upperMethod = method.uppercase()
        if (upperMethod == "GET") {
            execute(getRequest(url, params, extraHeaders), callback)
        } else if (upperMethod == "POST") {
            val json = if (params != null) JSONObject(params).toString() else "{}"
            val body = json.toRequestBody(JSON_TYPE)

            val request = Request.Builder()
                .url(url)
                .apply { applyCommonHeaders(this, params, extraHeaders) }
                .apply { applyExtraHeaders(this, extraHeaders) }
                .post(body)
                .build()
            execute(request, callback)
        } else {
            mainHandler.post { callback(Result.failure(IllegalArgumentException("Unsupported method: $method"))) }
        }
    }

    private fun getRequest(url: String, params: Map<String, Any>?, headers: Map<String, String>?): Request {
        val query = params.orEmpty().entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value.toString(), "UTF-8")
        }
        val fullUrl = if (query.isEmpty()) url else url + (if ('?' in url) "&" else "?") + query
        return Request.Builder().url(fullUrl)
            .apply { applyCommonHeaders(this, params, headers) }
            .apply { applyExtraHeaders(this, headers) }.get().build()
    }

    internal data class ReceivedBody(val body: String, val receivedAt: Long)

    internal fun getWithReceiptTime(url: String, params: Map<String, String>, headers: Map<String, String>?,
                                    callback: (Result<ReceivedBody>) -> Unit) {
        executeTimed(getRequest(url, params, headers), componentClient, callback)
    }

    fun get(url: String, params: Map<String, Any>? = null, callback: (Result<String>) -> Unit) {
        request("GET", url, params, callback = callback)
    }

    // Published new-component contract: seconds ts and nonempty parameters. Legacy request remains unchanged.
    internal fun getComponent(url: String, params: Map<String, String>, headers: Map<String, String>?, continuationId: String? = null, callback: (Result<String>) -> Unit) {
        val request = componentRequest(url, params, headers, continuationId,
            (System.currentTimeMillis() / 1000).toString(), GameSlotSdk.client_id, GameSlotSdk.secret_key)
        execute(request, callback, componentClient)
    }

    internal fun componentRequest(
        url: String, params: Map<String, String>, headers: Map<String, String>?, continuationId: String?,
        timestamp: String, clientId: String, secret: String
    ): Request {
        val clean = params.filterValues { it.isNotEmpty() }
        // The v4 gameFlow request_id is transmitted but excluded from both signatures.
        val queryParams = if (continuationId == null) clean else clean + ("request_id" to continuationId)
        val query = queryParams.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        return Request.Builder().url(url + (if ('?' in url) "&" else "?") + query)
            .apply { applyCommonHeaders(this, clean, headers, timestamp, clientId, secret) }
            .apply { applyExtraHeaders(this, headers) }.get().build()
    }

    fun post(url: String, bodyParams: Map<String, Any>, callback: (Result<String>) -> Unit) {
        request("POST", url, bodyParams, callback = callback)
    }

    class HttpException(val code: Int, val responseBody: String) : IOException("HTTP $code: $responseBody")

    fun postForm(url: String, bodyParams: Map<String, Any>, callback: (Result<String>) -> Unit) {
        val sb = StringBuilder()
        var first = true
        for ((k, v) in bodyParams) {
            if (!first) sb.append("&") else first = false
            sb.append(URLEncoder.encode(k, "UTF-8"))
            sb.append("=")
            sb.append(URLEncoder.encode(v.toString(), "UTF-8"))
        }
        val media = "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
        val body = sb.toString().toRequestBody(media)
        val request = Request.Builder()
            .url(url)
            .apply { applyCommonHeaders(this, bodyParams) }
            .post(body)
            .build()
        execute(request, callback)
    }

    private fun applyExtraHeaders(builder: Request.Builder, extraHeaders: Map<String, String>?) {
        extraHeaders?.forEach { (k, v) ->
            if (v.isNotEmpty()) builder.header(k, v)
        }
    }

    // 签名版本号。v2 = 完整参数签名（业务参数 + ts + client_id + x-user-ip 全部纳入签名串），
    // 修复 v1 遗留的字段遗漏（client_id 与 x-user-ip 不参与签名、可被伪造）。
    // 过渡期双签名并存：请求同时携带 v1 `sign`（旧服务端继续校验通过）与 `sign-v2` + `sign-ver`
    // （新服务端按 sign-ver 头选择校验规则），待服务端全量支持 v2 后可下线 v1。
    private const val SIGN_VERSION = "2"

    private fun applyCommonHeaders(
        builder: Request.Builder,
        params: Map<String, Any>?,
        extraHeaders: Map<String, String>? = null,
        timestamp: String = System.currentTimeMillis().toString(),
        cid: String = GameSlotSdk.client_id,
        key: String = GameSlotSdk.secret_key
    ) {
        if (cid.isEmpty() || key.isEmpty()) return

        val ts = timestamp
        builder.header("ts", ts)
        builder.header("x-md-global-cid", cid)
        builder.header("sign", buildSignV1(ts, params, key))
        builder.header("sign-v2", buildSignV2(ts, cid, params, extraHeaders, key))
        builder.header("sign-ver", SIGN_VERSION)
    }

    private fun buildSignV1(ts: String, params: Map<String, Any>?, secret: String): String {
        val map = mutableMapOf<String, String>()
        params?.forEach { (k, v) ->
            map[k] = v.toString()
        }
        map["ts"] = ts
        return sha256Lower(secret + joinSorted(map))
    }

    // v2 完整参数签名：业务参数 ∪ { ts, client_id, user_ip(有 x-user-ip 头时) }，
    // key 字典序拼 k1=v1&k2=v2...，sha256Lower(secret + signData)。与 v1 同一散列原语，服务端实现成本低。
    private fun buildSignV2(
        ts: String,
        clientId: String,
        params: Map<String, Any>?,
        extraHeaders: Map<String, String>?,
        secret: String
    ): String {
        val map = mutableMapOf<String, String>()
        params?.forEach { (k, v) ->
            map[k] = v.toString()
        }
        map["ts"] = ts
        map["client_id"] = clientId
        extraHeaders?.get("x-user-ip")?.takeIf { it.isNotEmpty() }?.let { map["user_ip"] = it }
        return sha256Lower(secret + joinSorted(map))
    }

    private fun joinSorted(map: Map<String, String>): String {
        return map.keys
            .sorted()
            .joinToString(separator = "&") { k -> "$k=${map[k].orEmpty()}" }
    }

    private fun sha256Lower(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            out.append(String.format("%02x", b))
        }
        return out.toString()
    }

    private fun execute(request: Request, callback: (Result<String>) -> Unit, transport: OkHttpClient = client) {
        executeTimed(request, transport) { result -> callback(result.map { it.body }) }
    }

    private fun executeTimed(request: Request, transport: OkHttpClient, callback: (Result<ReceivedBody>) -> Unit) {
        transport.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                mainHandler.post { callback(Result.failure(e)) }
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    if (!it.isSuccessful) {
                        val errorBody = it.body?.string().orEmpty()
                        mainHandler.post { callback(Result.failure(HttpException(it.code, errorBody))) }
                        return
                    }
                    val data = it.body?.string().orEmpty()
                    val received = ReceivedBody(data, it.receivedResponseAtMillis)
                    mainHandler.post { callback(Result.success(received)) }
                }
            }
        })
    }
}
