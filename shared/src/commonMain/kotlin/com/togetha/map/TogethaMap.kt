package com.togetha.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

data class PartnerPosition(val latitude: Double, val longitude: Double, val accuracy: Double)

data class MapIdentity(val name: String?, val photo: String?)

@OptIn(ExperimentalEncodingApi::class)
internal fun decodeMapPhoto(photo: String?) =
    photo?.let { runCatching { Base64.decode(it).decodeToImageBitmap() }.getOrNull() }

class MapSettings internal constructor(
    val dark: Boolean,
    val partnerPosition: PartnerPosition?,
    val ownIdentity: MapIdentity,
    val partnerIdentity: MapIdentity?,
    val centerRequest: Int,
    val centerOnOwn: Boolean,
    val isVisible: Boolean,
    val isThreeDimensional: Boolean,
    val route: MapRoute?,
    val routeActive: Boolean,
    val demo: Boolean,
    val reportOwnLocation: (MapCoordinate?) -> Unit,
) {
    val centerLatitude = 55.7558
    val centerLongitude = 37.6173
    val pitch = if (isThreeDimensional) 48.0 else 0.0
    val focusZoom = if (isThreeDimensional) 16.0 else 15.0
    val zoom = if (isThreeDimensional) focusZoom else 11.0
    val lightPreset = if (dark) "night" else "day"
    val labelLayers = listOf("places", "cities", "road-names", "house-numbers")
    private val labelColor = if (dark) "#d6e2fc" else "#354c76"
    val textHaloColor = if (dark) "#182435" else "#ffffff"

    fun textColor(layer: String) = if (!dark && layer == "house-numbers") "#41577b" else labelColor
}

@OptIn(ExperimentalTime::class)
@Composable
fun TogethaMap(services: AppServices) {
    val sessionServices = remember(services) { services.withDemoAccess() }
    TogethaMapContent(sessionServices)
}

