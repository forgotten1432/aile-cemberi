package com.ailecemberi.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.hardware.BrandFindHelper
import com.ailecemberi.app.model.CloudFamilyGroup
import com.ailecemberi.app.model.CloudSosAlert
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.MyDeviceState
import com.ailecemberi.app.model.NetworkKind
import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.model.TransportMode
import com.ailecemberi.app.model.TrustedContact
import com.ailecemberi.app.protocol.BeaconCodec
import com.ailecemberi.app.protocol.QrCodeEncoder
import com.ailecemberi.app.sms.SmsLocationBridge
import com.ailecemberi.app.ui.theme.AmberAccent
import com.ailecemberi.app.ui.theme.AmberBg
import com.ailecemberi.app.ui.theme.AmberText
import com.ailecemberi.app.ui.theme.BrandObsidian
import com.ailecemberi.app.ui.theme.BrandPrimary
import com.ailecemberi.app.ui.theme.BrandSoft
import com.ailecemberi.app.ui.theme.DangerRed
import com.ailecemberi.app.ui.theme.DangerSoft
import com.ailecemberi.app.ui.theme.HairlineDivider
import com.ailecemberi.app.ui.theme.LiveEmerald
import com.ailecemberi.app.ui.theme.PageBackground
import com.ailecemberi.app.ui.theme.SurfaceMuted
import com.ailecemberi.app.ui.theme.SurfaceWhite
import com.ailecemberi.app.ui.theme.TextPrimary
import com.ailecemberi.app.ui.theme.TextSecondary
import com.ailecemberi.app.ui.theme.TextTertiary
import com.ailecemberi.app.update.AppUpdateState
import com.ailecemberi.app.update.UpdateStatus

enum class ControlSheetPage {
    MENU,
    GROUP,
    OFFLINE_TOOLS,
    SOS_HISTORY,
    PROFILE,
    UPDATES
}

