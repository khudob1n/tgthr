package com.togetha.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

private const val RESEND_COOLDOWN_SECONDS = 60
private const val RU_PHONE_LENGTH = 10
private const val TOAST_DURATION_MS = 3_000L
private val CONTROL_HEIGHT = 60.dp

internal enum class OtpPhase {
    Typing,
    Checking,
    Verified,
    Rejected,
}

private data class LoginToast(
    val id: Int,
    val message: String,
    val isError: Boolean,
)

private fun extractRussianPhoneDigits(input: String): String {
    val digits = input.filter { it in '0'..'9' }
    val national = if (digits.length >= 11 && (digits.startsWith("7") || digits.startsWith("8"))) {
        digits.drop(1)
    } else {
        digits
    }
    return national.take(RU_PHONE_LENGTH)
}

private fun formatRussianPhone(digits: String): String = buildString {
    digits.forEachIndexed { index, char ->
        when (index) {
            3 -> append(' ')
            6, 8 -> append('-')
        }
        append(char)
    }
}

private object RussianPhoneVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text.take(RU_PHONE_LENGTH)
        val formatted = formatRussianPhone(raw)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val clamped = offset.coerceIn(0, raw.length)
                return when {
                    clamped <= 3 -> clamped
                    clamped <= 6 -> clamped + 1
                    clamped <= 8 -> clamped + 2
                    else -> clamped + 3
                }.coerceIn(0, formatted.length)
            }

            override fun transformedToOriginal(offset: Int): Int {
                val clamped = offset.coerceIn(0, formatted.length)
                return when {
                    clamped <= 3 -> clamped
                    clamped <= 7 -> clamped - 1
                    clamped <= 10 -> clamped - 2
                    else -> clamped - 3
                }.coerceIn(0, raw.length)
            }
        }
        return TransformedText(AnnotatedString(formatted), mapping)
    }
}

private data class ActiveChallenge(
    val id: String,
    val phoneDisplay: String,
    val phoneNormalized: String,
    val local: Boolean,
    val telegram: Boolean,
)

@Composable
internal fun LoginScreen(
    services: AppServices,
    onAuthenticated: (String) -> Unit,
) {
    LoginScreenContent(services = services, onAuthenticated = onAuthenticated)
}

