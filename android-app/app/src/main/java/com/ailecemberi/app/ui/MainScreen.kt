package com.ailecemberi.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.model.CloudFamilyGroup
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.MyDeviceState
import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.model.TransportMode
import com.ailecemberi.app.model.TrustedContact
import com.ailecemberi.app.protocol.BeaconCodec
import com.ailecemberi.app.sms.SmsLocationBridge
import com.ailecemberi.app.ui.theme.AmberAccent
import com.ailecemberi.app.ui.theme.BrandObsidian
import com.ailecemberi.app.ui.theme.BrandPrimary
import com.ailecemberi.app.ui.theme.BrandSoft
import com.ailecemberi.app.ui.theme.DangerRed
import com.ailecemberi.app.ui.theme.DangerSoft
import com.ailecemberi.app.ui.theme.GlassBorder
import com.ailecemberi.app.ui.theme.GlassDark
import com.ailecemberi.app.ui.theme.GlassWhite
import com.ailecemberi.app.ui.theme.HairlineDivider
import com.ailecemberi.app.ui.theme.LiveEmerald
import com.ailecemberi.app.ui.theme.PageBackground
import com.ailecemberi.app.ui.theme.RadarDeepBg
import com.ailecemberi.app.ui.theme.SurfaceMuted
import com.ailecemberi.app.ui.theme.SurfaceWhite
import com.ailecemberi.app.ui.theme.TextPrimary
import com.ailecemberi.app.ui.theme.TextSecondary
import com.ailecemberi.app.ui.theme.TextTertiary
import com.ailecemberi.app.update.AppUpdateManager
import com.ailecemberi.app.update.AppUpdateState
import com.ailecemberi.app.update.UpdateStatus
import java.util.Locale

