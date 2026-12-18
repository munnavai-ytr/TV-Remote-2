package com.example.nexremote.drivers

import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.bluetoothhid.HidConnectionState
import com.example.nexremote.bluetoothhid.HidDescriptors
import com.example.nexremote.bluetoothhid.HidKeyMap
import com.example.nexremote.core.common.CrashReportStore
import com.example.nexremote.domain.driver.TvPairingDriver
import com.example.nexremote.domain.driver.TvRemoteDriver
import com.example.nexremote.domain.model.CapabilityStatus
import com.example.nexremote.domain.model.CommandResult
import com.example.nexremote.domain.model.ConnectionState
import com.example.nexremote.domain.model.DeviceCapability
import com.example.nexremote.domain.model.DeviceType
import com.example.nexremote.domain.model.KeyAction
import com.example.nexremote.domain.model.ProtocolType
import com.example.nexremote.domain.model.RemoteCommand
import com.example.nexremote.domain.model.RemoteKey
import com.example.nexremote.domain.model.TvDevice
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
class BluetoothHidRemoteDriver @Inject constructor(
  private val bluetoothHidManager: BluetoothHidManager,
) : TvRemoteDriver {

  companion object {
    val CAPABILITIES: Set<DeviceCapability> =
      setOf(
        DeviceCapability.DPAD_NAVIGATION,
        DeviceCapability.VOLUME_CONTROL,
        DeviceCapability.POWER_CONTROL,
        DeviceCapability.TEXT_INPUT,
        DeviceCapability.MEDIA_PLAYBACK,
      )

    fun savedDeviceIdForAddress(address: String): String =
      "bt_${address.replace(":", "").lowercase()}"
  }

  override val protocol: ProtocolType = ProtocolType.BLUETOOTH_HID
  override val supportedDeviceTypes: Set<DeviceType> = setOf(DeviceType.ANDROID_TV_BOX)
  override val supportedCapabilities: Set<DeviceCapability> = CAPABILITIES
  override val isProtocolImplemented: Boolean = true
  override val pairingDriver: TvPairingDriver? = null

  private val scope =
    CoroutineScope(
      SupervisorJob() +
        Dispatchers.IO +
        CrashReportStore.coroutineExceptionHandler("BluetoothHidRemoteDriver"),
    )
  private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
  override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

  @Volatile private var activeTargetDevice: TvDevice? = null
  private var longPressRepeatJob: Job? = null

  init {
    scope.launch {
      bluetoothHidManager.connectionState.collect { hidState ->
        try {
          val target = activeTargetDevice ?: return@collect
          when (hidState) {
            HidConnectionState.CONNECTED -> {
              _connectionState.value = ConnectionState.Connected(target, supportedCapabilities)
            }
            HidConnectionState.CONNECTING -> {
              _connectionState.value = ConnectionState.Connecting(target)
            }
            HidConnectionState.DISCONNECTED -> {
              longPressRepeatJob?.cancel()
              longPressRepeatJob = null
              if (_connectionState.value !is ConnectionState.Error &&
                _connectionState.value !is ConnectionState.Unsupported
              ) {
                _connectionState.value = ConnectionState.Disconnected
              }
            }
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          CrashReportStore.recordHandledError("BluetoothHidRemoteDriver.collector", t)
        }
      }
    }
  }

  override fun capabilityMatrix(): List<CapabilityStatus> =
    DeviceCapability.entries.map { cap ->
      CapabilityStatus(
        capability = cap,
        isSupported = cap in supportedCapabilities,
        note =
          if (cap in supportedCapabilities) "Supported over Bluetooth HID"
          else "Not supported over Bluetooth HID",
      )
    }

  override suspend fun connect(device: TvDevice): ConnectionState {
    activeTargetDevice = device
    bluetoothHidManager.refreshEnvironmentState()

    if (!bluetoothHidManager.hidSupported.value) {
      val unsupported =
        ConnectionState.Unsupported(
          device,
          "This phone does not support Bluetooth mouse/keyboard mode",
        )
      _connectionState.value = unsupported
      return unsupported
    }

    if (!bluetoothHidManager.hasConnectPermission()) {
      val err = ConnectionState.Error(device, "Bluetooth permission is required to connect.")
      _connectionState.value = err
      return err
    }

    val address =
      device.bluetoothAddress?.takeIf { it.isNotBlank() }
        ?: bluetoothHidManager.lastConnectedDeviceAddress()
    if (address.isNullOrBlank()) {
      val err = ConnectionState.Error(device, "No Bluetooth address saved for this device.")
      _connectionState.value = err
      return err
    }

    if (bluetoothHidManager.connectionState.value == HidConnectionState.CONNECTED &&
      bluetoothHidManager.connectedDeviceAddress.value == address
    ) {
      val connected = ConnectionState.Connected(device, supportedCapabilities)
      _connectionState.value = connected
      return connected
    }

    if (!bluetoothHidManager.bluetoothEnabled.value) {
      val err = ConnectionState.Error(device, "Turn on Bluetooth to connect to ${device.name}.")
      _connectionState.value = err
      return err
    }

    _connectionState.value = ConnectionState.Connecting(device)
    bluetoothHidManager.startSession()
    bluetoothHidManager.connectToDevice(address)

    val reachedConnected =
      withTimeoutOrNull(10_000L) {
        bluetoothHidManager.connectionState.first {
          it == HidConnectionState.CONNECTED ||
            (it == HidConnectionState.DISCONNECTED && bluetoothHidManager.errorMessage.value != null)
        }
      }

    return if (reachedConnected == HidConnectionState.CONNECTED ||
      bluetoothHidManager.connectionState.value == HidConnectionState.CONNECTED
    ) {
      val connected = ConnectionState.Connected(device, supportedCapabilities)
      _connectionState.value = connected
      connected
    } else {
      val reason =
        bluetoothHidManager.errorMessage.value
          ?: "Could not connect to ${device.name} over Bluetooth HID."
      val err = ConnectionState.Error(device, reason)
      _connectionState.value = err
      err
    }
  }

  override suspend fun disconnect() {
    longPressRepeatJob?.cancel()
    longPressRepeatJob = null
    activeTargetDevice = null
    bluetoothHidManager.disconnectActiveDevice()
    _connectionState.value = ConnectionState.Disconnected
  }

  override suspend fun sendCommand(command: RemoteCommand): CommandResult {
    if (bluetoothHidManager.connectionState.value != HidConnectionState.CONNECTED) {
      return CommandResult.NotConnected
    }

    return when (command) {
      is RemoteCommand.KeyPress -> handleKeyPress(command)
      is RemoteCommand.TextInput -> sendText(command.text)
      is RemoteCommand.ClearText -> CommandResult.Success
      else ->
        CommandResult.Unsupported(
          command,
          "Command not supported over Bluetooth HID",
        )
    }
  }

  private fun handleKeyPress(command: RemoteCommand.KeyPress): CommandResult {
    val key = command.key
    val action = command.action

    if (key == RemoteKey.POWER) {
      if (action != KeyAction.END_LONG) {
        bluetoothHidManager.sendPowerDown()
      }
      return CommandResult.Success
    }

    val keyboardKey = mapKeyboardKey(key)
    if (keyboardKey != null) {
      when (action) {
        KeyAction.SHORT -> {
          longPressRepeatJob?.cancel()
          bluetoothHidManager.sendKeyPress(HidKeyMap.MOD_NONE, keyboardKey)
        }
        KeyAction.START_LONG -> {
          longPressRepeatJob?.cancel()
          bluetoothHidManager.sendKeyDown(HidKeyMap.MOD_NONE, keyboardKey)
        }
        KeyAction.END_LONG -> {
          longPressRepeatJob?.cancel()
          bluetoothHidManager.sendKeyRelease()
        }
      }
      return CommandResult.Success
    }

    val consumerUsage = mapConsumerUsage(key)
    if (consumerUsage != null) {
      when (action) {
        KeyAction.SHORT -> {
          longPressRepeatJob?.cancel()
          bluetoothHidManager.sendConsumerKey(consumerUsage)
        }
        KeyAction.START_LONG -> {
          longPressRepeatJob?.cancel()
          longPressRepeatJob =
            scope.launch {
              try {
                while (bluetoothHidManager.connectionState.value == HidConnectionState.CONNECTED) {
                  bluetoothHidManager.sendConsumerRepeatStep(consumerUsage)
                  delay(200L)
                }
              } catch (ce: CancellationException) {
                throw ce
              } catch (t: Throwable) {
                CrashReportStore.recordHandledError("BluetoothHidRemoteDriver.repeat", t)
              }
            }
        }
        KeyAction.END_LONG -> {
          longPressRepeatJob?.cancel()
          longPressRepeatJob = null
        }
      }
      return CommandResult.Success
    }

    return CommandResult.Unsupported(command, "${key.displayName} is not supported over Bluetooth HID")
  }

  override suspend fun sendText(text: String): CommandResult {
    if (bluetoothHidManager.connectionState.value != HidConnectionState.CONNECTED) {
      return CommandResult.NotConnected
    }
    if (text.isEmpty()) return CommandResult.Success

    for (ch in text) {
      val stroke = HidKeyMap.mapChar(ch) ?: continue
      bluetoothHidManager.sendKeyPress(stroke.modifier, stroke.keyCode)
      delay(18L)
    }
    return CommandResult.Success
  }

  internal fun mapKeyboardKey(key: RemoteKey): Byte? =
    when (key) {
      RemoteKey.UP -> HidKeyMap.KEY_UP_ARROW
      RemoteKey.DOWN -> HidKeyMap.KEY_DOWN_ARROW
      RemoteKey.LEFT -> HidKeyMap.KEY_LEFT_ARROW
      RemoteKey.RIGHT -> HidKeyMap.KEY_RIGHT_ARROW
      RemoteKey.OK,
      RemoteKey.ENTER -> HidKeyMap.KEY_ENTER
      RemoteKey.BACKSPACE -> HidKeyMap.KEY_BACKSPACE
      else -> null
    }

  internal fun mapConsumerUsage(key: RemoteKey): Int? =
    when (key) {
      RemoteKey.BACK -> HidDescriptors.CONSUMER_USAGE_BACK
      RemoteKey.HOME -> HidDescriptors.CONSUMER_USAGE_HOME
      RemoteKey.MENU -> HidDescriptors.CONSUMER_USAGE_MENU
      RemoteKey.VOLUME_UP -> HidDescriptors.CONSUMER_USAGE_VOLUME_UP
      RemoteKey.VOLUME_DOWN -> HidDescriptors.CONSUMER_USAGE_VOLUME_DOWN
      RemoteKey.MUTE -> HidDescriptors.CONSUMER_USAGE_MUTE
      RemoteKey.PLAY -> HidDescriptors.CONSUMER_USAGE_PLAY
      RemoteKey.PAUSE -> HidDescriptors.CONSUMER_USAGE_PAUSE
      RemoteKey.PLAY_PAUSE -> HidDescriptors.CONSUMER_USAGE_PLAY_PAUSE
      RemoteKey.STOP -> HidDescriptors.CONSUMER_USAGE_STOP
      RemoteKey.REWIND -> HidDescriptors.CONSUMER_USAGE_REWIND
      RemoteKey.FAST_FORWARD -> HidDescriptors.CONSUMER_USAGE_FAST_FORWARD
      RemoteKey.CHANNEL_UP -> HidDescriptors.CONSUMER_USAGE_CHANNEL_UP
      RemoteKey.CHANNEL_DOWN -> HidDescriptors.CONSUMER_USAGE_CHANNEL_DOWN
      else -> null
    }
}