@Composable
private fun LoginScreenContent(
    services: AppServices,
    onAuthenticated: (String) -> Unit,
) {
    var phoneDigits by remember { mutableStateOf("") }
    var activeChallenge by remember { mutableStateOf<ActiveChallenge?>(null) }
    var code by remember { mutableStateOf("") }
    var lastFailedCode by remember { mutableStateOf<String?>(null) }
    var otpPhase by remember { mutableStateOf(OtpPhase.Typing) }
    var resendSeconds by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("") }
    var fieldError by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<LoginToast?>(null) }
    var toastSeq by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    fun showToast(message: String, isError: Boolean) {
        toastSeq += 1
        toast = LoginToast(id = toastSeq, message = message.lowercase(), isError = isError)
        if (isError) fieldError = true
    }

    LaunchedEffect(toast?.id) {
        val current = toast ?: return@LaunchedEffect
        delay(TOAST_DURATION_MS)
        if (toast?.id == current.id) {
            toast = null
            if (current.isError) fieldError = false
        }
    }

    val phoneValid = phoneDigits.length == RU_PHONE_LENGTH
    val normalizedPhone = "+7$phoneDigits"
    val isDemoNumber = normalizedPhone == DEMO_PHONE
    val formattedPhoneDisplay = "+7 ${formatRussianPhone(phoneDigits)}"

    LaunchedEffect(activeChallenge?.id) {
        if (activeChallenge == null) {
            resendSeconds = 0
            return@LaunchedEffect
        }
        resendSeconds = RESEND_COOLDOWN_SECONDS
        while (resendSeconds > 0) {
            delay(1_000)
            resendSeconds -= 1
        }
    }

    fun startAuth(isResend: Boolean) {
        if (busy || !phoneValid) return
        focusManager.clearFocus()
        busy = true
        busyLabel = when {
            isDemoNumber -> "открываем демо…"
            isResend -> "отправляем новый код…"
            else -> "отправляем код…"
        }
        fieldError = false
        toast = null

        scope.launch {
            try {
                val response = services.call(
                    method = "POST",
                    path = "/auth/start",
                    body = buildJsonObject { put("phone", normalizedPhone) },
                )
                val session = response["token"]?.jsonPrimitive?.contentOrNull
                if (session != null) {
                    services.saveToken(session)
                    onAuthenticated(session)
                    return@launch
                }
                val challengeId = response["challenge"]?.jsonPrimitive?.content
                    ?: throw AppFailure("сервер не вернул запрос подтверждения.")
                val isLocal = response["local"]?.jsonPrimitive?.booleanOrNull == true
                activeChallenge = ActiveChallenge(
                    id = challengeId,
                    phoneDisplay = formattedPhoneDisplay,
                    phoneNormalized = normalizedPhone,
                    local = isLocal,
                    telegram = response["channel"]?.jsonPrimitive?.contentOrNull == "telegram",
                )
                code = ""
                lastFailedCode = null
                otpPhase = OtpPhase.Typing
                if (isResend) {
                    showToast("новый код отправлен.", isError = false)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: AppFailure) {
                showToast(error.label, isError = true)
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    fun verifyCode(codeToVerify: String) {
        val current = activeChallenge ?: return
        if (busy || codeToVerify.length != 6) return
        focusManager.clearFocus()
        busy = true
        otpPhase = OtpPhase.Checking
        fieldError = false
        toast = null

        scope.launch {
            try {
                val response = services.call(
                    method = "POST",
                    path = "/auth/verify",
                    body = buildJsonObject {
                        put("challenge", current.id)
                        put("code", codeToVerify)
                    },
                )
                val token = response["token"]?.jsonPrimitive?.content
                    ?: throw AppFailure("сервер не вернул сессию.")
                services.saveToken(token)
                otpPhase = OtpPhase.Verified
                delay(650)
                onAuthenticated(token)
            } catch (error: CancellationException) {
                throw error
            } catch (error: AppFailure) {
                lastFailedCode = codeToVerify
                otpPhase = OtpPhase.Rejected
                showToast(error.label, isError = true)
                delay(720)
                if (activeChallenge?.id == current.id && otpPhase == OtpPhase.Rejected) {
                    code = ""
                    lastFailedCode = null
                    otpPhase = OtpPhase.Typing
                }
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    LaunchedEffect(code, activeChallenge?.id) {
        if (activeChallenge != null && code.length == 6 && !busy && otpPhase == OtpPhase.Typing && code != lastFailedCode) {
            verifyCode(code)
        }
    }

    AuthLayout(
        step = if (activeChallenge == null) 1 else 2,
        overlay = {
            AnimatedVisibility(
                visible = toast != null,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .widthIn(max = 380.dp),
            ) {
                toast?.let { currentToast ->
                    ToastBanner(
                        message = currentToast.message,
                        isError = currentToast.isError,
                        onDismiss = {
                            toast = null
                            fieldError = false
                        },
                    )
                }
            }
        },
    ) { monoFont ->
        AnimatedContent(
            targetState = activeChallenge,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "login_step",
        ) { currentChallenge ->
            if (currentChallenge == null) {
                PhoneStepContent(
                    phoneDigits = phoneDigits,
                    phoneValid = phoneValid,
                    isDemoNumber = isDemoNumber,
                    busy = busy,
                    busyLabel = busyLabel,
                    hasError = fieldError,
                    monoFont = monoFont,
                    onPhoneChange = { value ->
                        phoneDigits = extractRussianPhoneDigits(value)
                        fieldError = false
                    },
                    onClearPhone = {
                        phoneDigits = ""
                        fieldError = false
                    },
                    onSubmit = { startAuth(isResend = false) },
                )
            } else {
                CodeStepContent(
                    challenge = currentChallenge,
                    code = code,
                    otpPhase = otpPhase,
                    resendSeconds = resendSeconds,
                    busy = busy,
                    hasError = fieldError,
                    monoFont = monoFont,
                    onCodeChange = { next ->
                        if (otpPhase != OtpPhase.Typing) return@CodeStepContent
                        val digits = next.filter { it in '0'..'9' }.take(6)
                        code = digits
                        if (digits != lastFailedCode) {
                            fieldError = false
                        }
                    },
                    onSubmit = { verifyCode(code) },
                    onResend = { startAuth(isResend = true) },
                    onChangePhone = {
                        if (!busy) {
                            activeChallenge = null
                            code = ""
                            lastFailedCode = null
                            otpPhase = OtpPhase.Typing
                            fieldError = false
                            toast = null
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun AuthLayout(
    step: Int? = null,
    totalSteps: Int = 2,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable (FontFamily) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        val isDark = isSystemInDarkTheme()
        val monoFont = rememberMonoFontFamily()
        Box(modifier = Modifier.fillMaxSize()) {
            CrtWarpBackground(
                color = MaterialTheme.colorScheme.secondary,
                backgroundColor = MaterialTheme.colorScheme.background,
                lightMode = !isDark,
                curvature = 0.25f,
                persistence = 0.4f,
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    LoginHeader(
                        step = step,
                        totalSteps = totalSteps,
                        monoFont = monoFont,
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp),
                    ) {
                        content(monoFont)
                    }
                }
            }
            overlay()
        }
    }
}

@Composable
private fun LoginHeader(
    step: Int?,
    totalSteps: Int,
    monoFont: FontFamily,
) {
    val brandColor = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TogethaLogo(
                modifier = Modifier.size(34.dp),
                tint = brandColor,
            )
            Text(
                text = "tgthr",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                ),
                color = brandColor,
            )
        }
        if (step != null) Text(
            text = "0$step / 0$totalSteps",
            style = MaterialTheme.typography.labelLarge.copy(
                fontFamily = monoFont,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp,
            ),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
        )
    }
}

@Composable
private fun PhoneStepContent(
    phoneDigits: String,
    phoneValid: Boolean,
    isDemoNumber: Boolean,
    busy: Boolean,
    busyLabel: String,
    hasError: Boolean,
    monoFont: FontFamily,
    onPhoneChange: (String) -> Unit,
    onClearPhone: () -> Unit,
    onSubmit: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "введите номер телефона",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = if (isDemoNumber) "деморежим доступен без кода"
                else "и мы отправим на него код для подтверждения",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val phoneTextStyle = MaterialTheme.typography.titleMedium.copy(
                fontFamily = monoFont,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.sp,
            )
            OutlinedTextField(
                value = phoneDigits,
                onValueChange = onPhoneChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CONTROL_HEIGHT)
                    .semantics { contentDescription = "номер телефона" },
                textStyle = phoneTextStyle,
                enabled = !busy,
                singleLine = true,
                isError = hasError,
                shape = MaterialTheme.shapes.medium,
                visualTransformation = RussianPhoneVisualTransformation,
                leadingIcon = {
                    Text(
                        text = "+7",
                        style = phoneTextStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                    )
                },
                placeholder = {
                    Text(
                        text = "900 000-00-00",
                        style = phoneTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                },
                trailingIcon = if (phoneDigits.isNotEmpty() && !busy) {
                    {
                        IconButton(
                            onClick = onClearPhone,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .semantics { contentDescription = "очистить номер" },
                        ) {
                            val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
                            Canvas(modifier = Modifier.size(12.dp)) {
                                val stroke = 1.8.dp.toPx()
                                drawLine(
                                    color = iconColor,
                                    start = Offset(0f, 0f),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    color = iconColor,
                                    start = Offset(size.width, 0f),
                                    end = Offset(0f, size.height),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                } else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (phoneValid && !busy) onSubmit() },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    errorBorderColor = MaterialTheme.colorScheme.error,
                    cursorColor = MaterialTheme.colorScheme.onSurface,
                ),
            )

            PrimaryActionButton(
                label = when {
                    busy -> busyLabel
                    isDemoNumber -> "войти в демо"
                    else -> "получить код"
                },
                enabled = phoneValid && !busy,
                loading = busy,
                onClick = onSubmit,
            )
        }
    }
}

@Composable
private fun CodeStepContent(
    challenge: ActiveChallenge,
    code: String,
    otpPhase: OtpPhase,
    resendSeconds: Int,
    busy: Boolean,
    hasError: Boolean,
    monoFont: FontFamily,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onResend: () -> Unit,
    onChangePhone: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(challenge.id, otpPhase) {
        if (otpPhase == OtpPhase.Typing && code.isEmpty()) {
            focusRequester.requestFocus()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = when {
                    challenge.local -> "код подтверждения"
                    challenge.telegram -> "код из telegram"
                    else -> "код из sms"
                },
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
            val phoneHighlight = SpanStyle(
                fontFamily = monoFont,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = buildAnnotatedString {
                    if (challenge.local) {
                        append("код для номера ")
                        withStyle(phoneHighlight) { append(challenge.phoneDisplay) }
                        append(" показан в журнале локального сервера")
                    } else {
                        append(if (challenge.telegram) "мы отправили код в telegram на номер " else "мы отправили 6-значный код на номер ")
                        withStyle(phoneHighlight) { append(challenge.phoneDisplay) }
                        append(".")
                    }
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OtpCodeField(
                value = code,
                phase = otpPhase,
                enabled = !busy && otpPhase == OtpPhase.Typing,
                isError = hasError || otpPhase == OtpPhase.Rejected,
                monoFont = monoFont,
                focusRequester = focusRequester,
                onValueChange = onCodeChange,
                onDone = { if (code.length == 6 && !busy) onSubmit() },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    enabled = !busy,
                    onClick = onChangePhone,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "изменить номер",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (resendSeconds > 0) {
                    Text(
                        text = "повтор через $resendSeconds с",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                    )
                } else {
                    TextButton(
                        enabled = !busy,
                        onClick = onResend,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "отправить снова",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun otpSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
internal fun OtpCodeField(
    value: String,
    phase: OtpPhase,
    enabled: Boolean,
    isError: Boolean,
    monoFont: FontFamily,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    cellCount: Int = 6,
    keyboardType: KeyboardType = KeyboardType.NumberPassword,
    contentLabel: String = "код подтверждения из 6 цифр",
) {
    val compact = cellCount > 6
    val gapDp = if (compact) 4.dp else 8.dp
    val popDurationMs = 220f
    val shakeDurationMs = 560f
    val digitEasing = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    var focused by remember { mutableStateOf(false) }
    var nowMs by remember { mutableFloatStateOf(0f) }
    var prevLength by remember { mutableIntStateOf(value.length) }
    val popStartMs = remember(cellCount) { FloatArray(cellCount) { -10_000f } }
    var rejectStartMs by remember { mutableFloatStateOf(-10_000f) }

    // Detect newly entered digits (including multi-digit paste with 45ms stagger)
    LaunchedEffect(value.length) {
        if (value.length > prevLength) {
            val base = nowMs
            for (i in prevLength until min(value.length, cellCount)) {
                popStartMs[i] = base + (i - prevLength) * 45f
            }
        }
        prevLength = value.length
    }

    // Track rejection timestamp for shiver + right-to-left drain
    LaunchedEffect(phase) {
        if (phase == OtpPhase.Rejected) {
            rejectStartMs = nowMs
        }
    }

    // Drive frame clock while any wave/pop/shake/check animation is active
    val clockActive = phase == OtpPhase.Checking ||
        phase == OtpPhase.Rejected ||
        popStartMs.any { nowMs - it in -300f..popDurationMs + 50f }

    LaunchedEffect(clockActive, phase, value.length) {
        var originNs = -1L
        val startOffset = nowMs
        while (true) {
            var keepRunning = false
            withFrameNanos { frameNs ->
                if (originNs < 0L) originNs = frameNs
                nowMs = startOffset + (frameNs - originNs) / 1_000_000f
                val anyPop = popStartMs.any { nowMs - it in -300f..(popDurationMs + 40f) }
                val shaking = phase == OtpPhase.Rejected && (nowMs - rejectStartMs) < (shakeDurationMs + cellCount * 45f + 220f)
                keepRunning = phase == OtpPhase.Checking || anyPop || shaking
            }
            if (!keepRunning) break
        }
    }

    // Spring-animated fuse progress when verified (0 -> 1)
    val mergeAnim = remember { Animatable(0f) }
    LaunchedEffect(phase) {
        if (phase == OtpPhase.Verified) {
            mergeAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 210f),
            )
        } else if (mergeAnim.value != 0f) {
            mergeAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 320f),
            )
        }
    }

    // Breathing caret alpha
    val caretTransition = rememberInfiniteTransition(label = "otp_caret")
    val caretPulse by caretTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "otp_caret_pulse",
    )

    val caretXAnim = remember { Animatable(-1f) }

    BasicTextField(
        value = TextFieldValue(text = value, selection = TextRange(value.length)),
        onValueChange = { onValueChange(it.text) },
        enabled = enabled,
        singleLine = true,
        cursorBrush = SolidColor(Color.Transparent),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = contentLabel },
        decorationBox = { innerTextField ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CONTROL_HEIGHT),
            ) {
                val density = LocalDensity.current
                val rowWidthPx = with(density) { maxWidth.toPx() }
                val gapPx = with(density) { gapDp.toPx() }
                val cellWidthPx = ((rowWidthPx - gapPx * (cellCount - 1)) / cellCount).coerceAtLeast(1f)
                val cellWidthDp = with(density) { cellWidthPx.toDp() }
                val midX = (rowWidthPx - cellWidthPx) / 2f
                val activeIndex = value.length.coerceAtMost(cellCount - 1)
                val targetCaretX = activeIndex * (cellWidthPx + gapPx) + cellWidthPx / 2f

                LaunchedEffect(targetCaretX) {
                    if (caretXAnim.value < 0f) {
                        caretXAnim.snapTo(targetCaretX)
                    } else {
                        caretXAnim.animateTo(
                            targetValue = targetCaretX,
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
                        )
                    }
                }

                val rawMerge = mergeAnim.value
                val merge = rawMerge.coerceIn(0f, 1f)
                val over = rawMerge - 1f
                val cellShape = if (compact) MaterialTheme.shapes.small else MaterialTheme.shapes.medium
                val digitStyle = if (compact) {
                    MaterialTheme.typography.bodyMedium.copy(
                        fontSize = minOf(16f, with(density) { cellWidthDp.toSp().value }).sp,
                    )
                } else {
                    MaterialTheme.typography.headlineMedium
                }

                val sinceReject = nowMs - rejectStartMs
                val shakeAmpPx = with(density) { 5.dp.toPx() }
                val drainMaxPx = with(density) { 8.dp.toPx() }

                // Cell motion for entry, checking, rejection, and confirmation.
                repeat(cellCount) { index ->
                    val char = value.getOrNull(index)?.toString().orEmpty()
                    val isCurrent = focused && phase == OtpPhase.Typing && index == activeIndex
                    val homeX = index * (cellWidthPx + gapPx)

                    val shakeX = if (phase == OtpPhase.Rejected && sinceReject in 0f..shakeDurationMs) {
                        (shakeAmpPx * exp(-sinceReject / 190f) *
                            sin((sinceReject / 1000f) * (PI * 2.0) * 10.0 + index * 0.55)).toFloat()
                    } else {
                        0f
                    }

                    val cellX = homeX + (midX - homeX) * merge + shakeX

                    val popScale = run {
                        val at = popStartMs[index]
                        val u = (nowMs - at) / popDurationMs
                        if (u > 0f && u < 1f) 1f + 0.045f * sin(PI * u).toFloat() else 1f
                    }
                    val breathScale = if (phase == OtpPhase.Checking) {
                        val u = ((nowMs % 900f) / 900f) * (cellCount + 2) - index
                        val wave = if (u > 0f && u < 2f) sin((u / 2f) * PI).toFloat() else 0f
                        1f - 0.07f * wave
                    } else {
                        popScale
                    }

                    val targetBorderColor = when {
                        phase == OtpPhase.Verified -> MaterialTheme.colorScheme.primary
                        isError -> MaterialTheme.colorScheme.error
                        isCurrent -> MaterialTheme.colorScheme.onSurface
                        char.isNotEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.outline
                    }
                    val borderColor by animateColorAsState(
                        targetValue = targetBorderColor,
                        animationSpec = tween(160),
                        label = "otp_border_color_$index",
                    )
                    val borderWidth by animateDpAsState(
                        targetValue = if (isCurrent || isError || phase == OtpPhase.Verified) 2.dp else 1.dp,
                        animationSpec = tween(140),
                        label = "otp_border_width_$index",
                    )
                    val targetContainerColor = when {
                        phase == OtpPhase.Verified -> MaterialTheme.colorScheme.primary
                        isError -> MaterialTheme.colorScheme.errorContainer
                        !enabled -> MaterialTheme.colorScheme.surfaceVariant
                        else -> MaterialTheme.colorScheme.surface
                    }
                    val containerColor by animateColorAsState(
                        targetValue = targetContainerColor,
                        animationSpec = tween(160),
                        label = "otp_container_color_$index",
                    )

                    val digitOut = if (phase == OtpPhase.Rejected) {
                        otpSmoothstep(0f, 1f, (sinceReject - 260f - (cellCount - 1 - index) * 45f) / 200f)
                    } else {
                        0f
                    }
                    val slotAlpha = 1f - otpSmoothstep(0f, 0.45f, merge)

                    Box(
                        modifier = Modifier
                            .width(cellWidthDp)
                            .height(CONTROL_HEIGHT)
                            .graphicsLayer {
                                translationX = cellX
                                scaleX = breathScale
                                scaleY = breathScale
                            }
                            .clip(cellShape)
                            .background(containerColor)
                            .border(borderWidth, borderColor, cellShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (char.isNotEmpty()) {
                            OtpAnimatedDigit(
                                char = char,
                                slotKey = "$index-$char",
                                monoFont = monoFont,
                                digitStyle = digitStyle,
                                isError = isError,
                                drainProgress = digitOut,
                                drainMaxPx = drainMaxPx,
                                slotAlpha = slotAlpha,
                                easing = digitEasing,
                            )
                        }
                    }
                }

                // Sliding, velocity-stretched breathing caret
                val showCaret = focused && phase == OtpPhase.Typing && value.length < cellCount && merge < 0.08f
                val caretOpacity by animateDpAsState(
                    targetValue = if (showCaret) 1.dp else 0.dp,
                    animationSpec = tween(140),
                    label = "otp_caret_vis",
                )
                if (caretOpacity > 0.dp && caretXAnim.value >= 0f) {
                    val speedStretch = 1f + min(3.2f, abs(caretXAnim.velocity) / 1400f)
                    val caretWidthPx = with(density) { 2.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(2.dp)
                            .height(22.dp)
                            .graphicsLayer {
                                translationX = caretXAnim.value - caretWidthPx / 2f
                                scaleX = speedStretch
                                alpha = (caretOpacity.value) * caretPulse
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface),
                    )
                }

                // Verified rounded rectangle that grows from the center as cells fuse
                val verifiedGrow = otpSmoothstep(0.25f, 1f, merge)
                if (verifiedGrow > 0.01f) {
                    val stretch = over.coerceAtLeast(-0.12f)
                    val verifiedWidthDp = (maxWidth * verifiedGrow * (1f + stretch * 0.65f))
                        .coerceAtLeast(cellWidthDp)
                    val verifiedScaleY = 1f - stretch * 0.45f
                    val labelProgress = otpSmoothstep(0.65f, 1f, merge)

                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .requiredWidth(verifiedWidthDp)
                            .height(CONTROL_HEIGHT)
                            .graphicsLayer {
                                scaleY = verifiedScaleY
                            }
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.graphicsLayer {
                                alpha = labelProgress
                                val s = 0.92f + 0.08f * labelProgress
                                scaleX = s
                                scaleY = s
                            },
                        ) {
                            OtpVerifiedCheckmark(color = MaterialTheme.colorScheme.onPrimary)
                            Text(
                                text = "подтверждено",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier.matchParentSize().alpha(0f),
                    propagateMinConstraints = true,
                ) {
                    innerTextField()
                }
            }
        },
    )
}

@Composable
private fun OtpAnimatedDigit(
    char: String,
    slotKey: String,
    monoFont: FontFamily,
    digitStyle: TextStyle,
    isError: Boolean,
    drainProgress: Float,
    drainMaxPx: Float,
    slotAlpha: Float,
    easing: CubicBezierEasing,
) {
    val enterAnim = remember(slotKey) { Animatable(0f) }
    LaunchedEffect(slotKey) {
        enterAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 280, easing = easing),
        )
    }
    val density = LocalDensity.current
    val risePx = with(density) { 12.dp.toPx() }
    val textColor by animateColorAsState(
        targetValue = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(160),
        label = "otp_digit_color",
    )

    val p = enterAnim.value
    Text(
        text = char,
        style = digitStyle.copy(
            fontFamily = monoFont,
            fontWeight = FontWeight.SemiBold,
        ),
        color = textColor,
        textAlign = TextAlign.Center,
        modifier = Modifier.graphicsLayer {
            translationY = (1f - p) * risePx + drainProgress * drainMaxPx
            val s = 0.86f + 0.14f * p
            scaleX = s
            scaleY = s
            alpha = p * (1f - drainProgress) * slotAlpha
        },
    )
}

@Composable
private fun OtpVerifiedCheckmark(color: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.78f)
            lineTo(w * 0.84f, h * 0.26f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun ToastBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val container = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    val content = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.background
    }
    val border = if (isError) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onDismiss)
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = container,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = content,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
internal fun PrimaryActionButton(
    label: String,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    TgthrActionButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(CONTROL_HEIGHT),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
