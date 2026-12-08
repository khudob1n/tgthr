package com.togetha.map

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import togetha_map.shared.generated.resources.Res
import togetha_map.shared.generated.resources.tab_profile_frosted

@Composable
internal fun ProfileHeader(
    services: AppServices,
    token: String,
    profile: AccountProfile,
    onUnauthorized: () -> Unit,
) {
    var photo by remember(token) { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember(token) { mutableStateOf(false) }
    var loaded by remember(token) { mutableStateOf(false) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val mono = rememberMonoFontFamily()
    val photoShape = MaterialTheme.shapes.small

    suspend fun updatePhoto(request: suspend () -> ImageBitmap?) {
        busy = true
        error = null
        try {
            photo = request()
            loaded = true
        } catch (failure: AppFailure) {
            if (failure.unauthorized) onUnauthorized()
            else error = failure.label.lowercase()
        } finally {
            busy = false
        }
    }

    LaunchedEffect(token) {
        updatePhoto { services.loadProfilePhoto("GET", token) }
    }

    val photoSize = 72.dp
    val badgeOverhang = 5.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp - badgeOverhang),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(photoSize + badgeOverhang)) {
            val currentPhoto = photo
            ProfileAvatar(currentPhoto, photoSize, "фото профиля")
            if (token != DEMO_SESSION) {
                val photoAction = if (currentPhoto == null) "добавить фото" else "сменить фото"
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd).size(48.dp)
                        .semantics { contentDescription = photoAction }
                        .clickable(enabled = !busy, role = Role.Button) {
                            if (!busy) scope.launch {
                                updatePhoto {
                                    val selected = services.selectProfilePhoto()
                                    if (selected == null) photo else services.loadProfilePhoto("PUT", token, selected)
                                }
                            }
                        },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Box(
                        modifier = Modifier.size(28.dp).clip(photoShape)
                            .background(colors.primary)
                            .border(1.dp, colors.surface, photoShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", color = colors.onPrimary, style = typography.titleMedium)
                    }
                }
            }
        }
        Column(
            Modifier.weight(1f).padding(bottom = badgeOverhang),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                profile.name?.lowercase() ?: profile.phone,
                Modifier.semantics { heading() },
                style = typography.headlineMedium,
            )
            if (profile.name != null) {
                SelectionContainer {
                    Text(profile.phone, style = typography.bodyLarge.copy(fontFamily = mono))
                }
            }
        }
    }

    if (photo != null) {
        TextButton(
            enabled = !busy,
            modifier = Modifier.heightIn(min = 48.dp),
            onClick = {
                if (!busy) scope.launch {
                    updatePhoto { services.loadProfilePhoto("DELETE", token) }
                }
            },
        ) { Text("удалить фото") }
    } else if (!loaded && error != null) {
        TextButton(
            enabled = !busy,
            modifier = Modifier.heightIn(min = 48.dp),
            onClick = {
                if (!busy) scope.launch {
                    updatePhoto { services.loadProfilePhoto("GET", token) }
                }
            },
        ) { Text("повторить загрузку фото") }
    }
    error?.let {
        Text(
            it,
            color = colors.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = typography.bodyMedium,
        )
    }
}

private suspend fun AppServices.selectProfilePhoto(): String? = suspendCancellableCoroutine { continuation ->
    pickProfilePhoto { photo, error ->
        if (error == null) continuation.resume(photo)
        else continuation.resumeWithException(AppFailure(error))
    }
}

@Composable
internal fun ProfileAvatar(photo: ImageBitmap?, size: Dp, photoDescription: String) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.size(size).clip(MaterialTheme.shapes.small).background(colors.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            Image(photo, photoDescription, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            Image(
                painterResource(Res.drawable.tab_profile_frosted),
                contentDescription = null,
                modifier = Modifier.size(size * 0.45f),
                colorFilter = ColorFilter.tint(colors.onPrimaryContainer),
            )
        }
    }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun AppServices.loadProfilePhoto(method: String, token: String, photo: String? = null): ImageBitmap? {
    val body = photo?.let { buildJsonObject { put("photo", it) } }
    val encoded = call(method, "/me/photo", token, body)["photo"]?.jsonPrimitive?.contentOrNull
        ?: return null
    return runCatching { Base64.decode(encoded).decodeToImageBitmap() }
        .getOrElse { throw AppFailure("не удалось открыть фото профиля") }
}
