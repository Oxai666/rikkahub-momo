package me.rerere.rikkahub.data.datastore

import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.provider.ApiKeyEntry
import me.rerere.ai.provider.OAuthCredential
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.utils.SecretCipher

private const val TAG = "SecretFields"

/**
 * 日志要能容忍「没有 Android 运行时」：JVM 单测里 android.util.Log 直接抛
 * "Method w in android.util.Log not mocked"，日志不该把加解密这条主路径带崩。
 */
private fun logWarn(message: String, error: Throwable) {
    runCatching { Log.w(TAG, message, error) }
}

/** 会被加密的字段名（providers / keyPools 的 JSON 里）。 */
private val SECRET_FIELD_NAMES = setOf("apiKey", "key", "accessToken", "refreshToken")

/**
 * 这段落盘 JSON 里有没有还没加密的明文凭据。
 *
 * 启动时用它判断要不要做一次重写：新装（没有任何 key）和已经加密过的数据都返回 false，
 * 于是不产生多余的写盘 —— 那一步会把「一次写入」变成「两次」，并且被单测盯着。
 */
internal fun jsonHasPlaintextSecret(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: return false
    var found = false
    fun walk(element: JsonElement) {
        if (found) return
        when (element) {
            is JsonObject -> element.forEach { (name, value) ->
                val primitive = value as? JsonPrimitive
                if (name in SECRET_FIELD_NAMES && primitive != null && primitive.isString) {
                    val text = primitive.content
                    if (text.isNotBlank() && !text.startsWith(SECRET_PREFIX)) {
                        found = true
                        return
                    }
                }
                walk(value)
            }

            is JsonArray -> element.forEach(::walk)
            else -> Unit
        }
    }
    walk(root)
    return found
}

/** [SecretCipher] 的输出前缀。带这个前缀才当密文，其余一律按老明文读。 */
private const val SECRET_PREFIX = "v1:"

/** 盘上这个值是不是还没加密的明文（非空且没有 v1: 前缀）。 */
internal fun needsSecretSealing(value: String?): Boolean =
    value != null && value.isNotBlank() && !value.startsWith(SECRET_PREFIX)

/**
 * 把明文 secret 变成密文。已经是密文、或者本来就是空串时原样返回 —— 所以这个函数可以被
 * 反复调用（每次写盘都过一遍也没问题）。
 *
 * 加密失败（Keystore 不可用）时退回明文，不能因此丢 key：宁可密文没加上，也不能让用户
 * 的提供商配置写坏。
 */
internal fun sealSecret(plaintext: String): String = when {
    plaintext.isBlank() -> plaintext
    plaintext.startsWith(SECRET_PREFIX) -> plaintext
    else -> runCatching { SecretCipher.encrypt(plaintext) }
        .onFailure { logWarn("encrypt failed, keeping plaintext", it) }
        .getOrDefault(plaintext)
}

/**
 * 把密文还原成明文。解不开时返回空串，**不抛异常**：
 *
 * 换机恢复备份 / Keystore 被清之后，旧密文是解不出来的。这时候抛异常会让整份 settings
 * 读不出来（ProviderSetting 全没了），丢一个 key 让人重填远比丢整张配置表好。
 */
internal fun unsealSecret(value: String): String = when {
    value.isBlank() -> value
    !value.startsWith(SECRET_PREFIX) -> value
    else -> runCatching { SecretCipher.decrypt(value) }
        .onFailure { logWarn("decrypt failed, secret dropped (needs re-entry)", it) }
        .getOrDefault("")
}

/**
 * 落盘前把 [ProviderSetting] 里的凭据字段加密。
 *
 * 覆盖：三个 ApiKey 型提供商（OpenAI / Google / Claude）的 apiKey，以及两个账号型提供商
 * （ChatGPT / Grok）的 OAuth access/refresh token。
 */
internal fun sealProviders(providers: List<ProviderSetting>): List<ProviderSetting> =
    providers.map { provider ->
        when (provider) {
            is ProviderSetting.OpenAI -> provider.copy(apiKey = sealSecret(provider.apiKey))
            is ProviderSetting.Google -> provider.copy(apiKey = sealSecret(provider.apiKey))
            is ProviderSetting.Claude -> provider.copy(apiKey = sealSecret(provider.apiKey))
            is ProviderSetting.Account -> provider.withCredential(provider.credential?.seal())
            else -> provider
        }
    }

/** 读盘后把 [ProviderSetting] 里的凭据字段还原成明文。 */
internal fun unsealProviders(providers: List<ProviderSetting>): List<ProviderSetting> =
    providers.map { provider ->
        when (provider) {
            is ProviderSetting.OpenAI -> provider.copy(apiKey = unsealSecret(provider.apiKey))
            is ProviderSetting.Google -> provider.copy(apiKey = unsealSecret(provider.apiKey))
            is ProviderSetting.Claude -> provider.copy(apiKey = unsealSecret(provider.apiKey))
            is ProviderSetting.Account -> provider.withCredential(provider.credential?.unseal())
            else -> provider
        }
    }

internal fun sealKeyPools(pools: Map<String, List<ApiKeyEntry>>): Map<String, List<ApiKeyEntry>> =
    pools.mapValues { (_, entries) -> entries.map { it.copy(key = sealSecret(it.key)) } }

internal fun unsealKeyPools(pools: Map<String, List<ApiKeyEntry>>): Map<String, List<ApiKeyEntry>> =
    pools.mapValues { (_, entries) -> entries.map { it.copy(key = unsealSecret(it.key)) } }

private fun OAuthCredential.seal(): OAuthCredential = copy(
    accessToken = sealSecret(accessToken),
    refreshToken = refreshToken?.let(::sealSecret),
)

/**
 * 备份用的脱敏副本：凭据一律清空。
 *
 * 备份 zip 是要传到 WebDAV / S3 的，所以不能带 key；密文带过去也没意义 ——
 * Keystore 密钥不出本机，换机解不开。代价是「用备份迁移」之后要重新填 key。
 */
internal fun Settings.redactedForBackup(): Settings = copy(
    providers = providers.map { it.withoutSecrets() },
    keyPools = keyPools.mapValues { (_, entries) -> entries.map { it.copy(key = "") } },
    webServerAccessPassword = "",
)

private fun ProviderSetting.withoutSecrets(): ProviderSetting = when (this) {
    is ProviderSetting.OpenAI -> copy(apiKey = "")
    is ProviderSetting.Google -> copy(apiKey = "")
    is ProviderSetting.Claude -> copy(apiKey = "")
    is ProviderSetting.Account -> withCredential(credential?.copy(accessToken = "", refreshToken = null))
    else -> this
}

private fun OAuthCredential.unseal(): OAuthCredential = copy(
    accessToken = unsealSecret(accessToken),
    refreshToken = refreshToken?.let(::unsealSecret),
)
