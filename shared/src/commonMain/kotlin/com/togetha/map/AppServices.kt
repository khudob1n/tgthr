package com.togetha.map

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class QrScanResult(val payload: String?, val error: String?, val manualEntry: Boolean)

class HttpResult(val status: Int, val body: String)
class ExactLocation(val latitude: Double, val longitude: Double, val accuracy: Double)

class AppServices(
    val request: (String, String, String?, String?, (HttpResult) -> Unit) -> Unit,
    val requestMapLocationPermission: (((String?) -> Unit) -> Unit),
    val startTracking: (String, (String?) -> Unit) -> Unit,
    val stopTracking: () -> Unit,
    val trackingEnabled: () -> Boolean,
    val isForeground: () -> Boolean,
    val updatePlatform: String,
    val installedBuild: Int,
    val installUpdate: (UpdateOffer, (String?) -> Unit) -> Unit,
    val loadToken: () -> String?,
    val saveToken: (String?) -> Unit,
    val pickProfilePhoto: (((String?, String?) -> Unit) -> Unit),
    val makeQrImage: (String) -> String?,
    val scanQr: (((QrScanResult) -> Unit) -> Unit),
    val requestDirections: (String, (HttpResult) -> Unit) -> Unit,
) {
    internal suspend fun call(
        method: String,
        path: String,
        token: String? = null,
        body: JsonObject? = null,
    ): JsonObject {
        val response = suspendCancellableCoroutine { continuation ->
            request(method, path, token, body?.toString()) { continuation.resume(it) }
        }
        if (response.status == 0) throw AppFailure("Сервер недоступен. Попробуйте ещё раз.")
        val payload = runCatching { Json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { throw AppFailure("Не удалось прочитать ответ сервера.") }
        if (response.status !in 200..299) {
            val message = when (payload["error"]?.jsonPrimitive?.content) {
                "test_phone_required" -> "Для этой сборки доступен вход с тестовым номером."
                "invalid_phone" -> "Введите номер в международном формате."
                "invalid_code" -> "Код неверный или истёк. Проверьте код или запросите новый."
                "invalid_photo" -> "не удалось сохранить фото. выберите другой снимок."
                "invalid_name" -> "введите имя длиной до 60 символов."
                "invalid_sex" -> "выберите пол."
                "invalid_birth_date" -> "укажите реальную дату рождения."
                "already_paired" -> "у аккаунта уже есть половинка."
                "demo_read_only" -> DEMO_READ_ONLY
                "invalid_invite" -> "Код приглашения неверный или истёк."
                "rate_limited" -> "Слишком много запросов. Попробуйте позже."
                "sms_unavailable" -> "Сейчас не удалось отправить SMS. Попробуйте позже."
                "telegram_unavailable" -> "не удалось обработать код через telegram. попробуйте позже."
                "unauthorized" -> "Сессия истекла. Войдите снова."
                else -> "Сервер не смог выполнить запрос."
            }
            throw AppFailure(message, response.status == 401)
        }
        return payload
    }


}

internal class AppFailure(val label: String, val unauthorized: Boolean = false) : Exception(label)

internal data class AccountProfile(
    val phone: String,
    val name: String?,
    val registrationRequired: Boolean,
    val sex: Sex?,
)

internal fun JsonObject.toAccountProfile(): AccountProfile = AccountProfile(
    phone = this["phone"]?.jsonPrimitive?.contentOrNull
        ?: throw AppFailure("не удалось загрузить номер"),
    name = this["name"]?.jsonPrimitive?.contentOrNull,
    registrationRequired = this["registration_required"]?.jsonPrimitive?.booleanOrNull == true,
    sex = this["sex"]?.jsonPrimitive?.contentOrNull?.let { value ->
        Sex.entries.firstOrNull { it.value == value }
    },
)
