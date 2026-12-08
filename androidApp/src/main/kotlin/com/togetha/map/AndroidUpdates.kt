package com.togetha.map

import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors

internal class AndroidUpdates(private val activity: ComponentActivity) {
    private val executor = Executors.newSingleThreadExecutor()
    private var pending: Pair<UpdateOffer, (String?) -> Unit>? = null
    private val permission = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val (offer, completion) = pending ?: return@registerForActivityResult
        pending = null
        if (activity.packageManager.canRequestPackageInstalls()) {
            download(offer, completion)
        } else {
            completion("Разрешите установку обновлений из Togetha Map.")
        }
    }

    fun install(offer: UpdateOffer, completion: (String?) -> Unit) {
        if (offer.build <= BuildConfig.VERSION_CODE ||
            offer.destination != "/updates/android-${offer.build}.apk" ||
            !offer.sha256.matches(Regex("[a-f0-9]{64}")) ||
            !BuildConfig.API_URL.startsWith("https://")) {
            completion("Обновление недоступно.")
            return
        }
        if (!activity.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
            pending = offer to completion
            runCatching { permission.launch(settings) }.onFailure {
                pending = null
                completion("Не удалось открыть разрешение на установку.")
            }
        } else {
            download(offer, completion)
        }
    }

    private fun download(offer: UpdateOffer, completion: (String?) -> Unit) {
        executor.execute {
            val directory = File(activity.cacheDir, "updates").apply { mkdirs() }
            val apk = File(directory, "togetha-${offer.build}.apk")
            val prepared = runCatching {
                val url = URI.create(BuildConfig.API_URL.trimEnd('/') + offer.destination).toURL()
                val connection = url.openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 12_000
                    connection.readTimeout = 30_000
                    connection.instanceFollowRedirects = false
                    check(connection.responseCode == 200)
                    val digest = MessageDigest.getInstance("SHA-256")
                    connection.inputStream.use { input ->
                        apk.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var size = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                size += count
                                check(size <= 250L * 1024 * 1024)
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    check(actual == offer.sha256)
                } finally {
                    connection.disconnect()
                }
                val manager = activity.packageManager
                val installed = manager.getPackageInfo(activity.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val archive = checkNotNull(manager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES))
                check(archive.packageName == installed.packageName && archive.longVersionCode == offer.build.toLong())
                val installedSigners = checkNotNull(installed.signingInfo).apkContentsSigners.toSet()
                check(archive.signingInfo?.apkContentsSigners?.toSet() == installedSigners)
                FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
            }
            if (prepared.isFailure) apk.delete()
            activity.runOnUiThread {
                val uri = prepared.getOrNull()
                if (uri == null) {
                    completion("Не удалось загрузить и проверить обновление.")
                    return@runOnUiThread
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    clipData = ClipData.newRawUri("Togetha Map", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val launched = runCatching { activity.startActivity(intent) }
                completion(if (launched.isSuccess) null else "Android не смог открыть установщик.")
            }
        }
    }
}
