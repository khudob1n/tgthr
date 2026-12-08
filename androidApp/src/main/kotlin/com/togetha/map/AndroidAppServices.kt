package com.togetha.map

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.location.LocationManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.roundToInt

private val PHOTO_WORKER = Executors.newSingleThreadExecutor()

internal class AndroidAppServices(private val activity: ComponentActivity) {
    private var pending: ((String?) -> Unit)? = null
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val done = pending
        pending = null
        if (done != null) enableTracking(done)
    }
    private var mapPermissionCallback: ((String?) -> Unit)? = null
    private val mapPermission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val done = mapPermissionCallback
        mapPermissionCallback = null
        done?.invoke(if (granted) mapLocationError() else "разрешите геопозицию в настройках приложения")
    }
    private val notificationPermission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var photoCompletion: ((String?, String?) -> Unit)? = null
    private val photoPicker = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val done = photoCompletion ?: return@registerForActivityResult
        photoCompletion = null
        if (uri == null) {
            done(null, null)
            return@registerForActivityResult
        }
        PHOTO_WORKER.execute {
            val encoded = runCatching {
                val source = ImageDecoder.createSource(activity.contentResolver, uri)
                val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val size = info.size
                    val scale = minOf(1f, 512f / maxOf(size.width, size.height))
                    decoder.setTargetSize(
                        (size.width * scale).roundToInt().coerceAtLeast(1),
                        (size.height * scale).roundToInt().coerceAtLeast(1),
                    )
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val bytes = ByteArrayOutputStream()
                check(image.compress(Bitmap.CompressFormat.JPEG, 82, bytes))
                Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
            }.getOrNull()
            activity.runOnUiThread {
                done(encoded, if (encoded == null) "не удалось открыть фото" else null)
            }
        }
    }

    private fun pickProfilePhoto(done: (String?, String?) -> Unit) {
        photoCompletion = done
        try {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: android.content.ActivityNotFoundException) {
            photoCompletion = null
            done(null, "не удалось открыть галерею")
        }
    }

    private var scanCompletion: ((QrScanResult) -> Unit)? = null
    private val qrScanner = activity.registerForActivityResult(ScanContract()) { result ->
        val done = scanCompletion
        scanCompletion = null
        val manual = result.originalIntent?.getBooleanExtra(PairingScannerActivity.MANUAL_ENTRY, false) == true
        val denied = result.contents == null && !manual &&
            activity.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        done?.invoke(QrScanResult(result.contents, if (denied) "камера недоступна" else null, manual))
    }

    private fun scanQr(done: (QrScanResult) -> Unit) {
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            done(QrScanResult(null, "камера недоступна", true))
            return
        }
        scanCompletion = done
        try {
            qrScanner.launch(ScanOptions().apply {
                setCaptureActivity(PairingScannerActivity::class.java)
                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                setPrompt("наведите камеру на qr-код половинки")
                setBeepEnabled(false)
                setOrientationLocked(false)
            })
        } catch (_: android.content.ActivityNotFoundException) {
            scanCompletion = null
            done(QrScanResult(null, "не удалось открыть камеру", true))
        }
    }

    private fun makeQrImage(payload: String): String? = runCatching {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
        val scale = 8
        val width = matrix.width * scale
        val height = matrix.height * scale
        val pixels = IntArray(width * height) { index ->
            if (matrix[(index % width) / scale, (index / width) / scale]) Color.BLACK else Color.WHITE
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    private val tokenStore = TokenStore(activity)
    private val updates = AndroidUpdates(activity)

    val bridge = AppServices(MapHttp::request, ::requestMapLocationPermission, ::startTracking, ::stopTracking,
        { LiveLocationService.enabled(activity) },
        { activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) },
        "android", BuildConfig.VERSION_CODE, updates::install, tokenStore::load, tokenStore::save, ::pickProfilePhoto, ::makeQrImage, ::scanQr, ::requestDirections)

    private fun requestDirections(path: String, done: (HttpResult) -> Unit) {
        MapHttp.requestDirections(path, activity.getString(R.string.mapbox_access_token), done)
    }

    fun resumeTracking() {
        if (LiveLocationService.enabled(activity)) {
            if (tokenStore.load() != null && hasFineLocation()) enableTracking {}
            else stopTracking()
        }
    }

    private fun requestMapLocationPermission(done: (String?) -> Unit) {
        if (activity.checkSelfPermission(ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            done(mapLocationError())
        } else {
            mapPermissionCallback = done
            mapPermission.launch(ACCESS_COARSE_LOCATION)
        }
    }

    private fun mapLocationError() =
        if (activity.getSystemService(LocationManager::class.java).isLocationEnabled) null
        else "включите геолокацию на устройстве"

    private fun startTracking(token: String, done: (String?) -> Unit) {
        if (token != tokenStore.load()) {
            done("Сессия истекла. Войдите снова.")
        } else if (hasFineLocation()) {
            enableTracking(done)
        } else {
            pending = done
            permission.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
        }
    }

    private fun enableTracking(done: (String?) -> Unit) {
        if (!hasFineLocation()) {
            done("Разрешите точную геопозицию в настройках приложения.")
            return
        }
        if (!activity.getSystemService(LocationManager::class.java).isLocationEnabled) {
            done("Включите геолокацию на устройстве.")
            return
        }
        val error = runCatching { LiveLocationService.start(activity) }.exceptionOrNull()
        done(if (error == null) null else "Не удалось запустить фоновую трансляцию.")
        if (error == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val prefs = activity.getSharedPreferences("togetha-location", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("asked-notifications", false)) {
                prefs.edit().putBoolean("asked-notifications", true).apply()
                notificationPermission.launch(POST_NOTIFICATIONS)
            }
        }
    }

    private fun stopTracking() = LiveLocationService.stop(activity)

    private fun hasFineLocation() =
        activity.checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
}

internal object MapHttp {
    private val network = Executors.newSingleThreadExecutor()

    private val routing = Executors.newSingleThreadExecutor()

    fun request(method: String, path: String, token: String?, body: String?, done: (HttpResult) -> Unit) {
        network.execute {
            done(runCatching {
                val url = URI.create(BuildConfig.API_URL.trimEnd('/') + path)
                send(method, url, token, body)
            }.getOrElse { HttpResult(0, "") })
        }
    }

    fun requestDirections(path: String, token: String, done: (HttpResult) -> Unit) {
        routing.execute {
            done(runCatching {
                check(token.isNotBlank())
                val url = URI(
                    "https", "api.mapbox.com", path,
                    "geometries=geojson&overview=full&alternatives=true&annotations=congestion&access_token=$token", null,
                )
                send("GET", url, null, null)
            }.getOrElse { HttpResult(0, "") })
        }
    }

    private fun send(method: String, url: URI, token: String?, body: String?): HttpResult {
        val connection = url.toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.instanceFollowRedirects = false
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            return HttpResult(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

}

internal class TokenStore(context: Context) {
    private val prefs = context.getSharedPreferences("togetha-session", Context.MODE_PRIVATE)
    private val alias = "togetha-session-key"
    private val entry = "encrypted-token:${BuildConfig.API_URL}"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }

    fun load(): String? {
        val value = prefs.getString(entry, null) ?: return null
        return runCatching {
            val (iv, encrypted) = value.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.doFinal(encrypted).decodeToString()
        }.getOrNull()
    }

    fun save(token: String?) {
        val value = token?.let {
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key())
                val encrypted = cipher.doFinal(it.encodeToByteArray())
                listOf(cipher.iv, encrypted).joinToString(":") { bytes -> Base64.encodeToString(bytes, Base64.NO_WRAP) }
            }.getOrNull()
        }
        prefs.edit().putString(entry, value).apply()
    }
}
