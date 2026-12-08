package com.togetha.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.compose.resources.decodeToImageBitmap

private const val PAIRING_CODE_LENGTH = 6
private const val LEGACY_PAIRING_CODE_LENGTH = 10
private const val PAIRING_QR_PREFIX = "tgthr:pair:"
private val pairingQrCode = Regex("[A-HJ-NP-Z2-9]{6}(?:[A-HJ-NP-Z2-9]{4})?")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileScreen(
    services: AppServices,
    token: String,
    profile: AccountProfile,
    paired: Boolean,
    partnerPosition: PartnerPosition?,
    partnerIdentity: MapIdentity?,
    updates: AppUpdates,
    positionAgeSeconds: Long?,
    partnerCheckFailed: Boolean,
    onShowPartner: () -> Unit,
    modifier: Modifier,
    onUnauthorized: () -> Unit,
    onSignOut: () -> Unit,
    changePairing: (Boolean) -> Unit,
) {
    var inviteCode by remember(token, paired) { mutableStateOf("") }
    var joinCode by remember(token, paired) { mutableStateOf("") }
    var showPairing by remember(token, paired) { mutableStateOf(false) }
    var showManual by remember(token, paired) { mutableStateOf(false) }
    var busy by remember(token) { mutableStateOf(false) }
    var pairingError by remember(token, paired) { mutableStateOf<String?>(null) }
    val partnerName = partnerIdentity?.name
    val partnerPhoto = remember(partnerIdentity?.photo) { decodeMapPhoto(partnerIdentity?.photo) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val mono = rememberMonoFontFamily()
    val codeFocus = remember { FocusRequester() }

    LaunchedEffect(inviteCode) {
        if (inviteCode.isNotEmpty()) {
            delay(600_000)
            inviteCode = ""
        }
    }

    fun runPairingAction(action: suspend () -> Unit) {
        if (busy) return
        focus.clearFocus()
        busy = true
        pairingError = null
        scope.launch {
            try {
                action()
            } catch (error: AppFailure) {
                if (error.unauthorized) onUnauthorized()
                pairingError = error.label.lowercase()
            } finally {
                busy = false
            }
        }
    }

    val legacyCode = joinCode.length == LEGACY_PAIRING_CODE_LENGTH
    val canJoin = (joinCode.length == PAIRING_CODE_LENGTH || legacyCode) && !busy

    suspend fun connectWithCode(code: String) {
        services.call("POST", "/partner/join", token, buildJsonObject { put("code", code) })
        changePairing(true)
    }

    fun submitJoinCode() {
        if (canJoin) runPairingAction { connectWithCode(joinCode.uppercase()) }
    }

    fun scanInvitation() {
        runPairingAction {
            val scan = services.scanPairingQr()
            if (scan.manualEntry || scan.error != null) showManual = true
            scan.error?.let { throw AppFailure(it) }
            val payload = scan.payload ?: return@runPairingAction
            val code = payload.removePrefix(PAIRING_QR_PREFIX)
            if (code == payload || !pairingQrCode.matches(code)) {
                throw AppFailure("это не qr-код приглашения tgthr")
            }
            connectWithCode(code)
        }
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProfileHeader(
                services = services,
                token = token,
                profile = profile,
                onUnauthorized = onUnauthorized,
            )

            if (paired) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    shape = MaterialTheme.shapes.large,
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileAvatar(partnerPhoto, 48.dp, "фото половинки")
                            Column {
                                Text(
                                    partnerName ?: "половинка",
                                    Modifier.semantics { heading() },
                                    style = typography.titleLarge,
                                )
                                Text(
                                    if (partnerName == null) "подключена" else "половинка подключена",
                                    style = typography.labelLarge,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = colors.surfaceVariant,
                            contentColor = colors.onSurfaceVariant,
                        ) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("геопозиция", style = typography.titleSmall)
                                if (partnerPosition != null) {
                                    Text(
                                        "точность ±${partnerPosition.accuracy.roundToInt()} м",
                                        style = typography.bodyMedium,
                                    )
                                    positionAgeSeconds?.let { seconds ->
                                        Text("обновлено ${locationAge(seconds)}", style = typography.bodyMedium)
                                    }
                                } else {
                                    Text(
                                        if (partnerCheckFailed) "не удалось обновить геопозицию"
                                        else "свежая геопозиция недоступна",
                                        style = typography.bodyMedium,
                                    )
                                    Text(
                                        if (partnerCheckFailed) "проверим снова автоматически"
                                        else "точка появится на карте, когда половинка передаст свежую геопозицию",
                                        style = typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        if (partnerPosition != null) {
                            TgthrActionButton(
                                onClick = onShowPartner,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("показать на карте") }
                        }
                        if (token == DEMO_SESSION) {
                            Text(DEMO_READ_ONLY, color = colors.onSurfaceVariant, style = typography.bodyMedium)
                        } else {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    runPairingAction {
                                        services.call("DELETE", "/partner", token)
                                        changePairing(false)
                                    }
                                },
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("отключить половинку") }
                        }
                        pairingError?.let { ProfileError(it) }
                    }
                }
            } else if (token != DEMO_SESSION) {
                TgthrActionButton(
                    onClick = { showPairing = true },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                ) { Text("подключить половинку") }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("обновления", Modifier.semantics { heading() }, style = typography.titleMedium)
                    Text(
                        "установлена сборка ${services.installedBuild}",
                        color = colors.onSurfaceVariant,
                        style = typography.bodyMedium,
                    )
                    TextButton(
                        enabled = !updates.checking,
                        onClick = {
                            val offer = updates.offer
                            if (offer != null) updates.selected = offer
                            else scope.launch { updates.check(manual = true) }
                        },
                    ) {
                        Text(
                            when {
                                updates.checking -> "проверяем…"
                                updates.offer != null -> "обновить"
                                else -> "проверить обновления"
                            },
                        )
                    }
                    updates.manualStatus?.let { status ->
                        Text(
                            status,
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (updates.checkFailed) colors.error else colors.onSurfaceVariant,
                            style = typography.bodyMedium,
                        )
                    }
                }
            }
            TextButton(
                enabled = !busy,
                onClick = onSignOut,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("выйти из аккаунта")
            }
        }
    }

    UpdateDialog(services, updates)

    if (showPairing && !paired) {
        ModalBottomSheet(
            shape = MaterialTheme.shapes.extraLarge,
            onDismissRequest = {
                showPairing = false
                showManual = false
                pairingError = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface,
        ) {
            Column(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 480.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (showManual) "код половинки" else "подключение половинки",
                    Modifier.semantics { heading() },
                    style = typography.titleLarge,
                )
                if (showManual) {
                    OtpCodeField(
                        value = joinCode,
                        phase = OtpPhase.Typing,
                        enabled = !busy,
                        isError = false,
                        monoFont = mono,
                        focusRequester = codeFocus,
                        onValueChange = { value ->
                            val normalized = value.lowercase()
                                .filter { it in "abcdefghjklmnpqrstuvwxyz23456789" }
                            joinCode = if (normalized.length == LEGACY_PAIRING_CODE_LENGTH) normalized
                            else normalized.take(PAIRING_CODE_LENGTH)
                        },
                        onDone = ::submitJoinCode,
                        cellCount = if (legacyCode) LEGACY_PAIRING_CODE_LENGTH else PAIRING_CODE_LENGTH,
                        keyboardType = KeyboardType.Ascii,
                        contentLabel = "код половинки",
                    )
                    Button(
                        enabled = canJoin,
                        onClick = ::submitJoinCode,
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            disabledContainerColor = colors.surfaceVariant,
                            disabledContentColor = colors.onSurfaceVariant,
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("подключить половинку") }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            focus.clearFocus()
                            showManual = false
                            pairingError = null
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("назад к qr-коду") }
                } else {
                    Button(
                        enabled = !busy,
                        onClick = ::scanInvitation,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("сканировать qr-код") }

                    if (inviteCode.isNotEmpty()) {
                        PairingInvitation(services, inviteCode)
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            runPairingAction {
                                inviteCode = services.call("POST", "/partner/invite", token)["code"]
                                    ?.jsonPrimitive?.contentOrNull?.lowercase()
                                    ?: throw AppFailure("не удалось получить код приглашения")
                            }
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(if (inviteCode.isEmpty()) "показать мой qr-код" else "создать новый qr-код")
                    }
                }
                pairingError?.let { ProfileError(it) }
            }
        }
    }
}

