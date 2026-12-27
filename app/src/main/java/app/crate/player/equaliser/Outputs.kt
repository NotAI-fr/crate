package app.crate.player.equaliser

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** How loud music is, in the steps that the phone has for it. */
data class Volume(val now: Int, val most: Int)

/** Knows what music is heard from and how loud, and can change both. */
class Outputs(private val context: Context, private val scope: CoroutineScope) {
    private val audio = context.getSystemService(AudioManager::class.java)

    private val _current = MutableStateFlow(find())
    val current: StateFlow<Output> = _current.asStateFlow()

    private val _volume = MutableStateFlow(readVolume())

    /** Null when something else decides that, as with some televisions. */
    val volume: StateFlow<Volume?> = _volume.asStateFlow()

    private var looking: Job? = null

    init {
        audio.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = look()
                override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = look()
            },
            null,
        )
        // Android also says it when music moves between two that were connected already.
        val changes = IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply { addAction("android.media.STREAM_DEVICES_CHANGED_ACTION") }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = look()
            },
            changes,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun look() {
        _current.value = find()
        _volume.value = readVolume()
        // The music itself can move a moment after Android says so.
        looking?.cancel()
        looking = scope.launch {
            delay(1000)
            _current.value = find()
            _volume.value = readVolume()
        }
    }

    private fun readVolume() = if (audio.isVolumeFixed) null else {
        Volume(audio.getStreamVolume(AudioManager.STREAM_MUSIC), audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
    }

    fun setVolume(step: Int) {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
        _volume.value = readVolume()
    }

    private fun find(): Output {
        val connected = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val used = if (Build.VERSION.SDK_INT >= 33) {
            audio.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).firstOrNull()
        } else {
            null
        }
        return (used ?: connected.minByOrNull { OutputKind.entries.size - it.kind.ordinal.let { kind -> if (kind == OutputKind.Other.ordinal) -1 else kind } })?.let(::outputOf) ?: Output.speaker
    }

    /** Opens Android's own list of what can play. */
    fun choose() {
        val shown = if (Build.VERSION.SDK_INT >= 34) {
            MediaRouter2.getInstance(context).showSystemOutputSwitcher()
        } else {
            val ask = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").setPackage("com.android.systemui").putExtra("package_name", context.packageName)
            val answered = context.packageManager.queryBroadcastReceivers(ask, 0).isNotEmpty()
            if (answered) context.sendBroadcast(ask)
            answered
        }
        if (!shown) context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private val AudioDeviceInfo.kind
    get() = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID ->
            OutputKind.Bluetooth
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG -> OutputKind.Wired
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputKind.Usb
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> OutputKind.Speaker
        else -> OutputKind.Other
    }

private fun outputOf(device: AudioDeviceInfo): Output {
    val name = device.productName?.toString()?.trim().orEmpty()
    return when (val kind = device.kind) {
        OutputKind.Speaker -> Output.speaker
        OutputKind.Wired -> Output.wired
        OutputKind.Usb -> Output(kind, name.removePrefix("USB-Audio - ").ifEmpty { "USB earphones" })
        OutputKind.Bluetooth -> Output(kind, name.ifEmpty { "Bluetooth" })
        OutputKind.Other -> Output(kind, name.ifEmpty { "Other device" })
    }
}
