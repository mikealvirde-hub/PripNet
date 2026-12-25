package com.pripnet.radio

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

object FirebaseManager {

    private const val DB_URL = "https://pripnet-bdc36-default-rtdb.firebaseio.com"
    private const val PREFS_NAME = "pripnet_prefs"
    private const val KEY_TONE = "tone_profile"
    private const val KEY_LOW_SIGNAL = "low_signal_mode"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val db: FirebaseDatabase by lazy { FirebaseDatabase.getInstance(DB_URL) }

    private val _currentUser = MutableStateFlow<UserProfile?>(null)
    val currentUser: StateFlow<UserProfile?> = _currentUser

    private val _needsAliasSetup = MutableStateFlow(false)
    val needsAliasSetup: StateFlow<Boolean> = _needsAliasSetup

    private val _contacts = MutableStateFlow<List<ContactItem>>(emptyList())
    val contacts: StateFlow<List<ContactItem>> = _contacts

    private val _incomingRequests = MutableStateFlow<List<FriendRequestItem>>(emptyList())
    val incomingRequests: StateFlow<List<FriendRequestItem>> = _incomingRequests

    private val _sentRequests = MutableStateFlow<List<FriendRequestItem>>(emptyList())
    val sentRequests: StateFlow<List<FriendRequestItem>> = _sentRequests

    private val _activeContact = MutableStateFlow<ContactItem?>(null)
    val activeContact: StateFlow<ContactItem?> = _activeContact

    private val _floorState = MutableStateFlow(FloorState())
    val floorState: StateFlow<FloorState> = _floorState

    private val _incomingAlert = MutableStateFlow<IncomingAlert?>(null)
    val incomingAlert: StateFlow<IncomingAlert?> = _incomingAlert

    private val _toneProfile = MutableStateFlow(RadioToneProfile.CLASSIC)
    val toneProfile: StateFlow<RadioToneProfile> = _toneProfile

    private val _lowSignalMode = MutableStateFlow(false)
    val lowSignalMode: StateFlow<Boolean> = _lowSignalMode

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage

    private var appContext: Context? = null
    private var webRtc: WebRtcAudioEngine? = null
    private var alertCallback: ((IncomingAlert) -> Unit)? = null

    private var activeChannelId: String? = null
    private var floorListener: ValueEventListener? = null
    private var offerListener: ValueEventListener? = null
    private var answerListener: ValueEventListener? = null
    private var iceListener: ChildEventListener? = null
    private var currentPeerUid: String? = null
    private var releaseAudioJob: Job? = null

    private val contactStatusListeners = mutableMapOf<String, ValueEventListener>()
    private var isInitialized = false

    fun initialize(context: Context, onAlertReceived: ((IncomingAlert) -> Unit)? = null) {
        appContext = context.applicationContext
        if (onAlertReceived != null) {
            alertCallback = onAlertReceived
        }
        loadLocalPreferences(context.applicationContext)

        if (isInitialized) return
        isInitialized = true

        webRtc = WebRtcAudioEngine(
            context = context.applicationContext,
            onLocalOffer = { sdp -> publishOffer(sdp) },
            onLocalAnswer = { sdp -> publishAnswer(sdp) },
            onLocalIceCandidate = { candidate -> publishIceCandidate(candidate) }
        ).apply {
            setLowSignalMode(_lowSignalMode.value)
        }

        scope.launch {
            ensureAuthenticated()
        }
    }

    fun setAlertCallback(callback: ((IncomingAlert) -> Unit)?) {
        alertCallback = callback
    }

    private fun loadLocalPreferences(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _toneProfile.value = RadioToneProfile.fromId(prefs.getInt(KEY_TONE, 0))
        _lowSignalMode.value = prefs.getBoolean(KEY_LOW_SIGNAL, false)
    }

    fun setToneProfile(profile: RadioToneProfile) {
        _toneProfile.value = profile
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putInt(KEY_TONE, profile.id)?.apply()
    }

