package com.itimetable.lab.intelligence

import com.google.gson.*
import com.itimetable.lab.domain.*
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*

fun interface AiTransport {
    suspend fun send(body: JsonObject): JsonObject
}

class AiHttpException(val status: Int, message: String) : Exception(message)

class DeepSeekTransport(
    private val key: String,
    private val endpoint: String = "https://api.deepseek.com/responses",
    private val connectMillis: Int = 15000,
    private val readMillis: Int = 90000,
) : AiTransport {
    override suspend fun send(body: JsonObject): JsonObject = coroutineScope {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        suspendCancellableCoroutine { continuation ->
            val worker =
                launch(Dispatchers.IO) {
                    try {
                        connection.requestMethod = "POST"
                        connection.connectTimeout = connectMillis
                        connection.readTimeout = readMillis
                        connection.instanceFollowRedirects = false
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.setRequestProperty("Authorization", "Bearer " + key)
                        val bytes = body.toString().toByteArray(Charsets.UTF_8)
                        require(bytes.size <= 8 * 1024 * 1024) { "内容过大，请分批或裁剪截图" }
                        connection.setFixedLengthStreamingMode(bytes.size)
                        connection.outputStream.use { it.write(bytes) }
                        val status = connection.responseCode
                        if (status !in 200..299)
                            throw AiHttpException(
                                status,
                                when (status) {
                                    401 -> "API Key 无效，请检查后重新保存"
                                    402 -> "DeepSeek 余额不足，请在开放平台查看"
                                    429 -> "请求较多，请稍后重试"
                                    in 500..599 -> "AI 服务暂时不可用，请稍后重试"
                                    else -> "AI 请求未完成（" + status + "），请检查所选内容"
                                },
                            )
                        val response =
                            connection.inputStream.use { stream ->
                                val out = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val n = stream.read(buffer)
                                    if (n < 0) break
                                    require(out.size() + n <= 2 * 1024 * 1024) { "识别结果过大，请分批导入" }
                                    out.write(buffer, 0, n)
                                }
                                out.toString("UTF-8")
                            }
                        val parsed =
                            runCatching { JsonParser.parseString(response).asJsonObject }
                                .getOrElse { throw Exception("AI 返回格式异常，请重试") }
                        if (continuation.isActive) continuation.resume(parsed)
                    } catch (cancelled: CancellationException) {
                        if (continuation.isActive) continuation.cancel(cancelled)
                    } catch (failure: Exception) {
                        if (continuation.isActive)
                            continuation.resumeWithException(
                                if (
                                    failure is AiHttpException ||
                                        failure is IllegalArgumentException
                                )
                                    failure
                                else Exception("连接 AI 服务失败，请检查网络或稍后重试")
                            )
                    } finally {
                        connection.disconnect()
                    }
                }
            continuation.invokeOnCancellation {
                connection.disconnect()
                worker.cancel()
            }
        }
    }
}

data class AiUsage(val input: Int = 0, val output: Int = 0)

class DeepSeekClient(
    private val transport: AiTransport,
    private val onUsage: (AiUsage) -> Unit = {},
) {
    suspend fun response(
        input: JsonArray,
        instructions: String,
        tools: JsonArray? = null,
        json: Boolean = false,
    ): JsonObject {
        val body =
            JsonObject().apply {
                addProperty("model", "deepseek-flash")
                addProperty("instructions", instructions)
                add("input", input)
                addProperty("max_output_tokens", if (json) 12000 else 3000)
                add("reasoning", JsonObject().apply { addProperty("effort", "none") })
                if (json)
                    add(
                        "text",
                        JsonObject().apply {
                            add("format", JsonObject().apply { addProperty("type", "json_object") })
                        },
                    )
                if (tools != null) add("tools", tools)
            }
        val result = transport.send(body)
        result["usage"]
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.let {
                onUsage(AiUsage(it["input_tokens"]?.asInt ?: 0, it["output_tokens"]?.asInt ?: 0))
            }
        require(result["status"]?.asString == "completed") { "AI 未完整返回结果，请缩小识别范围后重试；未保存任何更改" }
        return result
    }

    suspend fun import(text: String, image: String? = null): SmartSchedule {
        require(text.length <= SmartImport.MAX_TEXT) { "文字过长，请分批识别" }
        require(text.isNotBlank() || image != null) { "请先粘贴课表或选择截图" }
        val parts =
            JsonArray().apply {
                add(
                    JsonObject().apply {
                        addProperty("type", "input_text")
                        addProperty("text", text.ifBlank { "请识别这张课表中的全部课程。" })
                    }
                )
                if (image != null)
                    add(
                        JsonObject().apply {
                            addProperty("type", "input_image")
                            addProperty("image_url", image)
                        }
                    )
            }
        val input =
            JsonArray().apply {
                add(
                    JsonObject().apply {
                        addProperty("role", "user")
                        add("content", parts)
                    }
                )
            }
        return SmartImport.read(outputText(response(input, SmartImport.prompt, json = true)))
    }

    companion object {
        fun outputText(response: JsonObject): String =
            response["output"]
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?.toList()
                .orEmpty()
                .filter { it.isJsonObject && it.asJsonObject["type"]?.asString == "message" }
                .flatMap {
                    it.asJsonObject["content"]
                        ?.takeIf { c -> c.isJsonArray }
                        ?.asJsonArray
                        ?.toList()
                        .orEmpty()
                }
                .filter { it.isJsonObject && it.asJsonObject["type"]?.asString == "output_text" }
                .joinToString("\n") { it.asJsonObject["text"]?.asString.orEmpty() }
                .trim()
    }
}
