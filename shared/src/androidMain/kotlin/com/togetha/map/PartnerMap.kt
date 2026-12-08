package com.togetha.map

import com.togetha.map.shared.R

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.util.Base64
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.bindgen.Value
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.GlyphsRasterizationMode
import com.mapbox.maps.GlyphsRasterizationOptions
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.ViewAnnotationAnchor
import com.mapbox.maps.applyDefaultParams
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPolylineAnnotationManager
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
import com.mapbox.maps.viewannotation.geometry
import com.mapbox.maps.viewannotation.annotationAnchor
import com.mapbox.maps.viewannotation.viewAnnotationOptions
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal actual fun PlatformMap(settings: MapSettings, modifier: Modifier) {
    val latestSettings = rememberUpdatedState(settings)
    val appearance = remember { MapAppearance() }
    val partner = remember { PersonAnnotation("половинка", "♥") }
    val own = remember { PersonAnnotation("я", "я") }
    val viewport = remember { PersonViewport() }
    val routeOverlay = remember { RouteOverlay() }
    val context = LocalContext.current
    val topInset = WindowInsets.safeDrawing.getTop(LocalDensity.current)
    val ownPoint = remember { mutableStateOf<Point?>(null) }

    LaunchedEffect(context, settings.isVisible) {
        if (!settings.isVisible) return@LaunchedEffect
        val locations = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { position ->
            ownPoint.value = Point.fromLngLat(position.longitude, position.latitude)
            latestSettings.value.reportOwnLocation(MapCoordinate(position.latitude, position.longitude))
        }
        try {
            var observing = false
            while (true) {
                val permitted = context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (permitted && !observing) {
                    val providers = if (LocationManager.FUSED_PROVIDER in locations.allProviders) {
                        listOf(LocationManager.FUSED_PROVIDER)
                    } else {
                        locations.allProviders.filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
                    }
                    observing = providers.map { provider ->
                        runCatching { locations.requestLocationUpdates(provider, 1_000L, 0f, context.mainExecutor, listener) }.isSuccess
                    }.any { it }
                } else if (!permitted && observing) {
                    locations.removeUpdates(listener)
                    ownPoint.value = null
                    latestSettings.value.reportOwnLocation(null)
                    observing = false
                }
                delay(1_000)
            }
        } finally {
            locations.removeUpdates(listener)
            ownPoint.value = null
            latestSettings.value.reportOwnLocation(null)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val options = MapInitOptions(
                context = context,
                mapOptions = MapOptions.Builder()
                    .applyDefaultParams(context)
                    .glyphsRasterizationOptions(
                        GlyphsRasterizationOptions.Builder()
                            .rasterizationMode(GlyphsRasterizationMode.NO_GLYPHS_RASTERIZED_LOCALLY)
                            .build()
                    )
                    .build(),
                cameraOptions = CameraOptions.Builder()
                    .center(Point.fromLngLat(settings.centerLongitude, settings.centerLatitude))
                    .zoom(settings.zoom)
                    .pitch(settings.pitch)
                    .build(),
                textureView = true,
                styleUri = null
            )
            MapView(context, options).apply {
                gestures.updateSettings {
                    pitchEnabled = false
                    rotateEnabled = false
                }
                compass.enabled = false
                scalebar.enabled = false
                logo.position = Gravity.TOP or Gravity.START
                attribution.position = Gravity.TOP or Gravity.END

                val styleJson = context.assets.open("MapStyle.json").bufferedReader().use { it.readText() }
                mapboxMap.loadStyle(styleJson) { style -> appearance.apply(style, latestSettings.value) }
            }
        },
        onRelease = { it.onDestroy() },
        update = { map ->
            val topMargin = (topInset + map.context.px(8)).toFloat()
            if (map.logo.marginTop != topMargin) map.logo.marginTop = topMargin
            if (map.attribution.marginTop != topMargin) map.attribution.marginTop = topMargin
            map.importantForAccessibility = if (settings.isVisible) {
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            map.mapboxMap.style?.let { appearance.apply(it, settings) }
            val ownLocation = ownPoint.value
            val partnerPoint = settings.partnerPosition?.let { Point.fromLngLat(it.longitude, it.latitude) }
            val distance = FloatArray(1)
            val closeTogether = ownLocation != null && partnerPoint != null && run {
                Location.distanceBetween(
                    ownLocation.latitude(), ownLocation.longitude(),
                    partnerPoint.latitude(), partnerPoint.longitude(), distance,
                )
                distance[0] < 30
            }
            own.update(map, ownLocation, settings.ownIdentity, settings.dark, if (closeTogether) -25 else 0)
            partner.update(map, partnerPoint, settings.partnerIdentity, settings.dark, if (closeTogether) 25 else 0)
            if (settings.isVisible) {
                viewport.update(map, ownLocation, partnerPoint, settings)
                routeOverlay.update(map, settings) { latestSettings.value }
            }
        }
    )
}

private class RouteOverlay {
    private var manager: PolylineAnnotationManager? = null
    private var renderedRoute: MapRoute? = null
    private var renderedDark: Boolean? = null

    fun update(map: MapView, settings: MapSettings, latestSettings: () -> MapSettings) {
        val route = settings.route
        val routeChanged = route !== renderedRoute
        if (!routeChanged && renderedDark == settings.dark) return
        renderedRoute = route
        renderedDark = settings.dark
        manager?.deleteAll()
        if (route == null) return

        val points = route.points.map { Point.fromLngLat(it.longitude, it.latitude) }
        val overlay = manager ?: map.annotations.createPolylineAnnotationManager().also { manager = it }
        val baseLine = PolylineAnnotationOptions()
            .withPoints(points)
            .withLineWidth(6.0)
            .withLineSortKey(0.0)
            .withLineColor(if (settings.dark) "#7AC7FF" else "#0F54B8")
        val trafficLines = route.trafficSegments.map { segment ->
            PolylineAnnotationOptions()
                .withPoints(segment.points.map { Point.fromLngLat(it.longitude, it.latitude) })
                .withLineWidth(6.0)
                .withLineSortKey(1.0)
                .withLineColor(segment.colorRgb or 0xFF000000.toInt())
        }
        overlay.create(listOf(baseLine) + trafficLines)
        if (!routeChanged) return

        fun isCurrent(): Boolean {
            val current = latestSettings()
            return current.isVisible && current.route === route &&
                current.centerRequest == settings.centerRequest && !current.routeActive &&
                current.isThreeDimensional == settings.isThreeDimensional
        }
        map.afterLayout {
            if (isCurrent()) {
                val top = map.context.px(96).toDouble().coerceAtMost(map.height / 3.0)
                val bottom = map.context.px(92).toDouble().coerceAtMost(map.height / 3.0)
                val side = map.context.px(48).toDouble().coerceAtMost(map.width / 3.0)
                map.mapboxMap.cameraForCoordinates(
                    points, CameraOptions.Builder().pitch(settings.pitch).build(),
                    EdgeInsets(top, side, bottom, side), settings.focusZoom, null,
                ) { camera ->
                    if (isCurrent()) map.mapboxMap.setCamera(camera)
                }
            }
        }
    }
}

private class PersonViewport {
    private var centeredOnOwn = false
    private var hadPartner = false
    private var handledCenterRequest = 0
    private var latestCenterRequest = 0
    private var threeDimensional: Boolean? = null
    private var followedPoint: Point? = null

    fun update(map: MapView, own: Point?, partner: Point?, settings: MapSettings) {
        val camera = map.mapboxMap
        val request = settings.centerRequest
        latestCenterRequest = request
        if (threeDimensional != settings.isThreeDimensional) {
            threeDimensional = settings.isThreeDimensional
            val options = CameraOptions.Builder().pitch(settings.pitch)
            if (settings.isThreeDimensional) {
                options.zoom(maxOf(camera.cameraState.zoom, settings.focusZoom))
            }
            camera.setCamera(options.build())
        }
        if (settings.routeActive) {
            val target = if (settings.demo) {
                settings.route?.points?.firstOrNull()?.let { Point.fromLngLat(it.longitude, it.latitude) }
            } else own
            if (target != null && target != followedPoint) {
                followedPoint = target
                camera.setCamera(CameraOptions.Builder()
                    .center(target).zoom(maxOf(16.0, settings.focusZoom)).pitch(settings.pitch).build())
            }
            return
        }
        followedPoint = null
        if (handledCenterRequest != request) {
            val target = (if (settings.centerOnOwn) own else partner) ?: return
            camera.setCamera(CameraOptions.Builder().center(target).zoom(settings.focusZoom).pitch(settings.pitch).build())
            handledCenterRequest = request
        }
        if (handledCenterRequest != 0 || settings.route != null) return
        when {
            own != null && partner != null && (!centeredOnOwn || !hadPartner) -> {
                map.afterLayout {
                    val top = map.context.px(96).toDouble().coerceAtMost(map.height / 3.0)
                    val bottom = map.context.px(56).toDouble().coerceAtMost(map.height / 3.0)
                    val horizontal = map.context.px(64).toDouble().coerceAtMost(map.width / 3.0)
                    camera.cameraForCoordinates(
                        listOf(own, partner), CameraOptions.Builder().pitch(settings.pitch).build(),
                        EdgeInsets(top, horizontal, bottom, horizontal), settings.focusZoom, null,
                    ) { options ->
                        if (latestCenterRequest == request && threeDimensional == settings.isThreeDimensional) {
                            camera.setCamera(options)
                        }
                    }
                }
            }
            own != null && !centeredOnOwn ->
                camera.setCamera(CameraOptions.Builder().center(own).zoom(settings.focusZoom).pitch(settings.pitch).build())
            partner != null && !hadPartner ->
                camera.setCamera(CameraOptions.Builder().center(partner).zoom(settings.focusZoom).pitch(settings.pitch).build())
        }
        if (own != null) centeredOnOwn = true
        if (partner != null) hadPartner = true
    }
}

private fun View.afterLayout(action: () -> Unit) {
    if (isLaidOut) {
        action()
        return
    }
    addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
        override fun onLayoutChange(
            view: View, left: Int, top: Int, right: Int, bottom: Int,
            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
        ) {
            view.removeOnLayoutChangeListener(this)
            action()
        }
    })
}