    fun setLowSignalMode(enabled: Boolean) {
        _lowSignalMode.value = enabled
        webRtc?.setLowSignalMode(enabled)
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_LOW_SIGNAL, enabled)?.apply()
    }

    fun clearUiMessage() {
        _uiMessage.value = null
    }

    fun dismissIncomingAlert() {
        _incomingAlert.value = null
    }

    private suspend fun ensureAuthenticated() {
        try {
            val user = auth.currentUser ?: auth.signInAnonymously().await().user
            if (user == null) {
                _uiMessage.value = "No se pudo conectar con el servidor."
                return
            }
            val uid = user.uid
            val snap = db.reference.child("users").child(uid).get().await()
            val existingRadioId = snap.child("radioId").getValue(String::class.java)
            val existingAlias = snap.child("alias").getValue(String::class.java)

            if (existingRadioId.isNullOrBlank() || existingAlias.isNullOrBlank()) {
                _needsAliasSetup.value = true
            } else {
                val profile = UserProfile(
                    uid = uid,
                    radioId = existingRadioId,
                    alias = existingAlias,
                    status = snap.child("status").getValue(String::class.java)
                        ?: UserProfile.STATUS_AVAILABLE
                )
                _currentUser.value = profile
                _needsAliasSetup.value = false
                bindPresence(uid, profile.status)
                startRealtimeListeners(uid)
            }
        } catch (e: Exception) {
            _uiMessage.value = "Error de conexión: ${e.localizedMessage ?: "verifica tu internet"}"
        }
    }

    fun completeInitialSetup(aliasInput: String) {
        val cleanAlias = aliasInput.trim().take(24)
        if (cleanAlias.length < 2) {
            _uiMessage.value = "Escribe un nombre de al menos 2 caracteres."
            return
        }
        scope.launch {
            try {
                val user = auth.currentUser ?: auth.signInAnonymously().await().user ?: return@launch
                val uid = user.uid
                val radioId = generateUniqueRadioId()

                val updates = mapOf(
                    "users/$uid/uid" to uid,
                    "users/$uid/radioId" to radioId,
                    "users/$uid/alias" to cleanAlias,
                    "users/$uid/status" to UserProfile.STATUS_AVAILABLE,
                    "users/$uid/lastSeen" to ServerValue.TIMESTAMP,
                    "radioIds/${encodeRadioId(radioId)}" to uid
                )
                db.reference.updateChildren(updates).await()

                val profile = UserProfile(
                    uid = uid,
                    radioId = radioId,
                    alias = cleanAlias,
                    status = UserProfile.STATUS_AVAILABLE
                )
                _currentUser.value = profile
                _needsAliasSetup.value = false
                bindPresence(uid, UserProfile.STATUS_AVAILABLE)
                startRealtimeListeners(uid)
            } catch (e: Exception) {
                _uiMessage.value = "No se pudo crear tu ID: ${e.localizedMessage ?: "reintenta"}"
            }
        }
    }

    fun updateAlias(newAlias: String) {
        val clean = newAlias.trim().take(24)
        val me = _currentUser.value ?: return
        if (clean.length < 2) return
        scope.launch {
            try {
                db.reference.child("users").child(me.uid).child("alias").setValue(clean).await()
                _currentUser.value = me.copy(alias = clean)
                _uiMessage.value = "Nombre actualizado"
            } catch (_: Exception) {
                _uiMessage.value = "No se pudo actualizar el nombre"
            }
        }
    }

    fun updateMyStatus(newStatus: String) {
        val me = _currentUser.value ?: return
        scope.launch {
            try {
                db.reference.child("users").child(me.uid).child("status").setValue(newStatus).await()
                _currentUser.value = me.copy(status = newStatus)
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun generateUniqueRadioId(): String {
        repeat(15) {
            val part = Random.nextInt(1000, 9999)
            val candidate = "52*$part"
            val existing = db.reference.child("radioIds").child(encodeRadioId(candidate)).get().await()
            if (!existing.exists()) return candidate
        }
        return "52*${Random.nextInt(10000, 99999)}"
    }

    private fun encodeRadioId(radioId: String): String {
        return radioId.trim().uppercase().replace("*", "_")
    }

    private fun bindPresence(uid: String, status: String) {
        val statusRef = db.reference.child("users").child(uid).child("status")
        val lastSeenRef = db.reference.child("users").child(uid).child("lastSeen")
        statusRef.onDisconnect().setValue(UserProfile.STATUS_OFFLINE)
        lastSeenRef.onDisconnect().setValue(ServerValue.TIMESTAMP)
        statusRef.setValue(status)
    }

    private fun startRealtimeListeners(uid: String) {
        // 1. Contacts list
        db.reference.child("users").child(uid).child("contacts")
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val peerUids = snapshot.children.mapNotNull { it.key }
                    syncContactProfiles(peerUids)
                }

                override fun onCancelled(error: DatabaseError) {}
            })

        // 2. Incoming friend requests
        db.reference.child("requests").child("incoming").child(uid)
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { snap ->
                        val fromUid = snap.child("fromUid").getValue(String::class.java) ?: return@mapNotNull null
                        FriendRequestItem(
                            requestId = snap.key ?: fromUid,
                            fromUid = fromUid,
                            fromRadioId = snap.child("fromRadioId").getValue(String::class.java).orEmpty(),
                            fromAlias = snap.child("fromAlias").getValue(String::class.java).orEmpty(),
                            toUid = uid,
                            timestamp = snap.child("timestamp").getValue(Long::class.java) ?: 0L
                        )
                    }.sortedByDescending { it.timestamp }
                    _incomingRequests.value = list
                }

                override fun onCancelled(error: DatabaseError) {}
            })

        // 3. Sent friend requests
        db.reference.child("requests").child("sent").child(uid)
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { snap ->
                        val toUid = snap.child("toUid").getValue(String::class.java) ?: return@mapNotNull null
                        FriendRequestItem(
                            requestId = snap.key ?: toUid,
                            fromUid = uid,
                            toUid = toUid,
                            toRadioId = snap.child("toRadioId").getValue(String::class.java).orEmpty(),
                            toAlias = snap.child("toAlias").getValue(String::class.java).orEmpty(),
                            timestamp = snap.child("timestamp").getValue(Long::class.java) ?: 0L
                        )
                    }.sortedByDescending { it.timestamp }
                    _sentRequests.value = list
                }

                override fun onCancelled(error: DatabaseError) {}
            })

        // 4. Incoming Nextel-style Alerts
        db.reference.child("alerts").child(uid)
            .addChildEventListener(object : ChildEventListener {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                    val alertId = snapshot.key ?: return
                    val fromUid = snapshot.child("fromUid").getValue(String::class.java) ?: return
                    val fromAlias = snapshot.child("fromAlias").getValue(String::class.java) ?: "Contacto"
                    val fromRadioId = snapshot.child("fromRadioId").getValue(String::class.java) ?: ""
                    val ts = snapshot.child("timestamp").getValue(Long::class.java) ?: System.currentTimeMillis()

                    // Consume alert from RTDB so it only fires once
                    snapshot.ref.removeValue()

                    // Ignore stale alerts older than 60s
                    if (System.currentTimeMillis() - ts > 60_000L) return

                    // Respect Busy mode silently
                    if (_currentUser.value?.status == UserProfile.STATUS_BUSY) return

                    val alert = IncomingAlert(
                        alertId = alertId,
                        fromUid = fromUid,
                        fromRadioId = fromRadioId,
                        fromAlias = fromAlias,
                        timestamp = ts
                    )
                    _incomingAlert.value = alert
                    ToneEngine.playAlert(appContext)
                    alertCallback?.invoke(alert)
                }

                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
                override fun onChildRemoved(snapshot: DataSnapshot) {}
                override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
                override fun onCancelled(error: DatabaseError) {}
            })
    }

    private fun syncContactProfiles(peerUids: List<String>) {
        val obsolete = contactStatusListeners.keys.filter { it !in peerUids }
        for (uid in obsolete) {
            contactStatusListeners.remove(uid)?.let { listener ->
                db.reference.child("users").child(uid).removeEventListener(listener)
            }
        }

        if (peerUids.isEmpty()) {
            _contacts.value = emptyList()
            if (_activeContact.value != null) {
                selectContact(null)
            }
            return
        }

        val currentMap = _contacts.value.associateBy { it.uid }.toMutableMap()
        currentMap.keys.retainAll(peerUids.toSet())
        _contacts.value = currentMap.values.sortedBy { it.alias.lowercase() }

        for (peerUid in peerUids) {
            if (contactStatusListeners.containsKey(peerUid)) continue
            val listener = object : ValueEventListener {
                override fun onDataChange(snap: DataSnapshot) {
                    val item = ContactItem(
                        uid = peerUid,
                        radioId = snap.child("radioId").getValue(String::class.java).orEmpty(),
                        alias = snap.child("alias").getValue(String::class.java).orEmpty().ifBlank { "Usuario" },
                        status = snap.child("status").getValue(String::class.java)
                            ?: UserProfile.STATUS_OFFLINE
                    )
                    val updated = _contacts.value.filterNot { it.uid == peerUid } + item
                    _contacts.value = updated.sortedBy { it.alias.lowercase() }

                    val active = _activeContact.value
                    if (active == null) {
                        selectContact(item)
                    } else if (active.uid == peerUid) {
                        _activeContact.value = item
                    }
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            contactStatusListeners[peerUid] = listener
            db.reference.child("users").child(peerUid).addValueEventListener(listener)
        }
    }

    fun sendFriendRequestByRadioId(rawRadioId: String) {
        val me = _currentUser.value ?: return
        val normalized = rawRadioId.trim().uppercase()
        if (normalized.isBlank()) {
            _uiMessage.value = "Ingresa un ID de Radio válido."
            return
        }
        if (normalized == me.radioId.uppercase()) {
            _uiMessage.value = "Ese es tu propio ID de Radio."
            return
        }

        scope.launch {
            try {
                val targetUid = db.reference.child("radioIds")
                    .child(encodeRadioId(normalized))
                    .get().await().getValue(String::class.java)

                if (targetUid.isNullOrBlank()) {
                    _uiMessage.value = "No existe ningún usuario con el ID $normalized"
                    return@launch
                }

                if (_contacts.value.any { it.uid == targetUid }) {
                    _uiMessage.value = "Este usuario ya está en tus contactos."
                    return@launch
                }

                val targetSnap = db.reference.child("users").child(targetUid).get().await()
                val targetAlias = targetSnap.child("alias").getValue(String::class.java) ?: normalized
                val targetRadioId = targetSnap.child("radioId").getValue(String::class.java) ?: normalized
                val now = System.currentTimeMillis()

                val incomingPayload = mapOf(
                    "fromUid" to me.uid,
                    "fromRadioId" to me.radioId,
                    "fromAlias" to me.alias,
                    "timestamp" to now
                )
                val sentPayload = mapOf(
                    "toUid" to targetUid,
                    "toRadioId" to targetRadioId,
                    "toAlias" to targetAlias,
                    "timestamp" to now
                )

                val updates = mapOf(
                    "requests/incoming/$targetUid/${me.uid}" to incomingPayload,
                    "requests/sent/${me.uid}/$targetUid" to sentPayload
                )
                db.reference.updateChildren(updates).await()
                _uiMessage.value = "Solicitud enviada a $targetAlias"
            } catch (e: Exception) {
                _uiMessage.value = "Error al enviar solicitud: ${e.localizedMessage ?: "reintenta"}"
            }
        }
    }

    fun acceptFriendRequest(request: FriendRequestItem) {
        val me = _currentUser.value ?: return
        scope.launch {
            try {
                val updates = mapOf(
                    "users/${me.uid}/contacts/${request.fromUid}" to true,
                    "users/${request.fromUid}/contacts/${me.uid}" to true,
                    "requests/incoming/${me.uid}/${request.fromUid}" to null,
                    "requests/sent/${request.fromUid}/${me.uid}" to null
                )
                db.reference.updateChildren(updates).await()
                _uiMessage.value = "${request.fromAlias} agregado a tus contactos"
            } catch (_: Exception) {
                _uiMessage.value = "No se pudo aceptar la solicitud"
            }
        }
    }

    fun rejectFriendRequest(request: FriendRequestItem) {
        val me = _currentUser.value ?: return
        scope.launch {
            try {
                val updates = mapOf(
                    "requests/incoming/${me.uid}/${request.fromUid}" to null,
                    "requests/sent/${request.fromUid}/${me.uid}" to null
                )
                db.reference.updateChildren(updates).await()
            } catch (_: Exception) {
            }
        }
    }

    fun sendAlertTo(contact: ContactItem) {
        val me = _currentUser.value ?: return
        scope.launch {
            try {
                val payload = mapOf(
                    "fromUid" to me.uid,
                    "fromRadioId" to me.radioId,
                    "fromAlias" to me.alias,
                    "timestamp" to System.currentTimeMillis()
                )
                db.reference.child("alerts").child(contact.uid).push().setValue(payload).await()
                ToneEngine.playAlert(appContext)
                _uiMessage.value = "Alerta enviada a ${contact.alias}"
            } catch (_: Exception) {
                _uiMessage.value = "No se pudo enviar la alerta"
            }
        }
    }

    fun selectContactByUid(uid: String) {
        val found = _contacts.value.firstOrNull { it.uid == uid } ?: return
        selectContact(found)
    }

    fun selectContact(contact: ContactItem?) {
        if (_activeContact.value?.uid == contact?.uid && activeChannelId != null) {
            _activeContact.value = contact
            return
        }
        releaseAudioJob?.cancel()
        detachChannelListeners()
        webRtc?.closePeerConnection()
        _activeContact.value = contact
        _floorState.value = FloorState()

        val me = _currentUser.value ?: return
        if (contact == null) return

        val channelId = computeChannelId(me.uid, contact.uid)
        activeChannelId = channelId
        currentPeerUid = contact.uid
        attachChannelListeners(channelId, me.uid, contact.uid)
    }

    fun startPttTransmission() {
        val me = _currentUser.value ?: return
        val peer = _activeContact.value
        if (peer == null) {
            _uiMessage.value = "Selecciona o agrega un contacto primero."
            return
        }
        val floor = _floorState.value
        if (floor.speakerUid.isNotBlank() && floor.speakerUid != me.uid) {
            _uiMessage.value = "${floor.speakerName} está hablando en este momento."
            return
        }

        releaseAudioJob?.cancel()

        val channelId = activeChannelId ?: computeChannelId(me.uid, peer.uid).also {
            activeChannelId = it
            currentPeerUid = peer.uid
            attachChannelListeners(it, me.uid, peer.uid)
        }

        appContext?.let { ToneEngine.vibrateShort(it) }
        ToneEngine.playPttStart(_toneProfile.value)

        val floorPayload = mapOf(
            "speakerUid" to me.uid,
            "speakerName" to me.alias,
            "timestamp" to System.currentTimeMillis()
        )
        db.reference.child("signals").child(channelId).child("floor").setValue(floorPayload)
        webRtc?.prepareChannel()
        webRtc?.setMicTransmitting(true)
        webRtc?.createAndSendOffer()
    }

    fun stopPttTransmission() {
        val me = _currentUser.value ?: return
        val channelId = activeChannelId ?: return
        webRtc?.setMicTransmitting(false)
        ToneEngine.playPttEnd(_toneProfile.value)

        if (_floorState.value.speakerUid == me.uid) {
            db.reference.child("signals").child(channelId).child("floor").removeValue()
        }

        scheduleAudioRelease()
    }

    private fun scheduleAudioRelease() {
        releaseAudioJob?.cancel()
        releaseAudioJob = scope.launch {
            delay(800L)
            if (_floorState.value.speakerUid.isBlank()) {
                webRtc?.closePeerConnection()
            }
        }
    }

    private fun computeChannelId(uidA: String, uidB: String): String {
        return if (uidA < uidB) "${uidA}_${uidB}" else "${uidB}_${uidA}"
    }

    private fun publishOffer(sdp: String) {
        val me = _currentUser.value ?: return
        val channelId = activeChannelId ?: return
        val payload = mapOf(
            "from" to me.uid,
            "sdp" to sdp,
            "timestamp" to System.currentTimeMillis()
        )
        db.reference.child("signals").child(channelId).child("offer").setValue(payload)
    }

    private fun publishAnswer(sdp: String) {
        val me = _currentUser.value ?: return
        val channelId = activeChannelId ?: return
        val payload = mapOf(
            "from" to me.uid,
            "sdp" to sdp,
            "timestamp" to System.currentTimeMillis()
        )
        db.reference.child("signals").child(channelId).child("answer").setValue(payload)
    }

    private fun publishIceCandidate(candidate: org.webrtc.IceCandidate) {
        val me = _currentUser.value ?: return
        val channelId = activeChannelId ?: return
        val payload = mapOf(
            "sdpMid" to (candidate.sdpMid ?: ""),
            "sdpMLineIndex" to candidate.sdpMLineIndex,
            "sdp" to candidate.sdp
        )
        db.reference.child("signals").child(channelId).child("ice").child(me.uid).push().setValue(payload)
    }

    private fun attachChannelListeners(channelId: String, myUid: String, peerUid: String) {
        val channelRef: DatabaseReference = db.reference.child("signals").child(channelId)

        val fListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                val speakerUid = snap.child("speakerUid").getValue(String::class.java).orEmpty()
                val speakerName = snap.child("speakerName").getValue(String::class.java).orEmpty()
                val ts = snap.child("timestamp").getValue(Long::class.java) ?: 0L
                val prevSpeaker = _floorState.value.speakerUid
                _floorState.value = FloorState(speakerUid, speakerName, ts)

                if (speakerUid.isNotBlank() && speakerUid != myUid && prevSpeaker != speakerUid) {
                    releaseAudioJob?.cancel()
                    if (_currentUser.value?.status != UserProfile.STATUS_BUSY) {
                        ToneEngine.playPttStart(_toneProfile.value)
                    }
                } else if (speakerUid.isBlank() && prevSpeaker.isNotBlank() && prevSpeaker != myUid) {
                    ToneEngine.playPttEnd(_toneProfile.value)
                    scheduleAudioRelease()
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        floorListener = fListener
        channelRef.child("floor").addValueEventListener(fListener)

        val oListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                val from = snap.child("from").getValue(String::class.java) ?: return
                val sdp = snap.child("sdp").getValue(String::class.java) ?: return
                val ts = snap.child("timestamp").getValue(Long::class.java) ?: 0L
                // Ignore stale offers older than 15 seconds so audio isn't hijacked on app start
                if (System.currentTimeMillis() - ts > 15_000L) return
                if (from != myUid && _currentUser.value?.status != UserProfile.STATUS_BUSY) {
                    releaseAudioJob?.cancel()
                    webRtc?.handleRemoteOffer(sdp)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        offerListener = oListener
        channelRef.child("offer").addValueEventListener(oListener)

        val aListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                val from = snap.child("from").getValue(String::class.java) ?: return
                val sdp = snap.child("sdp").getValue(String::class.java) ?: return
                if (from != myUid) {
                    webRtc?.handleRemoteAnswer(sdp)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        answerListener = aListener
        channelRef.child("answer").addValueEventListener(aListener)

        val iListener = object : ChildEventListener {
            override fun onChildAdded(snap: DataSnapshot, previousChildName: String?) {
                val sdpMid = snap.child("sdpMid").getValue(String::class.java) ?: return
                val sdpMLineIndex = snap.child("sdpMLineIndex").getValue(Int::class.java) ?: 0
                val sdp = snap.child("sdp").getValue(String::class.java) ?: return
                webRtc?.addRemoteIceCandidate(sdpMid, sdpMLineIndex, sdp)
            }

            override fun onChildChanged(snap: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snap: DataSnapshot) {}
            override fun onChildMoved(snap: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        iceListener = iListener
        channelRef.child("ice").child(peerUid).addChildEventListener(iListener)
    }

    private fun detachChannelListeners() {
        val channelId = activeChannelId ?: return
        val channelRef = db.reference.child("signals").child(channelId)
        floorListener?.let { channelRef.child("floor").removeEventListener(it) }
        offerListener?.let { channelRef.child("offer").removeEventListener(it) }
        answerListener?.let { channelRef.child("answer").removeEventListener(it) }
        val peerUid = currentPeerUid
        if (peerUid != null) {
            iceListener?.let { channelRef.child("ice").child(peerUid).removeEventListener(it) }
        }
        floorListener = null
        offerListener = null
        answerListener = null
        iceListener = null
        activeChannelId = null
        currentPeerUid = null
    }
}
