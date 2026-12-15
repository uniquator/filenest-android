package me.uq.filenest

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.p2p.*
import android.os.Build
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@SuppressLint("MissingPermission")
class WifiDirectManager(private val context: Context) : WifiP2pManager.PeerListListener, WifiP2pManager.ConnectionInfoListener {

    private val wifiP2pManager: WifiP2pManager? = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null

    private val _peers = MutableStateFlow<List<WifiP2pDevice>>(emptyList())
    val peers: StateFlow<List<WifiP2pDevice>> = _peers.asStateFlow()

    private val _connectionInfo = MutableStateFlow<WifiP2pInfo?>(null)
    val connectionInfo: StateFlow<WifiP2pInfo?> = _connectionInfo.asStateFlow()

    private val _deviceName = MutableStateFlow(NearbyShareUtils.generateDeviceName())
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    init {
        channel = wifiP2pManager?.initialize(context, Looper.getMainLooper(), null)
    }

    fun register() {
        if (receiver != null || wifiP2pManager == null || channel == null) return
        
        val intentFilter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }

        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                        _isEnabled.value = (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED)
                    }
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        wifiP2pManager.requestPeers(channel, this@WifiDirectManager)
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        @Suppress("DEPRECATION")
                        val networkInfo = intent.getParcelableExtra<NetworkInfo>(WifiP2pManager.EXTRA_NETWORK_INFO)
                        if (networkInfo?.isConnected == true) {
                            wifiP2pManager.requestConnectionInfo(channel, this@WifiDirectManager)
                        } else {
                            _connectionInfo.value = null
                        }
                    }
                    WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                        }
                        device?.deviceName?.let { name ->
                            if (name.isNotEmpty()) {
                                _deviceName.value = name
                            }
                        }
                    }
                }
            }
        }

        context.registerReceiver(receiver, intentFilter)
    }

    fun unregister() {
        receiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            receiver = null
        }
    }

    fun startDiscovery(onSuccess: (() -> Unit)? = null, onFailure: ((String) -> Unit)? = null) {
        val mgr = wifiP2pManager ?: run {
            onFailure?.invoke("Wi-Fi Direct not supported on this device")
            return
        }
        val ch = channel ?: run {
            onFailure?.invoke("Wi-Fi Direct channel initialization failed")
            return
        }

        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onSuccess?.invoke()
            }

            override fun onFailure(reasonCode: Int) {
                val err = when (reasonCode) {
                    WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported"
                    WifiP2pManager.BUSY -> "Wi-Fi Direct system busy"
                    WifiP2pManager.ERROR -> "Internal Wi-Fi Direct error"
                    else -> "Peer discovery failed (code $reasonCode)"
                }
                onFailure?.invoke(err)
            }
        })
    }

    fun stopDiscovery() {
        wifiP2pManager?.stopPeerDiscovery(channel, null)
    }

    fun connect(deviceAddress: String, onSuccess: () -> Unit, onFailure: (String) -> Unit) {
        val mgr = wifiP2pManager ?: return onFailure("Wi-Fi Direct not supported")
        val ch = channel ?: return onFailure("Wi-Fi Direct channel error")

        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }

        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onSuccess()
            }

            override fun onFailure(reason: Int) {
                onFailure("Connection failed: Code $reason")
            }
        })
    }

    fun disconnect() {
        val mgr = wifiP2pManager ?: return
        val ch = channel ?: return

        mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {}
            override fun onFailure(reason: Int) {}
        })
        _connectionInfo.value = null
    }

    override fun onPeersAvailable(peerList: WifiP2pDeviceList?) {
        val freshList = peerList?.deviceList?.toList() ?: emptyList()
        _peers.value = freshList
    }

    override fun onConnectionInfoAvailable(info: WifiP2pInfo?) {
        _connectionInfo.value = info
    }
}