private class PersonAnnotation(private val role: String, private val symbol: String) {
    private var marker: FrameLayout? = null
    private var encodedPhoto: String? = null

    fun update(map: MapView, point: Point?, identity: MapIdentity?, dark: Boolean, offset: Int) {
        if (point == null) {
            marker?.let { map.viewAnnotationManager.removeViewAnnotation(it) }
            marker = null
            return
        }
        val context = map.context
        val options = viewAnnotationOptions {
            geometry(point)
            annotationAnchor {
                anchor(ViewAnnotationAnchor.BOTTOM)
                offsetX(context.px(offset).toDouble())
            }
            allowOverlap(true)
        }
        val current = marker
        val shapeColor = Color.parseColor(if (dark) "#242F42" else "#F5F7FC")
        val accent = Color.parseColor(if (dark) "#B8D1F7" else "#3B547D")
        val view = current ?: FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(context.px(48), context.px(54))
            addView(View(context).apply { rotation = 45f }, FrameLayout.LayoutParams(context.px(10), context.px(10), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = context.px(2)
            })
            addView(View(context), FrameLayout.LayoutParams(context.px(48), context.px(48)))
            addView(context.label(symbol, 17f, 700), FrameLayout.LayoutParams(context.px(48), context.px(48)))
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
            }, FrameLayout.LayoutParams(context.px(40), context.px(40), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = context.px(4)
            })
            addView(context.label(symbol, 9f, 700), FrameLayout.LayoutParams(
                context.px(16), context.px(16), Gravity.TOP or Gravity.END,
            ).apply {
                topMargin = context.px(30)
                marginEnd = context.px(2)
            })
        }
        view.contentDescription = listOfNotNull(role, identity?.name).joinToString(", ")
        view.getChildAt(0).background = context.shape(accent, 2)
        view.getChildAt(1).background = context.shape(shapeColor, 17, accent)
        val fallback = view.getChildAt(2) as TextView
        fallback.setTextColor(accent)
        val photo = view.getChildAt(3) as ImageView
        photo.background = context.shape(Color.TRANSPARENT, 13)
        val badge = view.getChildAt(4) as TextView
        badge.setTextColor(shapeColor)
        badge.background = context.shape(accent, 8)
        if (current == null || encodedPhoto != identity?.photo) {
            encodedPhoto = identity?.photo
            val bitmap = encodedPhoto?.let {
                runCatching {
                    val bytes = Base64.decode(it, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            }
            photo.setImageBitmap(bitmap)
            photo.visibility = if (bitmap == null) View.GONE else View.VISIBLE
            fallback.visibility = if (bitmap == null) View.VISIBLE else View.GONE
            badge.visibility = photo.visibility
        }
        if (current == null) {
            map.viewAnnotationManager.addViewAnnotation(view, options)
            marker = view
        } else {
            map.viewAnnotationManager.updateViewAnnotation(view, options)
        }
    }
}

