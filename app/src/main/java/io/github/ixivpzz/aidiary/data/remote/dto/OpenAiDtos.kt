package io.github.ixivpzz.aidiary.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double? = null,
    @SerialName("max_tokens")
    val maxTokens: Int? = null,
    @SerialName("response_format")
    val responseFormat: ResponseFormatDto? = null
)

@Serializable
data class ResponseFormatDto(val type: String = TYPE_JSON_OBJECT) {
    companion object {
        const val TYPE_JSON_OBJECT = "json_object"
    }
}

@Serializable
data class ImageUrlPayload(val url: String)

@Serializable
data class ContentPart(
    val type: String,
    val text: String? = null,
    @SerialName("image_url")
    val imageUrl: ImageUrlPayload? = null
) {
    companion object {
        const val TYPE_TEXT = "text"
        const val TYPE_IMAGE_URL = "image_url"
        private const val DATA_URI_JPEG_PREFIX = "data:image/jpeg;base64,"

        fun text(text: String): ContentPart = ContentPart(
            type = TYPE_TEXT,
            text = text
        )

        fun jpegBase64(base64Jpeg: String): ContentPart = ContentPart(
            type = TYPE_IMAGE_URL,
            imageUrl = ImageUrlPayload(url = "$DATA_URI_JPEG_PREFIX$base64Jpeg")
        )
    }
}

@Serializable
data class ChatMessage(val role: String, val content: JsonElement) {
    companion object {
        fun text(role: String, text: String): ChatMessage = ChatMessage(
            role = role,
            content = JsonPrimitive(text)
        )

        fun multimodal(role: String, parts: List<ContentPart>, json: Json): ChatMessage = ChatMessage(
            role = role,
            content = json.encodeToJsonElement(ListSerializer(ContentPart.serializer()), parts)
        )
    }
}

@Serializable
data class ChatCompletionResponse(val choices: List<ChatChoice> = emptyList())

@Serializable
data class ChatChoice(val message: ChatChoiceMessage? = null)

@Serializable
data class ChatChoiceMessage(val role: String? = null, val content: JsonElement? = null) {
    fun extractText(): String? {
        val element = content ?: return null
        return when (element) {
            is JsonPrimitive -> element.contentOrNull
            is JsonArray -> element.mapNotNull { item ->
                val textField = (item as? JsonObject)?.get(TEXT_FIELD_KEY) as? JsonPrimitive
                textField?.contentOrNull
            }.joinToString(separator = "").takeIf { it.isNotBlank() }
            else -> null
        }
    }

    companion object {
        private const val TEXT_FIELD_KEY = "text"
    }
}

@Serializable
data class OpenAiErrorDetail(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null,
    val param: String? = null
)

@Serializable
data class OpenAiErrorEnvelope(
    val error: OpenAiErrorDetail? = null,
    val message: String? = null,
    val code: String? = null,
    val detail: String? = null
) {
    fun combinedSummary(): String = listOfNotNull(
        error?.code,
        error?.type,
        error?.param,
        error?.message,
        code,
        message,
        detail
    ).joinToString(separator = " ")
}