@OptIn(ExperimentalEncodingApi::class)
@Composable
private fun PairingInvitation(services: AppServices, code: String) {
    val qr = remember(services, code) {
        runCatching {
            services.makeQrImage(PAIRING_QR_PREFIX + code.uppercase())
                ?.let { Base64.decode(it).decodeToImageBitmap() }
        }.getOrNull()
    }
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val mono = rememberMonoFontFamily()
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (qr != null) {
                Image(
                    bitmap = qr,
                    contentDescription = "qr-код приглашения",
                    modifier = Modifier.clip(MaterialTheme.shapes.small)
                        .background(Color.White).padding(28.dp).size(144.dp),
                    filterQuality = FilterQuality.None,
                )
                Text("покажите qr-код половинке", style = typography.bodyMedium)
            } else {
                Text("не удалось показать qr-код. передайте код вручную.", style = typography.bodyMedium)
            }
            SelectionContainer {
                Text(code, style = typography.titleMedium.copy(fontFamily = mono))
            }
            Text("приглашение действует 10 минут", style = typography.labelMedium)
        }
    }
}

private suspend fun AppServices.scanPairingQr(): QrScanResult = suspendCancellableCoroutine { continuation ->
    scanQr { continuation.resume(it) }
}

@Composable
private fun ProfileError(message: String) {
    Text(
        message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
