package io.github.ixivpzz.aidiary.domain.model

enum class ErrorKind(val defaultMessageZh: String, val defaultRetryable: Boolean) {
    NETWORK_UNAVAILABLE("网络不可用，请检查连接", true),
    AUTH_FAILED("API Key 无效或已过期", false),
    RATE_LIMITED("请求太频繁，稍后再试", true),
    INSUFFICIENT_QUOTA("账户余额不足", false),
    SERVER_ERROR("服务暂时不可用", true),
    INVALID_FORMAT("模型返回格式异常，可重试", true),
    PAYLOAD_TOO_LARGE("自动压缩后重试", true),
    NOT_CONFIGURED("先去设置里连接你的 AI", false),
    UNKNOWN("处理失败，请稍后重试", true)
}

data class AppError(
    val kind: ErrorKind,
    val message: String = kind.defaultMessageZh,
    val retryable: Boolean = kind.defaultRetryable
)