/**
 * Calm, optional Status & Network Inspector Sheet.
 * Opens ONLY when the user taps the top floating family/status glass pill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkStatusDetailSheet(
    myState: MyDeviceState,
    logs: List<Pair<String, Boolean>>,
    hasCorePermissions: Boolean,
    onDismiss: () -> Unit,
    onRefreshAll: () -> Unit,
    onToggleManualMesh: () -> Unit,
    onRequestCorePermissions: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showLogs by remember { mutableStateOf(false) }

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تور ۋە ئۈسكۈنە ھالىتى",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                IconButton(onClick = onRefreshAll) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "يېڭىلاش", tint = BrandPrimary)
                }
            }

            // Priority Status Hero Card
            val (dotColor, titleText, subtitleText) = when (myState.activeTransportMode) {
                TransportMode.WIFI_PRIORITY -> Triple(
                    LiveEmerald,
                    "Wi-Fi ئالدىنلىقى ئاكتىپ",
                    "ئۇلانغان تور: ${myState.networkLabel} · ئائىلە ئورنى بىۋاسىتە يېڭىلىنىدۇ"
                )
                TransportMode.INTERNET_PRIORITY -> Triple(
                    LiveEmerald,
                    "كۆچمە تور ئالدىنلىقى ئاكتىپ",
                    "ئۇلانغان تور: ${myState.networkLabel} · جانلىق ئۇلىنىش ئوچۇق"
                )
                TransportMode.OFFLINE_MESH_AUTO -> Triple(
                    AmberAccent,
                    "تورسىز يېقىن تور ئاكتىپ",
                    "Bluetooth / Wi-Fi Direct ئارقىلىق ${myState.connectedEndpointsCount} ئۈسكۈنە ئۇلاندى"
                )
                TransportMode.OFFLINE_ALTERNATIVES -> Triple(
                    AmberAccent,
                    "تورسىز ھالەتتە",
                    "ساقلانغان خەرىتە، كومپاس رادارى، QR ۋە SMS تەييار"
                )
            }

            Surface(color = SurfaceWhite, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(titleText, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                            Text(subtitleText, fontSize = 12.sp, color = TextSecondary)
                        }
                    }

                    HorizontalDivider(color = HairlineDivider)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        InfoPillTile(
                            icon = when (myState.networkKind) {
                                NetworkKind.OFFLINE -> Icons.Rounded.WifiOff
                                NetworkKind.CELLULAR -> Icons.Rounded.SignalCellularAlt
                                else -> Icons.Rounded.Wifi
                            },
                            label = "تور",
                            value = myState.networkLabel,
                            modifier = Modifier.weight(1f)
                        )
                        InfoPillTile(
                            icon = if (myState.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            label = "توك مىقدارى",
                            value = if (myState.batteryLevel >= 0) "%${myState.batteryLevel}${if (myState.isCharging) " ⚡" else ""}" else "—",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Optional Manual Bluetooth Mesh Boost
            Surface(color = SurfaceWhite, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bluetooth يېقىن تورىنى قوشۇپ قوزغىتىش", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                        Text(
                            text = if (myState.meshRunning) {
                                "ئاكتىپ · ئۇلانغىنى: ${myState.connectedEndpointsCount}"
                            } else {
                                "تور ئۈزۈلسە ئۆزلۈكىدىن قوزغىلىدۇ"
                            },
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = myState.meshRunning,
                        onCheckedChange = {
                            if (!hasCorePermissions) onRequestCorePermissions() else onToggleManualMesh()
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = BrandPrimary)
                    )
                }
            }

            // Collapsible Activity Logs (hidden unless the user taps to inspect!)
            if (logs.isNotEmpty()) {
                Surface(color = SurfaceWhite, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLogs = !showLogs }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.BluetoothConnected, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                                Text("ئۇلىنىش خاتىرىسى (${logs.size})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                            }
                            Icon(
                                if (showLogs) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = TextSecondary
                            )
                        }
                        AnimatedVisibility(visible = showLogs) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HorizontalDivider(color = HairlineDivider)
                                Spacer(Modifier.height(2.dp))
                                logs.take(8).forEach { (txt, isAlert) ->
                                    Text(
                                        text = "• $txt",
                                        fontSize = 12.sp,
                                        color = if (isAlert) DangerRed else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean, iOS-inspired Control Center & Settings Sheet.
 * Replaces cluttered secondary tabs with calm, navigable grouped rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlCenterSheet(
    initialPage: ControlSheetPage,
    myState: MyDeviceState,
    cloudFamily: CloudFamilyGroup?,
    cloudSosAlerts: List<CloudSosAlert>,
    contacts: List<TrustedContact>,
    updateState: AppUpdateState,
    isCloudBusy: Boolean,
    onDismiss: () -> Unit,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onOpenCreateGroup: () -> Unit,
    onOpenJoinGroup: () -> Unit,
    onLeaveFamily: () -> Unit,
    onToggleAutoSharing: () -> Unit,
    onToggleAutoFallback: () -> Unit,
    onToggleBackgroundListener: () -> Unit,
    onSaveDisplayName: (name: String, meshCode: String) -> Unit,
    onOpenRadar: () -> Unit,
    onRefreshGps: () -> Unit,
    onScanQrCode: () -> Unit,
    onPeerImported: (FamilyPeer) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadInstallUpdate: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentPage by remember { mutableStateOf(initialPage) }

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            // Sheet Header with Back Button when on sub-page
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentPage != ControlSheetPage.MENU) {
                    Surface(
                        onClick = { currentPage = ControlSheetPage.MENU },
                        shape = CircleShape,
                        color = SurfaceWhite,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "قايتىش",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Text(
                    text = when (currentPage) {
                        ControlSheetPage.MENU -> "تەڭشەكلەر"
                        ControlSheetPage.GROUP -> "ئائىلە گۇرۇپپىسى"
                        ControlSheetPage.OFFLINE_TOOLS -> "تورسىز قوراللار"
                        ControlSheetPage.SOS_HISTORY -> "جىددىي خاتىرە (SOS)"
                        ControlSheetPage.PROFILE -> "پروفىل ۋە كود"
                        ControlSheetPage.UPDATES -> "ئەپ يېڭىلاش"
                    },
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            AnimatedContent(
                targetState = currentPage,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "settingsPage"
            ) { page ->
                when (page) {
                    ControlSheetPage.MENU -> SettingsMenuRoot(
                        myState = myState,
                        cloudFamily = cloudFamily,
                        sosCount = cloudSosAlerts.count { it.status == "active" },
                        updateState = updateState,
                        onNavigate = { currentPage = it },
                        onSignInGoogle = onSignInGoogle,
                        onSignOutGoogle = onSignOutGoogle,
                        onToggleAutoSharing = onToggleAutoSharing,
                        onToggleAutoFallback = onToggleAutoFallback,
                        onToggleBackgroundListener = onToggleBackgroundListener
                    )

                    ControlSheetPage.GROUP -> GroupSubPage(
                        cloudFamily = cloudFamily,
                        isCloudBusy = isCloudBusy,
                        onOpenCreateGroup = {
                            onDismiss()
                            onOpenCreateGroup()
                        },
                        onOpenJoinGroup = {
                            onDismiss()
                            onOpenJoinGroup()
                        },
                        onLeaveFamily = onLeaveFamily
                    )

                    ControlSheetPage.OFFLINE_TOOLS -> OfflineToolsSubPage(
                        myState = myState,
                        contacts = contacts,
                        onOpenRadar = {
                            onDismiss()
                            onOpenRadar()
                        },
                        onRefreshGps = onRefreshGps,
                        onScanQrCode = onScanQrCode,
                        onPeerImported = { peer ->
                            onDismiss()
                            onPeerImported(peer)
                        }
                    )

                    ControlSheetPage.SOS_HISTORY -> SosHistorySubPage(cloudSosAlerts)

                    ControlSheetPage.PROFILE -> ProfileSubPage(
                        myState = myState,
                        onSave = { name, code ->
                            onSaveDisplayName(name, code)
                            currentPage = ControlSheetPage.MENU
                        }
                    )

                    ControlSheetPage.UPDATES -> UpdatesSubPage(
                        updateState = updateState,
                        onCheckUpdates = onCheckUpdates,
                        onDownloadInstallUpdate = onDownloadInstallUpdate
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsMenuRoot(
    myState: MyDeviceState,
    cloudFamily: CloudFamilyGroup?,
    sosCount: Int,
    updateState: AppUpdateState,
    onNavigate: (ControlSheetPage) -> Unit,
    onSignInGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onToggleAutoSharing: () -> Unit,
    onToggleAutoFallback: () -> Unit,
    onToggleBackgroundListener: () -> Unit
) {
    val hasUpdate = updateState.status == UpdateStatus.AVAILABLE ||
        updateState.status == UpdateStatus.DOWNLOADING ||
        updateState.status == UpdateStatus.READY_TO_INSTALL ||
        updateState.status == UpdateStatus.NEEDS_INSTALL_PERMISSION

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Account Identity Card
        Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            if (myState.uid == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onSignInGoogle)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(BrandSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Person, contentDescription = null, tint = BrandPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Google بىلەن كىرىش", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                        Text("ئائىلە گۇرۇپپىسى ۋە جانلىق ئورۇن ئۈچۈن", fontSize = 12.sp, color = TextSecondary)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TextTertiary)
                }
            } else {
                val avatarBg = runCatching { Color(android.graphics.Color.parseColor(myState.avatarColorHex)) }
                    .getOrDefault(BrandPrimary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(avatarBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = BeaconCodec.getUyghurAvatarText(myState.displayName),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(myState.displayName, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                        if (!myState.email.isNullOrBlank()) {
                            Text(myState.email, fontSize = 12.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = onSignOutGoogle) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "چىقىش", tint = TextSecondary)
                    }
                }
            }
        }

        // Primary Navigation Group
        Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                SettingsNavRow(
                    icon = Icons.Rounded.Group,
                    iconTint = BrandPrimary,
                    title = "ئائىلە گۇرۇپپىسى",
                    subtitle = cloudFamily?.let { "${it.name} · ${it.memberIds.size} ئەزا" } ?: "گۇرۇپپا قۇرۇش ياكى قوشۇلۇش",
                    onClick = { onNavigate(ControlSheetPage.GROUP) }
                )
                HorizontalDivider(color = HairlineDivider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.Radio,
                    iconTint = AmberAccent,
                    title = "تورسىز قوراللار",
                    subtitle = "كومپاس رادارى، QR، SMS، تېلېفون ماركىسى",
                    onClick = { onNavigate(ControlSheetPage.OFFLINE_TOOLS) }
                )
                HorizontalDivider(color = HairlineDivider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.Shield,
                    iconTint = DangerRed,
                    title = "جىددىي خاتىرە (SOS)",
                    subtitle = if (sosCount > 0) "$sosCount ئاكتىپ جىددىي سىگنال" else "يېقىنقى ئۇقتۇرۇشلار",
                    onClick = { onNavigate(ControlSheetPage.SOS_HISTORY) }
                )
            }
        }

        // Automatic Behavior Toggles
        Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ئورۇن تەلىپىگە جاۋاب بېرىش", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                        Text("ئائىلە ئەزاسى ئىسمىڭىزنى باسقاندىلا بىر قېتىم GPS يوللايدۇ", fontSize = 11.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = myState.isCloudSharing,
                        onCheckedChange = { onToggleAutoSharing() },
                        colors = SwitchDefaults.colors(checkedTrackColor = BrandPrimary)
                    )
                }
                HorizontalDivider(color = HairlineDivider, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ئارقا سۇپىدا چاقىرىق تىڭشاش", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                        Text("ئادەتتە ئۆچۈك · ئاچسىڭىز ئەپ تاقاق ۋاقىتتىمۇ چاقىرىققا جاۋاب بېرىدۇ (GPS ئۆچۈك تۇرىدۇ)", fontSize = 11.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = myState.backgroundListenerEnabled,
                        onCheckedChange = { onToggleBackgroundListener() },
                        colors = SwitchDefaults.colors(checkedTrackColor = BrandPrimary)
                    )
                }
                HorizontalDivider(color = HairlineDivider, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تور يوق چاغدا يېقىن ئىزدەش", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                        Text("تورسىز ئەزانى باسقاندىلا 20 سېكۇنت Bluetooth بىلەن ئىزدەيدۇ", fontSize = 11.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = myState.autoFallbackEnabled,
                        onCheckedChange = { onToggleAutoFallback() },
                        colors = SwitchDefaults.colors(checkedTrackColor = BrandPrimary)
                    )
                }
                HorizontalDivider(color = HairlineDivider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.Person,
                    iconTint = TextSecondary,
                    title = "ئىسىم ۋە تورسىز كود",
                    subtitle = "${myState.displayName} · ${myState.familyCode}",
                    onClick = { onNavigate(ControlSheetPage.PROFILE) }
                )
            }
        }

        // Auto-Update Row
        Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            SettingsNavRow(
                icon = Icons.Rounded.SystemUpdate,
                iconTint = if (hasUpdate) LiveEmerald else BrandPrimary,
                title = "ئاپتوماتىك يېڭىلاش",
                subtitle = if (hasUpdate) {
                    "يېڭى نەشرى تەييار: v${updateState.availableRelease?.versionName ?: ""}"
                } else {
                    "ھازىرقى نەشرى: v${updateState.currentVersionName}"
                },
                trailingBadge = if (hasUpdate) "يېڭى" else null,
                onClick = { onNavigate(ControlSheetPage.UPDATES) }
            )
        }
    }
}

@Composable
private fun GroupSubPage(
    cloudFamily: CloudFamilyGroup?,
    isCloudBusy: Boolean,
    onOpenCreateGroup: () -> Unit,
    onOpenJoinGroup: () -> Unit,
    onLeaveFamily: () -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (cloudFamily != null) {
            Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(cloudFamily.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextPrimary)
                    Text(
                        text = "${cloudFamily.memberIds.size} نەپەر ئائىلە ئەزاسى بۇ چەمبەردە. يېڭى ئەزا قوشۇش ئۈچۈن كودنى يوللاڭ:",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Surface(color = BrandSoft, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cloudFamily.inviteCode,
                                color = BrandPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp,
                                letterSpacing = 3.sp
                            )
                            Row {
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("InviteCode", cloudFamily.inviteCode))
                                        Toast.makeText(context, "تەكلىپ كودى كۆچۈرۈلدى", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "كۆچۈرۈش", tint = BrandPrimary)
                                }
                                IconButton(
                                    onClick = {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(
                                                Intent.EXTRA_TEXT,
                                                "ئائىلە چەمبىرى «${cloudFamily.name}» گۇرۇپپىسىغا قوشۇلۇش كودىمىز: ${cloudFamily.inviteCode}"
                                            )
                                        }
                                        runCatching { context.startActivity(Intent.createChooser(share, "تەكلىپ كودىنى ھەمبەھىرلەش")) }
                                    }
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "ھەمبەھىرلەش", tint = BrandPrimary)
                                }
                            }
                        }
                    }
                }
            }

            TextButton(
                onClick = onLeaveFamily,
                enabled = !isCloudBusy,
                colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("گۇرۇپپىدىن چېكىنىش", fontWeight = FontWeight.SemiBold)
            }
        } else {
            Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("ئائىلە چەمبىرىڭىزنى باشلاڭ", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary)
                    Text(
                        text = "يېڭى گۇرۇپپا قۇرۇپ تەكلىپ كودىنى ھەمبەھىرلەڭ ياكى بار گۇرۇپپىغا قوشۇلۇڭ.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Button(
                        onClick = onOpenCreateGroup,
                        enabled = !isCloudBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("يېڭى گۇرۇپپا قۇرۇش", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onOpenJoinGroup,
                        enabled = !isCloudBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("تەكلىپ كودى بىلەن قوشۇلۇش", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineToolsSubPage(
    myState: MyDeviceState,
    contacts: List<TrustedContact>,
    onOpenRadar: () -> Unit,
    onRefreshGps: () -> Unit,
    onScanQrCode: () -> Unit,
    onPeerImported: (FamilyPeer) -> Unit
) {
    val context = LocalContext.current
    var expandedSection by remember { mutableStateOf<String?>(null) } // "qr" | "contacts" | "brand" | null
    var importCode by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }
    val brandInfo = remember { BrandFindHelper.detect() }

    val myPacket = remember(
        myState.lat, myState.lng, myState.displayName,
        myState.batteryLevel, myState.sosActive, myState.sosMessage
    ) {
        val lat = myState.lat
        val lng = myState.lng
        if (lat != null && lng != null) {
            BeaconCodec.encodeAc1(
                displayName = myState.displayName,
                lat = lat,
                lng = lng,
                batteryLevel = myState.batteryLevel,
                sosActive = myState.sosActive,
                sosMessage = myState.sosMessage
            )
        } else null
    }
    val qrBitmap = remember(expandedSection, myPacket) {
        if (expandedSection == "qr" && myPacket != null) QrCodeEncoder.renderBitmap(myPacket, 500) else null
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Direct Precision Radar Launch
        Surface(
            onClick = onOpenRadar,
            color = BrandObsidian,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(BrandPrimary.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, tint = LiveEmerald)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("تورسىز كومپاس رادارىنى ئېچىش", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("ئىنتېرنېتسىز يۆنىلىش ۋە ئارىلىق كۆرسىتىدۇ", color = Color(0xAAFFFFFF), fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Color(0x88FFFFFF))
            }
        }

        // Expandable Section 1: QR & Manual Code
        ExpandableToolCard(
            icon = Icons.Rounded.QrCode2,
            title = "QR كود ۋە قولدا ئورۇن قوشۇش",
            subtitle = "تورسىز كود كۆرسىتىش، سىكاننېرلاش ياكى چاپلاش",
            expanded = expandedSection == "qr",
            onToggle = { expandedSection = if (expandedSection == "qr") null else "qr" }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onScanQrCode,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("QR سىكاننېر", fontSize = 12.sp)
                    }
                    FilledTonalButton(
                        onClick = {
                            if (myPacket != null) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("AileCemberi", myPacket))
                                Toast.makeText(context, "ئورۇن كودى كۆچۈرۈلدى", Toast.LENGTH_SHORT).show()
                            } else {
                                onRefreshGps()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (myPacket != null) "كودۇمنى كۆچۈرۈش" else "GPS ئېلىش", fontSize = 12.sp)
                    }
                }

                if (qrBitmap != null) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR",
                            modifier = Modifier
                                .size(190.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                }

                OutlinedTextField(
                    value = importCode,
                    onValueChange = { importCode = it },
                    label = { Text("AC1|... ياكى كوئوردىنات چاپلاڭ") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (importCode.isNotBlank()) {
                    FilledTonalButton(
                        onClick = {
                            val peer = BeaconCodec.decodeAc1OrCoords(importCode, PeerSource.MANUAL)
                            if (peer != null) {
                                AppStateRepository.upsertPeer(peer)
                                importCode = ""
                                onPeerImported(peer)
                            } else {
                                Toast.makeText(context, "ئىناۋەتلىك كود كىرگۈزۈڭ", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("خەرىتىگە قوشۇش")
                    }
                }
            }
        }

        // Expandable Section 2: Trusted SMS Contacts
        ExpandableToolCard(
            icon = Icons.Rounded.Sms,
            title = "ئىشەنچلىك SMS نومۇرلىرى (${contacts.size})",
            subtitle = "تور يوق چاغدا بىر بېسىش بىلەن SMS يوللاش",
            expanded = expandedSection == "contacts",
            onToggle = { expandedSection = if (expandedSection == "contacts") null else "contacts" }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                contacts.forEach { c ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                            Text(c.phone, fontSize = 12.sp, color = TextSecondary)
                        }
                        Row {
                            IconButton(onClick = { SmsLocationBridge.openSmsComposer(context, c.phone) }) {
                                Icon(Icons.Rounded.Sms, contentDescription = "SMS", tint = BrandPrimary, modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { AppStateRepository.removeContact(c.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "ئۆچۈرۈش", tint = TextSecondary, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("ئىسمى") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPhone,
                    onValueChange = { newPhone = it },
                    label = { Text("تېلېفون نومۇرى") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = {
                        if (newName.isNotBlank() && newPhone.trim().length >= 5) {
                            AppStateRepository.addContact(newName, newPhone)
                            newName = ""
                            newPhone = ""
                            Toast.makeText(context, "نومۇر ساقلاندى", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("نومۇر قوشۇش")
                }
            }
        }

        // Expandable Section 3: Brand-Aware Offline Finding
        ExpandableToolCard(
            icon = Icons.Rounded.PhoneAndroid,
            title = brandInfo.brandTitle,
            subtitle = brandInfo.systemServiceName,
            expanded = expandedSection == "brand",
            onToggle = { expandedSection = if (expandedSection == "brand") null else "brand" }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(brandInfo.descriptionUg, fontSize = 13.sp, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = { BrandFindHelper.openSystemFindSettings(context) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("سىستېما تەڭشىكى", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(brandInfo.webFallbackUrl))) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تور بېتى", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SosHistorySubPage(alerts: List<CloudSosAlert>) {
    if (alerts.isEmpty()) {
        Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LiveEmerald, modifier = Modifier.size(34.dp))
                Text("ھەممەيلەن ئامان كۆرۈنىدۇ", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                Text("تېخى جىددىي ياردەم سىگنالى يوللانمىدى.", fontSize = 13.sp, color = TextSecondary)
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        alerts.take(10).forEach { alert ->
            val isActive = alert.status == "active"
            Surface(
                color = if (isActive) DangerSoft else SurfaceWhite,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(alert.displayName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                        Text(BeaconCodec.formatRelativeTimeUg(alert.createdAtMs), fontSize = 11.sp, color = TextSecondary)
                    }
                    if (alert.message.isNotBlank()) {
                        Text("«${alert.message}»", fontSize = 13.sp, color = TextPrimary)
                    }
                    Text(
                        text = "${if (isActive) "جىددىي SOS ئاكتىپ" else "ئامان دەپ بەلگىلەندى"}${if (alert.batteryLevel >= 0) " · توك %${alert.batteryLevel}" else ""}",
                        fontSize = 12.sp,
                        color = if (isActive) DangerRed else TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileSubPage(
    myState: MyDeviceState,
    onSave: (String, String) -> Unit
) {
    var editName by remember(myState.displayName) { mutableStateOf(myState.displayName) }
    var editMeshCode by remember(myState.familyCode) { mutableStateOf(myState.familyCode) }

    Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = editName,
                onValueChange = { editName = it },
                label = { Text("كۆرۈنىدىغان ئىسمىڭىز") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = editMeshCode,
                onValueChange = { editMeshCode = it.uppercase().take(8) },
                label = { Text("تورسىز تور كودى") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onSave(editName, editMeshCode) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("ساقلاش", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun UpdatesSubPage(
    updateState: AppUpdateState,
    onCheckUpdates: () -> Unit,
    onDownloadInstallUpdate: () -> Unit
) {
    val hasUpdate = updateState.availableRelease != null &&
        (updateState.status == UpdateStatus.AVAILABLE ||
            updateState.status == UpdateStatus.DOWNLOADING ||
            updateState.status == UpdateStatus.READY_TO_INSTALL ||
            updateState.status == UpdateStatus.NEEDS_INSTALL_PERMISSION)

    Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (hasUpdate) BrandSoft else SurfaceMuted),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (hasUpdate) Icons.Rounded.SystemUpdate else Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = if (hasUpdate) BrandPrimary else TextSecondary
                    )
                }
                Column {
                    Text(
                        text = if (hasUpdate) "يېڭى نەشرى تەييار (v${updateState.availableRelease?.versionName})"
                        else "ئائىلە چەمبىرى v${updateState.currentVersionName}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = updateState.statusMessageUg.ifBlank {
                            "ئەپ ئېچىلغاندا يېڭى نەشرى ئاپتوماتىك تەكشۈرۈلىدۇ"
                        },
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            if (hasUpdate && !updateState.availableRelease?.changelogUg.isNullOrBlank()) {
                Surface(color = PageBackground, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = updateState.availableRelease!!.changelogUg,
                        fontSize = 13.sp,
                        color = TextPrimary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (updateState.status == UpdateStatus.DOWNLOADING) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                        color = BrandPrimary,
                        trackColor = SurfaceMuted,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp))
                    )
                    Text(
                        text = "%${(updateState.downloadProgress * 100).toInt()} چۈشۈرۈلدى",
                        fontSize = 12.sp,
                        color = BrandPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else if (hasUpdate) {
                Button(
                    onClick = onDownloadInstallUpdate,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when (updateState.status) {
                            UpdateStatus.NEEDS_INSTALL_PERMISSION -> "قاچىلاش رۇخسىتى بېرىش"
                            UpdateStatus.READY_TO_INSTALL -> "ھازىر قاچىلاش"
                            else -> "چۈشۈرۈپ يېڭىلاش"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = onCheckUpdates,
                enabled = updateState.status != UpdateStatus.CHECKING && updateState.status != UpdateStatus.DOWNLOADING,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("ھازىر تەكشۈرۈش", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    trailingBadge: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(iconTint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailingBadge != null) {
            Surface(color = BrandSoft, shape = RoundedCornerShape(999.dp)) {
                Text(
                    text = trailingBadge,
                    color = BrandPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ExpandableToolCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(color = SurfaceWhite, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(SurfaceMuted),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(19.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                    Text(subtitle, fontSize = 12.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextTertiary
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                ) {
                    HorizontalDivider(color = HairlineDivider, modifier = Modifier.padding(bottom = 12.dp))
                    content()
                }
            }
        }
    }
}

@Composable
private fun InfoPillTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(color = PageBackground, shape = RoundedCornerShape(14.dp), modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(18.dp))
            Column {
                Text(label, fontSize = 10.sp, color = TextSecondary)
                Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
