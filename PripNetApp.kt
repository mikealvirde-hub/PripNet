package com.pripnet.radio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val BgDark = Color(0xFF07090F)
private val SurfaceDark = Color(0xFF0E1320)
private val CardDark = Color(0xFF131A2B)
private val BorderSubtle = Color(0xFF232E47)
private val CyanAccent = Color(0xFF22D3EE)
private val PurpleAccent = Color(0xFF8B5CF6)
private val GreenOnline = Color(0xFF10B981)
private val AmberAlert = Color(0xFFF59E0B)
private val RedBusy = Color(0xFFEF4444)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextSecondary = Color(0xFF94A3B8)

@Composable
fun PripNetApp() {
    val colorScheme = darkColorScheme(
        primary = CyanAccent,
        secondary = PurpleAccent,
        background = BgDark,
        surface = SurfaceDark,
        onBackground = TextPrimary,
        onSurface = TextPrimary
    )

    MaterialTheme(colorScheme = colorScheme) {
        val currentUser by FirebaseManager.currentUser.collectAsState()
        val needsSetup by FirebaseManager.needsAliasSetup.collectAsState()
        val contacts by FirebaseManager.contacts.collectAsState()
        val incomingRequests by FirebaseManager.incomingRequests.collectAsState()
        val sentRequests by FirebaseManager.sentRequests.collectAsState()
        val activeContact by FirebaseManager.activeContact.collectAsState()
        val floorState by FirebaseManager.floorState.collectAsState()
        val incomingAlert by FirebaseManager.incomingAlert.collectAsState()
        val toneProfile by FirebaseManager.toneProfile.collectAsState()
        val lowSignalMode by FirebaseManager.lowSignalMode.collectAsState()
        val uiMessage by FirebaseManager.uiMessage.collectAsState()

        var selectedTab by remember { mutableIntStateOf(0) }
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(uiMessage) {
            if (!uiMessage.isNullOrBlank()) {
                snackbarHostState.showSnackbar(uiMessage!!)
                FirebaseManager.clearUiMessage()
            }
        }

        if (needsSetup) {
            OnboardingScreen(onConfirm = { alias -> FirebaseManager.completeInitialSetup(alias) })
            return@MaterialTheme
        }

        Scaffold(
            containerColor = BgDark,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                PripNetBottomBar(
                    selectedTab = selectedTab,
                    pendingCount = incomingRequests.size,
                    onSelectTab = { selectedTab = it }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BgDark)
                    .statusBarsPadding()
                    .padding(innerPadding)
            ) {
                TopHeaderBar(user = currentUser)

                incomingAlert?.let { alert ->
                    IncomingAlertBanner(
                        alert = alert,
                        onRespond = {
                            FirebaseManager.selectContactByUid(alert.fromUid)
                            FirebaseManager.dismissIncomingAlert()
                            selectedTab = 0
                        },
                        onDismiss = { FirebaseManager.dismissIncomingAlert() }
                    )
                }

                when (selectedTab) {
                    0 -> RadioTab(
                        currentUser = currentUser,
                        contacts = contacts,
                        activeContact = activeContact,
                        floorState = floorState,
                        onSelectContact = { FirebaseManager.selectContact(it) },
                        onGoToContacts = { selectedTab = 1 }
                    )
                    1 -> ContactsTab(
                        contacts = contacts,
                        incomingRequests = incomingRequests,
                        sentRequests = sentRequests,
                        onSelectForRadio = { contact ->
                            FirebaseManager.selectContact(contact)
                            selectedTab = 0
                        },
                        onSendAlert = { contact -> FirebaseManager.sendAlertTo(contact) },
                        onSendRequest = { id -> FirebaseManager.sendFriendRequestByRadioId(id) },
                        onAccept = { req -> FirebaseManager.acceptFriendRequest(req) },
                        onReject = { req -> FirebaseManager.rejectFriendRequest(req) }
                    )
                    2 -> ProfileTab(
                        user = currentUser,
                        toneProfile = toneProfile,
                        lowSignalMode = lowSignalMode
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingScreen(onConfirm: (String) -> Unit) {
    var alias by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(CyanAccent.copy(alpha = 0.2f), PurpleAccent.copy(alpha = 0.25f))))
                .border(1.dp, CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Radio,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(36.dp)
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Bienvenido a PripNet",
            color = TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Elige tu nombre para generar tu ID de Radio único al instante.",
            color = TextSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))

        OutlinedTextField(
            value = alias,
            onValueChange = { alias = it },
            singleLine = true,
            label = { Text("Tu nombre o alias") },
            placeholder = { Text("Ej. Mike") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyanAccent,
                unfocusedBorderColor = BorderSubtle,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = { onConfirm(alias) },
            enabled = alias.trim().length >= 2,
            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text("Crear mi ID de Radio", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun TopHeaderBar(user: UserProfile?) {
    val isAvailable = user?.status == UserProfile.STATUS_AVAILABLE
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyanAccent.copy(alpha = 0.14f))
                    .border(1.dp, CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Radio,
                    contentDescription = null,
                    tint = CyanAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "PripNet",
                color = TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
        }

        val pillColor = if (isAvailable) GreenOnline else AmberAlert
        val pillLabel = if (isAvailable) "Disponible" else "Ocupado"
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(pillColor.copy(alpha = 0.12f))
                .border(1.dp, pillColor.copy(alpha = 0.35f), CircleShape)
                .clickable {
                    val next = if (isAvailable) UserProfile.STATUS_BUSY else UserProfile.STATUS_AVAILABLE
                    FirebaseManager.updateMyStatus(next)
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(pillColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = pillLabel, color = pillColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun IncomingAlertBanner(
    alert: IncomingAlert,
    onRespond: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = AmberAlert.copy(alpha = 0.14f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AmberAlert.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = AmberAlert,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Alerta de ${alert.fromAlias}",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "ID ${alert.fromRadioId}",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
            Row {
                TextButton(onClick = onRespond) {
                    Text("Responder", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun RadioTab(
    currentUser: UserProfile?,
    contacts: List<ContactItem>,
    activeContact: ContactItem?,
    floorState: FloorState,
    onSelectContact: (ContactItem) -> Unit,
    onGoToContacts: () -> Unit
) {
    var isHoldingPtt by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val isPeerSpeaking = floorState.speakerUid.isNotBlank() && floorState.speakerUid != currentUser?.uid

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Active Contact Selector Card
        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (activeContact == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onGoToContacts() }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Sin contacto seleccionado", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Agrega un contacto por ID para hablar", color = TextSecondary, fontSize = 12.sp)
                    }
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = CyanAccent)
                }
            } else {
                val dotColor = when (activeContact.status) {
                    UserProfile.STATUS_AVAILABLE -> GreenOnline
                    UserProfile.STATUS_BUSY -> AmberAlert
                    else -> TextSecondary
                }
                val statusLabel = when (activeContact.status) {
                    UserProfile.STATUS_AVAILABLE -> "Disponible"
                    UserProfile.STATUS_BUSY -> "Ocupado"
                    else -> "Desconectado"
                }

                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (contacts.size > 1) menuExpanded = true }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CyanAccent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = activeContact.alias.take(1).uppercase(),
                                    color = CyanAccent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = activeContact.alias,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = activeContact.radioId,
                                        color = TextSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(text = statusLabel, color = dotColor, fontSize = 12.sp)
                                }
                            }
                        }
                        if (contacts.size > 1) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = TextSecondary)
                        }
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.background(CardDark)
                    ) {
                        contacts.forEach { contact ->
                            DropdownMenuItem(
                                text = {
                                    Text("${contact.alias}  (${contact.radioId})", color = TextPrimary, fontSize = 14.sp)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onSelectContact(contact)
                                }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Status pill above PTT
        val badgeText = when {
            isHoldingPtt -> "Transmitiendo..."
            isPeerSpeaking -> "${floorState.speakerName} hablando..."
            activeContact != null -> "Mantén presionado para hablar"
            else -> "Agrega un contacto para iniciar"
        }
        val badgeColor = when {
            isHoldingPtt -> CyanAccent
            isPeerSpeaking -> PurpleAccent
            else -> TextSecondary
        }

        Surface(
            color = badgeColor.copy(alpha = 0.12f),
            shape = CircleShape,
            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.30f))
        ) {
            Text(
                text = badgeText,
                color = badgeColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.height(26.dp))

        // Main Circular PTT Button
        val ringColors = when {
            isHoldingPtt -> listOf(CyanAccent, GreenOnline)
            isPeerSpeaking -> listOf(PurpleAccent, CyanAccent)
            else -> listOf(BorderSubtle, Color(0xFF334155))
        }

        Box(
            modifier = Modifier
                .size(216.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(ringColors))
                .padding(4.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = if (isHoldingPtt) {
                            listOf(CyanAccent.copy(alpha = 0.25f), SurfaceDark)
                        } else if (isPeerSpeaking) {
                            listOf(PurpleAccent.copy(alpha = 0.25f), SurfaceDark)
                        } else {
                            listOf(CardDark, SurfaceDark)
                        }
                    )
                )
                .pointerInput(activeContact, isPeerSpeaking) {
                    detectTapGestures(
                        onPress = {
                            if (activeContact != null && !isPeerSpeaking) {
                                isHoldingPtt = true
                                FirebaseManager.startPttTransmission()
                                tryAwaitRelease()
                                isHoldingPtt = false
                                FirebaseManager.stopPttTransmission()
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "PTT",
                    tint = when {
                        isHoldingPtt -> CyanAccent
                        isPeerSpeaking -> PurpleAccent
                        else -> TextPrimary
                    },
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = when {
                        isHoldingPtt -> "HABLANDO"
                        isPeerSpeaking -> "ESCUCHANDO"
                        else -> "PULSAR"
                    },
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        // Subtle Glassmorphism "Enviar alerta" Pill Button
        Surface(
            color = SurfaceDark.copy(alpha = 0.85f),
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                if (activeContact != null) AmberAlert.copy(alpha = 0.40f) else BorderSubtle
            ),
            modifier = Modifier
                .height(42.dp)
                .clip(CircleShape)
                .clickable(enabled = activeContact != null) {
                    activeContact?.let { FirebaseManager.sendAlertTo(it) }
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = if (activeContact != null) AmberAlert else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Enviar alerta",
                    color = if (activeContact != null) TextPrimary else TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ContactsTab(
    contacts: List<ContactItem>,
    incomingRequests: List<FriendRequestItem>,
    sentRequests: List<FriendRequestItem>,
    onSelectForRadio: (ContactItem) -> Unit,
    onSendAlert: (ContactItem) -> Unit,
    onSendRequest: (String) -> Unit,
    onAccept: (FriendRequestItem) -> Unit,
    onReject: (FriendRequestItem) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var targetIdInput by remember { mutableStateOf("") }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Agregar por ID de Radio", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "Ingresa el ID exacto de la persona (ejemplo: 52*8492).",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = targetIdInput,
                        onValueChange = { targetIdInput = it },
                        singleLine = true,
                        placeholder = { Text("52*0000") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanAccent,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSendRequest(targetIdInput)
                        targetIdInput = ""
                        showAddDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark)
                ) {
                    Text("Enviar solicitud", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancelar", color = TextSecondary)
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Contactos", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Surface(
                    color = CyanAccent.copy(alpha = 0.14f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.40f)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showAddDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Agregar ID", color = CyanAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (incomingRequests.isNotEmpty()) {
            item {
                Text(
                    "Solicitudes recibidas (${incomingRequests.size})",
                    color = AmberAlert,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(incomingRequests, key = { it.requestId }) { req ->
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, AmberAlert.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(req.fromAlias, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(req.fromRadioId, color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                        Row {
                            IconButton(onClick = { onAccept(req) }) {
                                Icon(Icons.Rounded.Check, contentDescription = "Aceptar", tint = GreenOnline)
                            }
                            IconButton(onClick = { onReject(req) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Rechazar", tint = RedBusy)
                            }
                        }
                    }
                }
            }
        }

        if (contacts.isEmpty()) {
            item {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Aún no tienes contactos", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Comparte tu ID de Radio o presiona + Agregar ID para enlazar con alguien.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(contacts, key = { it.uid }) { contact ->
                val dotColor = when (contact.status) {
                    UserProfile.STATUS_AVAILABLE -> GreenOnline
                    UserProfile.STATUS_BUSY -> AmberAlert
                    else -> TextSecondary
                }
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectForRadio(contact) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardDark),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(contact.alias.take(1).uppercase(), color = CyanAccent, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(contact.alias, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        contact.radioId,
                                        color = TextSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { onSendAlert(contact) },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(AmberAlert.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = "Alerta",
                                tint = AmberAlert,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (sentRequests.isNotEmpty()) {
            item {
                Text(
                    "Solicitudes enviadas (${sentRequests.size})",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
            items(sentRequests, key = { it.requestId }) { sent ->
                Surface(
                    color = SurfaceDark.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(sent.toAlias, color = TextPrimary, fontSize = 14.sp)
                            Text(sent.toRadioId, color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                        Text("Pendiente", color = TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun ProfileTab(
    user: UserProfile?,
    toneProfile: RadioToneProfile,
    lowSignalMode: Boolean
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.30f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("TU ID DE RADIO", color = TextSecondary, fontSize = 11.sp, letterSpacing = 1.4.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = user?.radioId ?: "...",
                        color = CyanAccent,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = user?.alias ?: "",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        color = CyanAccent.copy(alpha = 0.14f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.40f)),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                val id = user?.radioId ?: return@clickable
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("PripNet ID", id))
                                Toast.makeText(context, "ID copiado: $id", Toast.LENGTH_SHORT).show()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copiar mi ID", color = CyanAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Low signal mode switch (clean, no technical jargon)
        item {
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Modo baja señal", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            "Optimiza la voz cuando la red móvil es débil o está saturada.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = lowSignalMode,
                        onCheckedChange = { FirebaseManager.setLowSignalMode(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = BgDark,
                            checkedTrackColor = CyanAccent
                        )
                    )
                }
            }
        }

        // Radio tones
        item {
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Tonos de radio", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        TextButton(onClick = { ToneEngine.playAlert(context) }) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = AmberAlert, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Probar alerta", color = AmberAlert, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    RadioToneProfile.entries.forEach { profile ->
                        val selected = profile == toneProfile
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CyanAccent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable {
                                    FirebaseManager.setToneProfile(profile)
                                    ToneEngine.playPttStart(profile)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    profile.title,
                                    color = if (selected) CyanAccent else TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(profile.subtitle, color = TextSecondary, fontSize = 12.sp)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun PripNetBottomBar(
    selectedTab: Int,
    pendingCount: Int,
    onSelectTab: (Int) -> Unit
) {
    Surface(
        color = SurfaceDark,
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavItem(
                label = "Radio",
                icon = Icons.Rounded.Mic,
                selected = selectedTab == 0,
                badgeCount = 0,
                onClick = { onSelectTab(0) }
            )
            BottomNavItem(
                label = "Contactos",
                icon = Icons.Rounded.People,
                selected = selectedTab == 1,
                badgeCount = pendingCount,
                onClick = { onSelectTab(1) }
            )
            BottomNavItem(
                label = "Perfil",
                icon = Icons.Rounded.Person,
                selected = selectedTab == 2,
                badgeCount = 0,
                onClick = { onSelectTab(2) }
            )
        }
    }
}

@Composable
private fun BottomNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit
) {
    val tint = if (selected) CyanAccent else TextSecondary
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(AmberAlert)
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
