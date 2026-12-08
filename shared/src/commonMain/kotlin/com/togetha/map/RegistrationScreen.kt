package com.togetha.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class Sex(val label: String, val value: String, val accent: AppAccent) {
    Female("женский", "female", AppAccent.Rose),
    Male("мужской", "male", AppAccent.Blue),
}

private val BirthDateFormat = VisualTransformation { input ->
    val display = input.text.take(4).chunked(2).plus(input.text.drop(4))
        .filter { it.isNotEmpty() }.joinToString(".")
    val offsets = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int =
            (offset + (if (offset > 2) 1 else 0) + (if (offset > 4) 1 else 0))

        override fun transformedToOriginal(offset: Int): Int =
            display.take(offset).count { it != '.' }
    }
    TransformedText(AnnotatedString(display), offsets)
}

@Composable
internal fun RegistrationScreen(
    services: AppServices,
    token: String,
    sex: Sex?,
    onSexSelected: (Sex) -> Unit,
    onCompleted: (AccountProfile) -> Unit,
    onUnauthorized: () -> Unit,
) {
    var name by remember(token) { mutableStateOf("") }
    var birthDate by remember(token) { mutableStateOf("") }
    var busy by remember(token) { mutableStateOf(false) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun submit() {
        val selectedSex = sex ?: return
        if (busy || name.isBlank() || birthDate.length != 8) return
        val day = birthDate.take(2)
        val month = birthDate.substring(2, 4)
        val year = birthDate.takeLast(4)
        focus.clearFocus()
        busy = true
        error = null
        scope.launch {
            try {
                val profile = services.call("PUT", "/me", token, buildJsonObject {
                    put("name", name.trim())
                    put("sex", selectedSex.value)
                    put("birth_date", "$year-$month-$day")
                }).toAccountProfile()
                onCompleted(profile)
            } catch (failure: AppFailure) {
                if (failure.unauthorized) onUnauthorized()
                else error = failure.label.lowercase()
            } finally {
                busy = false
            }
        }
    }

    AuthLayout(step = 3, totalSteps = 3) { monoFont ->
        val colors = MaterialTheme.colorScheme
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedContainerColor = colors.surface,
            disabledContainerColor = colors.surface,
            unfocusedBorderColor = colors.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "расскажите о себе",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
            )
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it.take(60)
                    error = null
                },
                placeholder = { Text("имя") },
                singleLine = true,
                enabled = !busy,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "имя" },
            )
            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup()
                    .clip(MaterialTheme.shapes.medium)
                    .background(colors.surfaceVariant)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Sex.entries.forEach { option ->
                    val selected = sex == option
                    val background = if (selected) colors.primary else colors.surfaceVariant
                    val foreground = if (selected) colors.onPrimary else colors.onSurface
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(background)
                            .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                onSexSelected(option)
                                error = null
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SexSymbol(option, foreground)
                        Text(option.label, color = foreground, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            OutlinedTextField(
                value = birthDate,
                onValueChange = { value ->
                    birthDate = value.filter { it in '0'..'9' }.take(8)
                    error = null
                },
                placeholder = { Text("дата рождения") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = BirthDateFormat,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = monoFont),
                singleLine = true,
                enabled = !busy,
                shape = MaterialTheme.shapes.medium,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "дата рождения" },
            )
            error?.let {
                Text(
                    it,
                    color = colors.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            PrimaryActionButton(
                label = if (busy) "сохраняем" else "продолжить",
                enabled = !busy && name.isNotBlank() && sex != null && birthDate.length == 8,
                loading = busy,
                onClick = ::submit,
            )
        }
    }
}

@Composable
private fun SexSymbol(sex: Sex, color: Color) {
    Canvas(Modifier.size(20.dp)) {
        fun point(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        val stroke = 1.7.dp.toPx()
        val radius = size.width * 0.23f
        val center = if (sex == Sex.Female) point(0.5f, 0.34f) else point(0.39f, 0.61f)
        drawCircle(color, radius, center, style = Stroke(stroke))
        if (sex == Sex.Female) {
            drawLine(color, point(0.5f, 0.57f), point(0.5f, 0.91f), stroke, StrokeCap.Round)
            drawLine(color, point(0.34f, 0.75f), point(0.66f, 0.75f), stroke, StrokeCap.Round)
        } else {
            val tip = point(0.86f, 0.14f)
            drawLine(color, point(0.55f, 0.45f), tip, stroke, StrokeCap.Round)
            drawLine(color, point(0.61f, 0.14f), tip, stroke, StrokeCap.Round)
            drawLine(color, point(0.86f, 0.39f), tip, stroke, StrokeCap.Round)
        }
    }
}

@Composable
internal fun AccountLoadingScreen(error: String?, onRetry: () -> Unit) {
    AuthLayout {
        Column(
            Modifier.padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                error ?: "загружаем аккаунт",
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (error == null) MaterialTheme.colorScheme.onBackground
                else MaterialTheme.colorScheme.error,
            )
            if (error != null) {
                PrimaryActionButton("повторить", enabled = true, loading = false, onClick = onRetry)
            }
        }
    }
}