@Composable
fun MainScreen(
    hasCorePermissions: Boolean,
    isCloudBusy: Boolean,
    onRequestCorePermissions: () -> Unit,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onCreateFamily: (name: String) -> Unit,
    onJoinFamily: (code: String) -> Unit,
    onLeaveFamily: () -> Unit,
    onSaveDisplayName: (name: String, meshCode: String) -> Unit,
    onLocateMember: (FamilyPeer) -> Unit,
    onRefreshAll: () -> Unit,
    onToggleAutoSharing: () -> Unit,
    onToggleAutoFallback: () -> Unit,
    onToggleBackgroundListener: () -> Unit,
    onToggleManualMesh: () -> Unit,
    onRefreshGps: () -> Unit,
    onScanQrCode: () -> Unit,
    onTriggerSos: (note: String, openSms: Boolean) -> Unit,
    onClearSos: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadInstallUpdate: () -> Unit
) {
    val myState by AppStateRepository.myState.collectAsStateWithLifecycle()
    val cloudFamily by AppStateRepository.cloudFamily.collectAsStateWithLifecycle()
    val cloudSosAlerts by AppStateRepository.cloudSosAlerts.collectAsStateWithLifecycle()
    val peers by AppStateRepository.peers.collectAsStateWithLifecycle()
    val contacts by AppStateRepository.contacts.collectAsStateWithLifecycle()
    val logs by AppStateRepository.logs.collectAsStateWithLifecycle()
    val updateState by AppUpdateManager.state.collectAsStateWithLifecycle()

    var selectedPeerId by remember { mutableStateOf<String?>(null) }
    var focusTarget by remember { mutableStateOf<Triple<Double, Double, Long>?>(null) }
    var listExpanded by remember { mutableStateOf(false) }

    var showMemberDetailSheet by remember { mutableStateOf(false) }
    var showRadarOverlay by remember { mutableStateOf(false) }
    var showNetworkSheet by remember { mutableStateOf(false) }
    var settingsSheetPage by remember { mutableStateOf<ControlSheetPage?>(null) }
    var showSosDialog by remember { mutableStateOf(false) }
    var showFamilyDialog by remember { mutableStateOf<String?>(null) }

    val selectedPeer = remember(peers, selectedPeerId) {
        peers.firstOrNull { it.id == selectedPeerId }
    }
    val activeSosPeers = remember(peers) { peers.filter { it.sosActive } }

    val hasPendingUpdate = updateState.availableRelease != null &&
        (updateState.status == UpdateStatus.AVAILABLE ||
            updateState.status == UpdateStatus.DOWNLOADING ||
            updateState.status == UpdateStatus.READY_TO_INSTALL ||
            updateState.status == UpdateStatus.NEEDS_INSTALL_PERMISSION)
    val showUpdatePill = hasPendingUpdate &&
        (updateState.dismissedBannerVersion != updateState.availableRelease?.versionCode ||
            updateState.status == UpdateStatus.DOWNLOADING)

    fun focusAndLocate(peer: FamilyPeer) {
        selectedPeerId = peer.id
        listExpanded = false
        if (peer.hasLocation) {
            focusTarget = Triple(peer.lat, peer.lng, System.currentTimeMillis())
        }
        onLocateMember(peer)
    }

    // Crisp One UI / Samsung Find floating card heights
    val targetCardHeight = when {
        selectedPeer != null -> 196.dp
        listExpanded -> 430.dp
        peers.isEmpty() -> 212.dp
        else -> 262.dp
    }
    val animatedCardHeight by animateDpAsState(
        targetValue = targetCardHeight,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "cardHeight"
    )
    val density = LocalDensity.current
    val mapBiasPx = with(density) { (animatedCardHeight * 0.44f).toPx() }

    Box(modifier = Modifier.fillMaxSize().background(PageBackground)) {
        // LAYER 1: Full-Bleed High-Speed Interactive Map
        NativeInteractiveMap(
            myState = myState,
            peers = peers,
            selectedPeerId = selectedPeerId,
            focusTarget = focusTarget,
            onSelectPeer = { id ->
                if (id != null) {
                    peers.firstOrNull { it.id == id }?.let { focusAndLocate(it) }
                }
            },
            onRequestGps = onRefreshGps,
            controlsBottomPadding = animatedCardHeight + 34.dp,
            mapVerticalBiasOffsetPx = mapBiasPx,
            modifier = Modifier.fillMaxSize()
        )

        // LAYER 2: Minimal Samsung Find Top Floating Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Simple Family Pill (tap only if user wants to see device/network status)
                val liveColor = when (myState.activeTransportMode) {
                    TransportMode.WIFI_PRIORITY, TransportMode.INTERNET_PRIORITY -> LiveEmerald
                    else -> AmberAccent
                }
                Surface(
                    onClick = { showNetworkSheet = true },
                    color = GlassWhite,
                    border = BorderStroke(1.dp, GlassBorder),
                    shape = CircleShape,
                    shadowElevation = 5.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(liveColor)
                        )
                        Text(
                            text = cloudFamily?.name?.takeIf { it.isNotBlank() } ?: "ئائىلە چەمبىرى",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right Actions: Subtle SOS + Clean Menu Circle
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (myState.sosActive) {
                        Surface(
                            onClick = onClearSos,
                            color = DangerRed,
                            shape = CircleShape,
                            shadowElevation = 5.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Text("مەن ئامان", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Surface(
                            onClick = { showSosDialog = true },
                            shape = CircleShape,
                            color = GlassWhite,
                            border = BorderStroke(1.dp, GlassBorder),
                            shadowElevation = 5.dp,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Shield, contentDescription = "SOS", tint = DangerRed, modifier = Modifier.size(19.dp))
                            }
                        }
                    }

                    Box {
                        Surface(
                            onClick = { settingsSheetPage = ControlSheetPage.MENU },
                            shape = CircleShape,
                            color = GlassWhite,
                            border = BorderStroke(1.dp, GlassBorder),
                            shadowElevation = 5.dp,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.MoreHoriz, contentDescription = "تەڭشەكلەر", tint = BrandObsidian, modifier = Modifier.size(21.dp))
                            }
                        }
                        if (hasPendingUpdate) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .padding(1.5.dp)
                                    .clip(CircleShape)
                                    .background(BrandPrimary)
                            )
                        }
                    }
                }
            }

            // Conditional Active SOS Alert Banner
            AnimatedVisibility(visible = activeSosPeers.isNotEmpty()) {
                val sosPeer = activeSosPeers.firstOrNull()
                if (sosPeer != null) {
                    Surface(
                        onClick = { focusAndLocate(sosPeer) },
                        color = DangerRed,
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "جىددىي SOS: ${activeSosPeers.joinToString("، ") { it.displayName }}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("كۆرۈش", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Conditional Sleek OTA Auto-Update Pill
            AnimatedVisibility(visible = showUpdatePill) {
                FloatingUpdatePill(
                    updateState = updateState,
                    onUpdateNow = onDownloadInstallUpdate,
                    onDismiss = { AppUpdateManager.dismissBanner() }
                )
            }

            // Conditional Permission Pill (disappears once granted)
            AnimatedVisibility(visible = !hasCorePermissions) {
                Surface(
                    onClick = onRequestCorePermissions,
                    color = GlassDark,
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = 5.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "ئورۇن ۋە ئىزدەش رۇخسىتى بېرىڭ",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text("ئېچىش", color = LiveEmerald, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // LAYER 3: Samsung Find Hub Signature Floating Bottom Card!
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Surface(
                color = SurfaceWhite,
                shadowElevation = 14.dp,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(animatedCardHeight)
            ) {
                AnimatedContent(
                    targetState = selectedPeer,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "findCardContent",
                    modifier = Modifier.fillMaxSize()
                ) { currentPeer ->
                    if (currentPeer != null) {
                        SamsungFindMemberCard(
                            peer = currentPeer,
                            myState = myState,
                            onBackToList = {
                                selectedPeerId = null
                                AppStateRepository.setLocatingState(null, "")
                            },
                            onRefreshMember = { onLocateMember(currentPeer) },
                            onOpenDetails = { showMemberDetailSheet = true }
                        )
                    } else {
                        SamsungFindFamilyListCard(
                            myState = myState,
                            peers = peers,
                            isExpanded = listExpanded,
                            onSetExpanded = { listExpanded = it },
                            onRefreshAll = onRefreshAll,
                            onTapMember = { focusAndLocate(it) },
                            onSignInGoogle = onSignInGoogle,
                            onOpenCreateGroup = { showFamilyDialog = "create" },
                            onOpenJoinGroup = { showFamilyDialog = "join" }
                        )
                    }
                }
            }
        }

        // LAYER 4: Full-Screen Precision Compass Radar Overlay (only opens when user taps Radar inside Details/Tools)
        AnimatedVisibility(
            visible = showRadarOverlay,
            enter = fadeIn() + slideInVertically { it / 8 },
            exit = fadeOut() + slideOutVertically { it / 8 }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RadarDeepBg)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        onClick = { showRadarOverlay = false },
                        color = Color(0x20FFFFFF),
                        shape = CircleShape
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text("خەرىتىگە قايتىش", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OfflineRadarPanel(
                        myState = myState,
                        peers = peers,
                        selectedPeerId = selectedPeerId,
                        onSelectPeer = { id -> selectedPeerId = id }
                    )
                }
            }
        }
    }

    // Optional Member Details Modal Sheet (opens ONLY when user taps "تەپسىلات" on a selected member!)
    if (showMemberDetailSheet && selectedPeer != null) {
        MemberDetailsModalSheet(
            peer = selectedPeer,
            myState = myState,
            contacts = contacts,
            onDismiss = { showMemberDetailSheet = false },
            onOpenRadar = {
                showMemberDetailSheet = false
                showRadarOverlay = true
            },
            onRemovePeer = if (selectedPeer.source != PeerSource.CLOUD && selectedPeer.source != PeerSource.CACHED_CLOUD) {
                {
                    showMemberDetailSheet = false
                    selectedPeerId = null
                    AppStateRepository.removePeer(selectedPeer.id)
                }
            } else null
        )
    }

    // Optional Network & Device Details Modal Sheet (opens ONLY when tapping the top family pill)
    if (showNetworkSheet) {
        NetworkStatusDetailSheet(
            myState = myState,
            logs = logs.map { it.text to it.isAlert },
            hasCorePermissions = hasCorePermissions,
            onDismiss = { showNetworkSheet = false },
            onRefreshAll = onRefreshAll,
            onToggleManualMesh = onToggleManualMesh,
            onRequestCorePermissions = onRequestCorePermissions
        )
    }

    // Clean Control Center & Settings Sheet
    if (settingsSheetPage != null) {
        ControlCenterSheet(
            initialPage = settingsSheetPage!!,
            myState = myState,
            cloudFamily = cloudFamily,
            cloudSosAlerts = cloudSosAlerts,
            contacts = contacts,
            updateState = updateState,
            isCloudBusy = isCloudBusy,
            onDismiss = { settingsSheetPage = null },
            onSignInGoogle = onSignInGoogle,
            onSignOutGoogle = onSignOutGoogle,
            onOpenCreateGroup = { showFamilyDialog = "create" },
            onOpenJoinGroup = { showFamilyDialog = "join" },
            onLeaveFamily = onLeaveFamily,
            onToggleAutoSharing = onToggleAutoSharing,
            onToggleAutoFallback = onToggleAutoFallback,
            onToggleBackgroundListener = onToggleBackgroundListener,
            onSaveDisplayName = onSaveDisplayName,
            onOpenRadar = { showRadarOverlay = true },
            onRefreshGps = onRefreshGps,
            onScanQrCode = onScanQrCode,
            onPeerImported = { peer -> focusAndLocate(peer) },
            onCheckUpdates = onCheckUpdates,
            onDownloadInstallUpdate = onDownloadInstallUpdate
        )
    }

    if (showSosDialog) {
        SosConfirmDialog(
            contactsCount = contacts.size,
            onDismiss = { showSosDialog = false },
            onConfirm = { note, openSms ->
                showSosDialog = false
                onTriggerSos(note, openSms)
            }
        )
    }

    if (showFamilyDialog != null) {
        FamilyGroupDialog(
            initialMode = showFamilyDialog!!,
            isBusy = isCloudBusy,
            onDismiss = { showFamilyDialog = null },
            onCreate = { name ->
                showFamilyDialog = null
                onCreateFamily(name)
            },
            onJoin = { code ->
                showFamilyDialog = null
                onJoinFamily(code)
            }
        )
    }
}

/**
 * Samsung Find Hub Style Family List Card:
 * Ultra-clean, result-oriented rows (Avatar + Name + Time/Distance ONLY).
 */
@Composable
private fun SamsungFindFamilyListCard(
    myState: MyDeviceState,
    peers: List<FamilyPeer>,
    isExpanded: Boolean,
    onSetExpanded: (Boolean) -> Unit,
    onRefreshAll: () -> Unit,
    onTapMember: (FamilyPeer) -> Unit,
    onSignInGoogle: () -> Unit,
    onOpenCreateGroup: () -> Unit,
    onOpenJoinGroup: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Tactile Drag Handle
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, dragAmount ->
                        if (dragAmount < -12f) onSetExpanded(true)
                        else if (dragAmount > 12f) onSetExpanded(false)
                    }
                }
                .clickable { onSetExpanded(!isExpanded) }
                .padding(top = 10.dp, bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD1D5DB))
            )
        }

        // Clean Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ئائىلە",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                if (peers.isNotEmpty()) {
                    Text(
                        text = "${peers.size}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextTertiary
                    )
                }
            }

            IconButton(onClick = onRefreshAll, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "يېڭىلاش", tint = TextSecondary, modifier = Modifier.size(20.dp))
            }
        }

        if (peers.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (myState.uid == null) "داۋاملاشتۇرۇش ئۈچۈن كىرىڭ" else "ئائىلە گۇرۇپپىسى قۇرۇڭ ياكى قوشۇلۇڭ",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
                if (myState.uid == null) {
                    Button(
                        onClick = onSignInGoogle,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Text("Google بىلەن كىرىش", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onOpenCreateGroup,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("گۇرۇپپا قۇرۇش", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        FilledTonalButton(
                            onClick = onOpenJoinGroup,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("قوشۇلۇش", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(peers, key = { _, p -> p.id }) { index, peer ->
                    val isSelf = myState.uid != null && peer.id == myState.uid
                    ResultOnlyMemberRow(
                        peer = peer,
                        isSelf = isSelf,
                        myLat = myState.lat,
                        myLng = myState.lng,
                        onClick = { onTapMember(peer) }
                    )
                    if (index < peers.lastIndex) {
                        HorizontalDivider(
                            color = HairlineDivider,
                            modifier = Modifier.padding(start = 70.dp, end = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultOnlyMemberRow(
    peer: FamilyPeer,
    isSelf: Boolean,
    myLat: Double?,
    myLng: Double?,
    onClick: () -> Unit
) {
    val distText = if (!isSelf && peer.hasLocation && myLat != null && myLng != null) {
        BeaconCodec.formatDistanceUg(BeaconCodec.haversineDistanceMeters(myLat, myLng, peer.lat, peer.lng))
    } else null

    val avatarColor = if (peer.sosActive) DangerRed else runCatching {
        Color(android.graphics.Color.parseColor(peer.avatarColorHex))
    }.getOrDefault(BrandPrimary)

    val dotColor = when {
        peer.sosActive -> DangerRed
        !peer.hasLocation -> TextTertiary
        peer.isLiveOnline || isSelf || peer.source == PeerSource.NEARBY_MESH -> LiveEmerald
        else -> AmberAccent
    }

    val resultSubtitle = when {
        peer.sosActive -> "جىددىي SOS!"
        !peer.hasLocation -> "ئورۇن تېخى يوق"
        else -> buildList {
            if (peer.updatedAtMs > 0L) add(BeaconCodec.formatRelativeTimeUg(peer.updatedAtMs))
            if (distText != null) add(distText)
        }.joinToString(" · ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (peer.sosActive) DangerSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Box(modifier = Modifier.size(44.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(avatarColor, avatarColor.copy(alpha = 0.80f)))),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = BeaconCodec.getUyghurAvatarText(peer.displayName),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(SurfaceWhite)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (isSelf) "${peer.displayName} (سىز)" else peer.displayName,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = resultSubtitle,
                fontSize = 12.sp,
                color = if (peer.sosActive) DangerRed else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = TextTertiary,
            modifier = Modifier.size(19.dp)
        )
    }
}

/**
 * Samsung Find Hub Signature Selected Member Floating Card:
 * Clean header + strictly result-oriented subtitle + 3 balanced circular action buttons.
 */
@Composable
private fun SamsungFindMemberCard(
    peer: FamilyPeer,
    myState: MyDeviceState,
    onBackToList: () -> Unit,
    onRefreshMember: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val context = LocalContext.current
    val isSelf = myState.uid != null && peer.id == myState.uid
    val isUpdating = myState.locatingTargetId == peer.id && myState.locatingStatusUg.isNotBlank()
    val distText = if (!isSelf && peer.hasLocation && myState.lat != null && myState.lng != null) {
        BeaconCodec.formatDistanceUg(BeaconCodec.haversineDistanceMeters(myState.lat, myState.lng, peer.lat, peer.lng))
    } else null

    val avatarColor = if (peer.sosActive) DangerRed else runCatching {
        Color(android.graphics.Color.parseColor(peer.avatarColorHex))
    }.getOrDefault(BrandPrimary)

    val resultText = when {
        isUpdating -> "يېڭىلىنىۋاتىدۇ..."
        peer.sosActive -> "جىددىي SOS ئاكتىپ!"
        !peer.hasLocation -> "ئورۇن تېخى يوق"
        else -> buildList {
            if (peer.updatedAtMs > 0L) add(BeaconCodec.formatRelativeTimeUg(peer.updatedAtMs))
            if (distText != null) add(distText)
        }.joinToString(" · ")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Header: Back + Avatar + Name + Clean Result Line
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                onClick = onBackToList,
                shape = CircleShape,
                color = SurfaceMuted,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "قايتىش", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(avatarColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = BeaconCodec.getUyghurAvatarText(peer.displayName),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isSelf) "${peer.displayName} (سىز)" else peer.displayName,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isUpdating) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = BrandPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Text(
                        text = resultText,
                        fontSize = 13.sp,
                        color = when {
                            peer.sosActive -> DangerRed
                            isUpdating -> BrandPrimary
                            else -> TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Samsung Find Hub Iconic 3 Circular Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FindHubCircleAction(
                icon = Icons.Rounded.Refresh,
                label = "يېڭىلاش",
                highlighted = true,
                enabled = true,
                onClick = onRefreshMember
            )

            FindHubCircleAction(
                icon = Icons.Rounded.Directions,
                label = "يول",
                highlighted = false,
                enabled = peer.hasLocation,
                onClick = {
                    val geoUri = Uri.parse(
                        String.format(
                            Locale.US,
                            "geo:%f,%f?q=%f,%f(%s)",
                            peer.lat,
                            peer.lng,
                            peer.lat,
                            peer.lng,
                            Uri.encode(peer.displayName)
                        )
                    )
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, geoUri)) }
                }
            )

            FindHubCircleAction(
                icon = Icons.Rounded.Info,
                label = "تەپسىلات",
                highlighted = false,
                enabled = true,
                onClick = onOpenDetails
            )
        }
    }
}

@Composable
private fun FindHubCircleAction(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Surface(
            color = when {
                !enabled -> SurfaceMuted.copy(alpha = 0.6f)
                highlighted -> BrandSoft
                else -> SurfaceMuted
            },
            shape = CircleShape,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = when {
                        !enabled -> TextTertiary
                        highlighted -> BrandPrimary
                        else -> TextPrimary
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) TextPrimary else TextTertiary
        )
    }
}

/**
 * Dedicated optional Member Details Modal Sheet (Battery, Wi-Fi, Coordinates, Radar, SMS).
 * Stays completely hidden unless the user taps "تەپسىلات".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberDetailsModalSheet(
    peer: FamilyPeer,
    myState: MyDeviceState,
    contacts: List<TrustedContact>,
    onDismiss: () -> Unit,
    onOpenRadar: () -> Unit,
    onRemovePeer: (() -> Unit)?
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isSelf = myState.uid != null && peer.id == myState.uid

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PageBackground,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = peer.displayName,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            // Clean Info Card
            Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DetailLineRow(
                        label = "ئاخىرقى يېڭىلاش",
                        value = if (peer.hasLocation && peer.updatedAtMs > 0L) BeaconCodec.formatRelativeTimeUg(peer.updatedAtMs) else "نامەلۇم"
                    )
                    HorizontalDivider(color = HairlineDivider)
                    DetailLineRow(
                        label = "توك مىقدارى",
                        value = if (peer.batteryLevel >= 0) "%${peer.batteryLevel}${if (peer.isCharging) " ⚡" else ""}" else "نامەلۇم"
                    )
                    if (peer.networkName.isNotBlank()) {
                        HorizontalDivider(color = HairlineDivider)
                        DetailLineRow(label = "تور", value = peer.networkName)
                    }
                    if (peer.hasLocation) {
                        HorizontalDivider(color = HairlineDivider)
                        DetailLineRow(
                            label = "كوئوردىنات",
                            value = String.format(Locale.US, "%.5f, %.5f", peer.lat, peer.lng)
                        )
                    }
                }
            }

            // Optional Offline Tools Row
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onOpenRadar,
                    enabled = peer.hasLocation,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("رادار", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                if (!isSelf) {
                    FilledTonalButton(
                        onClick = { SmsLocationBridge.openSmsLocationRequest(context, peer.displayName, contacts) },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("SMS سوراش", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (onRemovePeer != null) {
                TextButton(
                    onClick = onRemovePeer,
                    colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تىزىملىكتىن ئۆچۈرۈش")
                }
            }
        }
    }
}

@Composable
private fun DetailLineRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, color = TextSecondary)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
    }
}

@Composable
private fun FloatingUpdatePill(
    updateState: AppUpdateState,
    onUpdateNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val release = updateState.availableRelease ?: return
    Surface(
        color = GlassDark,
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = LiveEmerald, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (updateState.status == UpdateStatus.DOWNLOADING) {
                            "يېڭىلىنىۋاتىدۇ · %${(updateState.downloadProgress * 100).toInt()}"
                        } else {
                            "يېڭى نەشرى تەييار (v${release.versionName})"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (updateState.status != UpdateStatus.DOWNLOADING) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            onClick = onUpdateNow,
                            color = BrandPrimary,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "يېڭىلاش",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "يوشۇرۇش", tint = Color(0x99FFFFFF), modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            if (updateState.status == UpdateStatus.DOWNLOADING) {
                LinearProgressIndicator(
                    progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                    color = LiveEmerald,
                    trackColor = Color(0x33FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

@Composable
private fun FamilyGroupDialog(
    initialMode: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onJoin: (String) -> Unit
) {
    var mode by remember { mutableStateOf(initialMode) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        shape = RoundedCornerShape(24.dp),
        title = { Text("ئائىلە گۇرۇپپىسى", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = mode == "create",
                        onClick = { mode = "create"; error = null },
                        label = { Text("يېڭى قۇرۇش") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = mode == "join",
                        onClick = { mode = "join"; error = null },
                        label = { Text("كود بىلەن قوشۇلۇش") },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (error != null) {
                    Text(error!!, color = DangerRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                if (mode == "create") {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(60); error = null },
                        label = { Text("گۇرۇپپا ئىسمى") },
                        placeholder = { Text("مەسىلەن: تۇرسۇن ئائىلىسى") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.uppercase().take(8); error = null },
                        label = { Text("8 خانىلىق تەكلىپ كودى") },
                        placeholder = { Text("K7M9P2X4") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) { Text("تاقاش") }
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                onClick = {
                    if (mode == "create") {
                        if (name.trim().length < 2) {
                            error = "گۇرۇپپا ئىسمى كەم دېگەندە 2 ھەرپ بولسۇن."
                        } else {
                            onCreate(name.trim())
                        }
                    } else {
                        val cleaned = code.trim().uppercase().replace(Regex("[^A-Z2-9]"), "")
                        if (cleaned.length != 8) {
                            error = "تەكلىپ كودى 8 خانىلىق بولۇشى كېرەك."
                        } else {
                            onJoin(cleaned)
                        }
                    }
                }
            ) {
                Text(if (mode == "create") "قۇرۇش" else "قوشۇلۇش")
            }
        }
    )
}

@Composable
private fun SosConfirmDialog(
    contactsCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (note: String, openSms: Boolean) -> Unit
) {
    var note by remember { mutableStateOf("") }
    var alsoSms by remember { mutableStateOf(contactsCount > 0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        shape = RoundedCornerShape(24.dp),
        title = { Text("جىددىي ياردەم (SOS)", color = DangerRed, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "ھازىرقى ئورنىڭىز بارلىق ئائىلە ئەزالىرىغا جىددىي سىگنال قىلىپ يوللىنىدۇ.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Surface(color = DangerSoft, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = "ھاياتىي خەۋپتە بىۋاسىتە 112 گە تېلېفون قىلىڭ.",
                        color = DangerRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    label = { Text("قىسقا ئەھۋال (ئىختىيارىي)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (contactsCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { alsoSms = !alsoSms }
                    ) {
                        Checkbox(checked = alsoSms, onCheckedChange = { alsoSms = it })
                        Text("ساقلانغان $contactsCount نومۇرغا SMS تەييارلاش", fontSize = 13.sp)
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ۋاز كېچىش") } },
        confirmButton = {
            Button(
                onClick = { onConfirm(note.trim(), alsoSms) },
                colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("سىگنال يوللاش")
            }
        }
    )
}
