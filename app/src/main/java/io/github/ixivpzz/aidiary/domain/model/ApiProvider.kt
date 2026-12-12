package io.github.ixivpzz.aidiary.domain.model

enum class ApiProvider(
    val wireValue: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String
) {
    DEEPSEEK(
        wireValue = "deepseek",
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat"
    ),
    KIMI(
        wireValue = "kimi",
        displayName = "Kimi (月之暗面)",
        defaultBaseUrl = "https://api.moonshot.cn/v1",
        defaultModel = "moonshot-v1-8k-vision-preview"
    ),
    SILICONFLOW(
        wireValue = "siliconflow",
        displayName = "硅基流动 SiliconFlow",
        defaultBaseUrl = "https://api.siliconflow.cn/v1",
        defaultModel = "Qwen/Qwen2.5-VL-72B-Instruct"
    ),
    OPENROUTER(
        wireValue = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "google/gemini-2.5-flash"
    ),
    CUSTOM(
        wireValue = "custom",
        displayName = "自定义 OpenAI 兼容",
        defaultBaseUrl = "",
        defaultModel = ""
    )
    ;

    companion object {
        fun fromWire(value: String?): ApiProvider? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}
