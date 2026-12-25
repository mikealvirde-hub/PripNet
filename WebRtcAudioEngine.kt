package com.pripnet.radio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

class WebRtcAudioEngine(
    private val context: Context,
    private val onLocalOffer: (String) -> Unit,
    private val onLocalAnswer: (String) -> Unit,
    private val onLocalIceCandidate: (IceCandidate) -> Unit
) {

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null

    private var lowSignalMode: Boolean = false
    private var initialized: Boolean = false

    private val _connectionState = MutableStateFlow("Listo")
    val connectionState: StateFlow<String> = _connectionState

    fun initIfNeeded() {
        if (initialized) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )

        audioDeviceModule = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .createPeerConnectionFactory()

        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        }

        audioSource = factory?.createAudioSource(audioConstraints)
        localAudioTrack = factory?.createAudioTrack("PRIPNET_PTT_AUDIO", audioSource)
        localAudioTrack?.setEnabled(false)
        initialized = true
    }

    fun setLowSignalMode(enabled: Boolean) {
        lowSignalMode = enabled
    }

    fun prepareChannel() {
        initIfNeeded()
        closePeerConnection()

        val turnUser = "92c25aab31936d0b9e45ed61"
        val turnPass = "6xrU2WjEbrS6UdmS"

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80")
                .setUsername(turnUser)
                .setPassword(turnPass)
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80?transport=tcp")
                .setUsername(turnUser)
                .setPassword(turnPass)
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:global.relay.metered.ca:443")
                .setUsername(turnUser)
                .setPassword(turnPass)
                .createIceServer(),
            PeerConnection.IceServer.builder("turns:global.relay.metered.ca:443?transport=tcp")
                .setUsername(turnUser)
                .setPassword(turnPass)
                .createIceServer()
        )

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                _connectionState.value = when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> "Enlazado"
                    PeerConnection.IceConnectionState.CHECKING -> "Conectando"
                    PeerConnection.IceConnectionState.DISCONNECTED,
                    PeerConnection.IceConnectionState.FAILED -> "Reconectando"
                    else -> "Listo"
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {}

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) {
                    onLocalIceCandidate(candidate)
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dataChannel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                activateSmartAudioRouting()
            }
        })

        localAudioTrack?.let { track ->
            peerConnection?.addTrack(track, listOf("PRIPNET_STREAM"))
        }
    }

    fun createAndSendOffer() {
        if (peerConnection == null) prepareChannel()
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }

        peerConnection?.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp == null) return
                val tunedSdp = SessionDescription(sdp.type, tuneOpusSdp(sdp.description))
                peerConnection?.setLocalDescription(SimpleSdpObserver(), tunedSdp)
                onLocalOffer(tunedSdp.description)
            }
        }, constraints)
    }

    fun handleRemoteOffer(remoteSdp: String) {
        if (peerConnection == null) prepareChannel()
        activateSmartAudioRouting()
        val offer = SessionDescription(SessionDescription.Type.OFFER, tuneOpusSdp(remoteSdp))
        peerConnection?.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                }
                peerConnection?.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answerSdp: SessionDescription?) {
                        if (answerSdp == null) return
                        val tuned = SessionDescription(answerSdp.type, tuneOpusSdp(answerSdp.description))
                        peerConnection?.setLocalDescription(SimpleSdpObserver(), tuned)
                        onLocalAnswer(tuned.description)
                    }
                }, constraints)
            }
        }, offer)
    }

    fun handleRemoteAnswer(remoteSdp: String) {
        val answer = SessionDescription(SessionDescription.Type.ANSWER, tuneOpusSdp(remoteSdp))
        peerConnection?.setRemoteDescription(SimpleSdpObserver(), answer)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, sdp: String) {
        peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, sdp))
    }

    fun setMicTransmitting(transmitting: Boolean) {
        if (transmitting) {
            activateSmartAudioRouting()
            localAudioTrack?.setEnabled(true)
        } else {
            localAudioTrack?.setEnabled(false)
        }
    }

    fun activateSmartAudioRouting() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val btDevice = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                val wiredDevice = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                val speakerDevice = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }

                when {
                    btDevice != null -> audioManager.setCommunicationDevice(btDevice)
                    wiredDevice != null -> audioManager.setCommunicationDevice(wiredDevice)
                    speakerDevice != null -> audioManager.setCommunicationDevice(speakerDevice)
                }
            } else {
                val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                val hasBt = outputs.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                }
                val hasWired = outputs.any {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }

                @Suppress("DEPRECATION")
                when {
                    hasBt -> {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                    hasWired -> {
                        audioManager.isBluetoothScoOn = false
                        audioManager.stopBluetoothSco()
                        audioManager.isSpeakerphoneOn = false
                    }
                    else -> {
                        audioManager.isBluetoothScoOn = false
                        audioManager.stopBluetoothSco()
                        audioManager.isSpeakerphoneOn = true
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun releaseAudioRouting() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                run {
                    audioManager.isBluetoothScoOn = false
                    audioManager.stopBluetoothSco()
                    audioManager.isSpeakerphoneOn = false
                }
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        }
    }

    private fun tuneOpusSdp(rawSdp: String): String {
        val bitrate = if (lowSignalMode) 6000 else 16000
        val lineBreak = "\r\n"
        val lines = rawSdp.split(lineBreak).toMutableList()
        var opusPayload: String? = null

        for (line in lines) {
            if (line.startsWith("a=rtpmap:") && line.contains("opus/48000", ignoreCase = true)) {
                opusPayload = line.substringAfter("a=rtpmap:").substringBefore(" ")
                break
            }
        }
        if (opusPayload == null) return rawSdp

        val fmtpPrefix = "a=fmtp:$opusPayload "
        val extraParams = "maxaveragebitrate=$bitrate;usedtx=1;useinbandfec=1;stereo=0;sprop-stereo=0;cbr=0"
        var replaced = false

        for (i in lines.indices) {
            if (lines[i].startsWith(fmtpPrefix)) {
                lines[i] = "$fmtpPrefix$extraParams"
                replaced = true
                break
            }
        }
        if (!replaced) {
            val rtpIndex = lines.indexOfFirst { it.startsWith("a=rtpmap:$opusPayload ") }
            if (rtpIndex >= 0) {
                lines.add(rtpIndex + 1, "$fmtpPrefix$extraParams")
            }
        }
        return lines.joinToString(lineBreak)
    }

    fun closePeerConnection() {
        localAudioTrack?.setEnabled(false)
        try {
            peerConnection?.close()
        } catch (_: Exception) {
        }
        peerConnection = null
        releaseAudioRouting()
        _connectionState.value = "Listo"
    }

    fun releaseAll() {
        closePeerConnection()
        try {
            localAudioTrack?.dispose()
            audioSource?.dispose()
            factory?.dispose()
            audioDeviceModule?.release()
        } catch (_: Exception) {
        }
        localAudioTrack = null
        audioSource = null
        factory = null
        audioDeviceModule = null
        initialized = false
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