private class MapAppearance {
    private var appliedStyle: Style? = null
    private var appliedDark: Boolean? = null
    private var appliedThreeDimensional: Boolean? = null

    fun apply(style: Style, settings: MapSettings) {
        if (style !== appliedStyle) {
            appliedStyle = style
            appliedDark = null
            appliedThreeDimensional = null
        }
        if (appliedThreeDimensional != settings.isThreeDimensional) {
            style.setStyleImportConfigProperty("basemap", "show3dObjects", Value.valueOf(settings.isThreeDimensional))
            appliedThreeDimensional = settings.isThreeDimensional
        }
        if (appliedDark == settings.dark) return

        style.setStyleImportConfigProperty("basemap", "lightPreset", Value.valueOf(settings.lightPreset))
        for (layer in settings.labelLayers) {
            style.setStyleLayerProperty(layer, "text-color", Value.valueOf(settings.textColor(layer)))
            style.setStyleLayerProperty(layer, "text-halo-color", Value.valueOf(settings.textHaloColor))
        }
        appliedDark = settings.dark
    }
}

private fun Context.label(text: String, size: Float, weight: Int) = TextView(this).apply {
    this.text = text
    typeface = Typeface.create(resources.getFont(R.font.manrope), weight, false)
    fontVariationSettings = "'wght' $weight"
    textSize = size
    gravity = Gravity.CENTER
    includeFontPadding = false
    setTextColor(Color.WHITE)
}

private fun Context.shape(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = px(radius).toFloat()
    stroke?.let { setStroke(px(2), it) }
}

private fun Context.px(dp: Int) = (dp * resources.displayMetrics.density).roundToInt()