@OptIn(ExperimentalTime::class)
@Composable
private fun TogethaMapContent(services: AppServices) {
    val dark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(services.loadToken()) }
    var paired by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf<PartnerPosition?>(null) }
    var positionAgeSeconds by remember { mutableStateOf<Long?>(null) }
    var partnerCheckFailed by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }

    var profile by remember(token) { mutableStateOf<AccountProfile?>(null) }
    var profileError by remember(token) { mutableStateOf<String?>(null) }
    var profileRequest by remember(token) { mutableStateOf(0) }

    fun endSession() {
        if (token != DEMO_SESSION) {
            services.stopTracking()
            services.saveToken(null)
        }
        token = null
        paired = false
        position = null
    }

    fun signOut() {
        val session = token ?: return
        endSession()
        scope.launch {
            try {
                services.call("POST", "/auth/logout", session)
            } catch (_: AppFailure) {
                // Local logout succeeds even when the server is unreachable.
            }
        }
    }

    LaunchedEffect(token, profileRequest) {
        val session = token ?: return@LaunchedEffect
        profileError = null
        try {
            profile = services.call("GET", "/me", session).toAccountProfile()
        } catch (error: AppFailure) {
            if (error.unauthorized) endSession()
            else profileError = error.label.lowercase()
        }
    }

    var registrationSex by remember(token) { mutableStateOf<Sex?>(null) }
    val currentProfile = profile
    val registrationComplete = currentProfile?.registrationRequired == false
    var ownPhoto by remember(token) { mutableStateOf<String?>(null) }
    var partnerIdentity by remember(token, paired, refresh) { mutableStateOf<MapIdentity?>(null) }

    LaunchedEffect(token, registrationComplete) {
        if (!registrationComplete) return@LaunchedEffect
        val session = token ?: return@LaunchedEffect
        while (true) {
            if (services.isForeground()) {
                try {
                    ownPhoto = services.call("GET", "/me/photo", session)["photo"]?.jsonPrimitive?.contentOrNull
                } catch (error: AppFailure) {
                    if (error.unauthorized) {
                        endSession()
                        return@LaunchedEffect
                    }
                }
            }
            delay(if (services.isForeground()) 30_000 else 1_000)
        }
    }

    LaunchedEffect(token, paired, refresh, registrationComplete) {
        if (!registrationComplete || !paired) return@LaunchedEffect
        val session = token ?: return@LaunchedEffect
        while (true) {
            if (services.isForeground()) {
                try {
                    val response = services.call("GET", "/partner/profile", session)
                    partnerIdentity = MapIdentity(
                        response["name"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(),
                        response["photo"]?.jsonPrimitive?.contentOrNull,
                    )
                } catch (error: AppFailure) {
                    if (error.unauthorized) {
                        endSession()
                        return@LaunchedEffect
                    }
                }
            }
            delay(if (services.isForeground()) 30_000 else 1_000)
        }
    }

    LaunchedEffect(token, refresh, registrationComplete) {
        if (!registrationComplete) return@LaunchedEffect
        val session = token ?: return@LaunchedEffect
        var positionUpdatedAt: Long? = null
        while (true) {
            if (services.isForeground()) {
                try {
                    val response = services.call("GET", "/partner", session)
                    partnerCheckFailed = false
                    paired = response["paired"]?.jsonPrimitive?.booleanOrNull == true
                    val location = response["location"] as? JsonObject
                    positionUpdatedAt = location?.get("updated_at")?.jsonPrimitive?.longOrNull
                    position = location?.let { point ->
                        val latitude = point["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@let null
                        val longitude = point["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@let null
                        val accuracy = point["accuracy"]?.jsonPrimitive?.doubleOrNull ?: return@let null
                        PartnerPosition(latitude, longitude, accuracy)
                    }
                } catch (error: AppFailure) {
                    if (error.unauthorized) {
                        endSession()
                        return@LaunchedEffect
                    }
                    partnerCheckFailed = true
                    val updatedAt = positionUpdatedAt
                    if (updatedAt == null || Clock.System.now().epochSeconds - updatedAt >= 5 * 60) {
                        position = null
                    }
                }
                positionAgeSeconds = positionUpdatedAt?.takeIf { position != null }
                    ?.let { (Clock.System.now().epochSeconds - it).coerceAtLeast(0) }
            }
            delay(when {
                !services.isForeground() -> 1_000
                paired -> 2_000
                else -> 5_000
            })
        }
    }

    TogethaTheme(dark = dark, accent = (currentProfile?.sex ?: registrationSex)?.accent) {
        val updates = rememberAppUpdates(services)
        val currentToken = token
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            if (currentToken == null) {
                LoginScreen(
                    services = services,
                    onAuthenticated = { newToken ->
                        token = newToken
                        paired = false
                        partnerCheckFailed = false
                        position = null
                        refresh++
                    },
                )
            } else if (currentProfile == null) {
                AccountLoadingScreen(profileError, onRetry = { profileRequest++ })
            } else if (currentProfile.registrationRequired) {
                RegistrationScreen(
                    services = services,
                    token = currentToken,
                    sex = registrationSex,
                    onSexSelected = { registrationSex = it },
                    onCompleted = { profile = it },
                    onUnauthorized = ::endSession,
                )
            } else {
                var tab by rememberSaveable { mutableStateOf(AppTab.Map) }
                val showingMap = tab == AppTab.Map
                var center by remember { mutableStateOf(0) }
                var centerOnOwn by remember { mutableStateOf(false) }
                var ownLocationError by remember { mutableStateOf<String?>(null) }
                fun showPartner() {
                    centerOnOwn = false
                    center++
                }
                var threeDimensional by rememberSaveable { mutableStateOf(true) }
                var ownMapPosition by remember { mutableStateOf<MapCoordinate?>(null) }
                val reportOwnLocation: (MapCoordinate?) -> Unit = remember {
                    { coordinate -> ownMapPosition = coordinate }
                }
                val demo = currentToken == DEMO_SESSION
                var routes by remember { mutableStateOf(emptyList<MapRoute>()) }
                var selectedRoute by remember { mutableStateOf(0) }
                var routeActive by remember { mutableStateOf(false) }
                val route = routes.getOrNull(selectedRoute)
                var routeRequest by remember { mutableStateOf<PartnerPosition?>(null) }
                var routeError by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(position != null, paired) {
                    if (!paired || (position == null && !routeActive)) {
                        routeRequest = null
                        routes = emptyList()
                        routeActive = false
                        routeError = null
                    }
                }
                LaunchedEffect(routeRequest) {
                    val destination = routeRequest ?: return@LaunchedEffect
                    try {
                        val availableRoutes = services.buildDrivingRoutes(
                            origin = { ownMapPosition },
                            destination = destination,
                            demo = demo,
                        )
                        selectedRoute = 0
                        routeActive = false
                        routes = availableRoutes
                    } catch (error: AppFailure) {
                        routeError = error.label.lowercase().replace("—", ",")
                    }
                    routeRequest = null
                }
                val density = LocalDensity.current
                var detailsExpanded by remember(maxWidth, maxHeight, density) { mutableStateOf(false) }
                var showTracking by remember { mutableStateOf(false) }
                var compactFooterHeight by remember(maxWidth, maxHeight, density) { mutableStateOf(0) }
                var footerHeight by remember(maxWidth, maxHeight, density) { mutableStateOf(0) }
                val panelMaxHeight = maxHeight * 0.49f
                val mapBottom = with(density) { compactFooterHeight.toDp() }
                val controlsBottom = with(density) { footerHeight.toDp() }
                val ownIdentity = MapIdentity(currentProfile.name?.trim()?.lowercase(), ownPhoto)
                val settings = remember(
                    dark, position, ownIdentity, partnerIdentity, center, centerOnOwn, showingMap, threeDimensional, route, routeActive, demo,
                ) {
                    MapSettings(
                        dark, position, ownIdentity, partnerIdentity, center, centerOnOwn, showingMap,
                        threeDimensional, route, routeActive, demo, reportOwnLocation,
                    )
                }
                val mapFrame = MaterialTheme.shapes.extraLarge
                val mapShape = remember(mapFrame) {
                    mapFrame.copy(topStart = CornerSize(0.dp), topEnd = CornerSize(0.dp))
                }
                PlatformMap(
                    settings,
                    Modifier.fillMaxSize().padding(bottom = mapBottom)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .clip(mapShape),
                )
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val exit = if (initialState == AppTab.Map || targetState == AppTab.Map) {
                            fadeOut(tween(180))
                        } else {
                            ExitTransition.KeepUntilTransitionsFinished
                        }
                        fadeIn(tween(220)) togetherWith exit
                    },
                    label = "tab screen",
                ) { screen ->
                    if (screen == AppTab.Map) {
                        Box(Modifier.fillMaxSize())
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            if (screen == AppTab.Profile) {
                                Box(Modifier.fillMaxSize()) {
                                    val colors = MaterialTheme.colorScheme
                                    CrtWarpBackground(
                                        modifier = Modifier.matchParentSize().alpha(0.22f),
                                        color = colors.secondary,
                                        backgroundColor = colors.background,
                                        lightMode = !dark,
                                        curvature = 0.25f,
                                        persistence = 0.4f,
                                        changeOnClick = false,
                                    )
                                    ProfileScreen(
                                        services = services,
                                        token = currentToken,
                                        profile = currentProfile,
                                        paired = paired,
                                        partnerPosition = position,
                                        partnerIdentity = partnerIdentity,
                                        updates = updates,
                                        positionAgeSeconds = positionAgeSeconds,
                                        partnerCheckFailed = partnerCheckFailed,
                                        onShowPartner = {
                                            showPartner()
                                            tab = AppTab.Map
                                        },
                                        modifier = Modifier.safeDrawingPadding().imePadding()
                                            .padding(bottom = TabBarHeight + 16.dp),
                                        onUnauthorized = ::endSession,
                                        onSignOut = ::signOut,
                                        changePairing = {
                                            paired = it
                                            partnerCheckFailed = false
                                            if (!it) position = null
                                            refresh++
                                        },
                                    )
                                }
                            } else Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                                Text(
                                    text = screen.label,
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                Text(
                                    text = "экран в разработке",
                                    modifier = Modifier.padding(top = 8.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (showingMap) {
                    MapControls(
                        threeDimensional = threeDimensional,
                        error = ownLocationError,
                        locateEnabled = routeRequest == null && !routeActive,
                        onToggleThreeDimensional = { threeDimensional = !threeDimensional },
                        onLocate = {
                            ownLocationError = null
                            services.requestMapLocationPermission { error ->
                                ownLocationError = error?.lowercase()?.replace("—", ",")
                                if (error == null) {
                                    centerOnOwn = true
                                    center++
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = controlsBottom + 8.dp)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp),
                    )
                    if (showTracking) {
                        AccountPanel(
                            services = services,
                            token = currentToken,
                            paired = paired,
                            onClose = { showTracking = false },
                            onSignOut = ::signOut,
                            onOpenProfile = {
                                showTracking = false
                                tab = AppTab.Profile
                            },
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged {
                            // Reserve space for the compact footer. Expanded details overlay the map.
                            if (showingMap) {
                                footerHeight = it.height
                                if (!detailsExpanded && route == null) compactFooterHeight = it.height
                            }
                        }
                        .imePadding()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedVisibility(
                        visible = showingMap,
                        enter = fadeIn(tween(220)),
                        exit = fadeOut(tween(140)),
                    ) {
                        val panel = Modifier.padding(bottom = 8.dp).heightIn(max = panelMaxHeight)
                        if (route != null) {
                            RoutePanel(
                                routes = routes,
                                selectedIndex = selectedRoute,
                                active = routeActive,
                                onSelect = { selectedRoute = it },
                                onStart = { routeActive = true },
                                onBack = {
                                    routeActive = false
                                    routes = emptyList()
                                },
                                modifier = panel,
                            )
                        } else {
                            MapLocationPanel(
                                position = position,
                                positionAgeSeconds = positionAgeSeconds,
                                paired = paired,
                                failed = partnerCheckFailed,
                                expanded = detailsExpanded,
                                onToggleDetails = { detailsExpanded = !detailsExpanded },
                                onShowPartner = ::showPartner,
                                routePending = routeRequest != null,
                                routeError = routeError,
                                onRoute = {
                                    routeError = null
                                    ownLocationError = null
                                    routeRequest = position
                                },
                                onRetry = { refresh++ },
                                onOpenProfile = { tab = AppTab.Profile },
                                isDemo = demo,
                                onOpenTracking = { showTracking = true },
                                modifier = panel,
                            )
                        }
                    }
                    TgthrTabBar(selectedTab = tab, onSelect = { tab = it })
                }
            }
        }
    }
}

@Composable
internal expect fun PlatformMap(settings: MapSettings, modifier: Modifier)
