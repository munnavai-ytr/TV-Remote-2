package com.example.nexremote.presentation.guide

import com.example.nexremote.presentation.navigation.NexRemoteRoute

object GuideTargets {
  const val HOME_BT_CHIP = "home_bluetooth_status_chip"
  const val HOME_TOUCHPAD_BUTTON = "home_bluetooth_touchpad_button"
  const val HOME_TUTORIAL_CARD = "home_tutorial_card"

  const val TOUCHPAD_STATUS_PILL = "bt_touchpad_status_pill"
  const val TOUCHPAD_SURFACE = "bt_touchpad_surface"
  const val TOUCHPAD_SCROLL_STRIP = "bt_touchpad_scroll_strip"
  const val TOUCHPAD_DOCK_BACK = "bt_dock_back"
  const val TOUCHPAD_DOCK_HOME = "bt_dock_home"
  const val TOUCHPAD_DOCK_VOL_DOWN = "bt_dock_vol_down"
  const val TOUCHPAD_DOCK_VOL_UP = "bt_dock_vol_up"
  const val TOUCHPAD_DOCK_MUTE = "bt_dock_mute"
  const val TOUCHPAD_DOCK_PLAY_PAUSE = "bt_dock_play_pause"
  const val TOUCHPAD_DOCK_MORE = "bt_dock_more"
  const val TOUCHPAD_DOCK_KEYBOARD = "bt_touchpad_mode_toggle"
  const val TOUCHPAD_TUTORIAL_ICON = "bt_touchpad_tutorial_button"

  const val TAB_REMOTE = "nav_tab_remote"
  const val TAB_DEVICES = "nav_tab_devices"
  const val TAB_SETTINGS = "nav_tab_settings"
}

data class GuideStep(
  val number: Int,
  val title: String,
  val message: String,
  val route: NexRemoteRoute? = null,
  val targetKeys: List<String> = emptyList(),
)

data class GuideUiState(
  val isVisible: Boolean = false,
  val currentStepIndex: Int = 0,
  val totalSteps: Int = NexRemoteGuideSteps.all.size,
  val lastMoveForward: Boolean = true,
  val returnHomeToken: Long = 0L,
) {
  val currentStep: GuideStep?
    get() = NexRemoteGuideSteps.all.getOrNull(currentStepIndex)

  val isFirstStep: Boolean
    get() = currentStepIndex <= 0

  val isLastStep: Boolean
    get() = currentStepIndex >= totalSteps - 1
}

object NexRemoteGuideSteps {
  val all: List<GuideStep> =
    listOf(
      GuideStep(
        number = 1,
        title = "স্বাগতম",
        message = "স্বাগতম! ১ মিনিটে শিখে নিন কীভাবে ফোনকে টিভির টাচপ্যাড আর রিমোট বানাবেন।",
        route = NexRemoteRoute.Home,
      ),
      GuideStep(
        number = 2,
        title = "ব্লুটুথ স্ট্যাটাস",
        message = "এখানে ব্লুটুথ কানেকশনের অবস্থা দেখা যায়। সবুজ মানে টিভির সাথে কানেক্টেড।",
        route = NexRemoteRoute.Home,
        targetKeys = listOf(GuideTargets.HOME_BT_CHIP),
      ),
      GuideStep(
        number = 3,
        title = "টাচপ্যাড খুলুন",
        message = "এখান থেকে টাচপ্যাড খোলে।",
        route = NexRemoteRoute.Home,
        targetKeys = listOf(GuideTargets.HOME_TOUCHPAD_BUTTON),
      ),
      GuideStep(
        number = 4,
        title = "৩D টিউটোরিয়াল",
        message = "এখানে ৩D টিউটোরিয়াল আছে। যেকোনো সময় দেখতে পারবেন।",
        route = NexRemoteRoute.Home,
        targetKeys = listOf(GuideTargets.HOME_TUTORIAL_CARD),
      ),
      GuideStep(
        number = 5,
        title = "টিভির সাথে পেয়ারিং",
        message = "প্রথমে এখানে চেপে টিভির সাথে পেয়ার করুন। 'Make phone visible' চেপে টিভিতে Add accessory থেকে ফোনটা বেছে নিন।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_STATUS_PILL),
      ),
      GuideStep(
        number = 6,
        title = "টাচপ্যাড জেসচার",
        message = "পুরো খালি জায়গাটাই আপনার টাচপ্যাড। এক আঙুলে কার্সর নাড়ান, ট্যাপ করলে ক্লিক, দুই আঙুলে স্ক্রল, দুই আঙুলে ট্যাপ করলে রাইট ক্লিক (Back)।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_SURFACE),
      ),
      GuideStep(
        number = 7,
        title = "স্ক্রল পট্টি",
        message = "ডানের এই পট্টিতে এক আঙুল ওঠানামা করালেও স্ক্রল হয়।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_SCROLL_STRIP),
      ),
      GuideStep(
        number = 8,
        title = "Back ও Home বাটন",
        message = "Back পিছনে যায়, Home/Exit হোম স্ক্রিনে নিয়ে যায়।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_DOCK_BACK, GuideTargets.TOUCHPAD_DOCK_HOME),
      ),
      GuideStep(
        number = 9,
        title = "ভলিউম, Mute ও Play",
        message = "ভলিউম কমান-বাড়ান, Mute করুন, ভিডিও Play/Pause করুন। ভলিউম বাটন ধরে রাখলে বারবার চলে।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys =
          listOf(
            GuideTargets.TOUCHPAD_DOCK_VOL_DOWN,
            GuideTargets.TOUCHPAD_DOCK_VOL_UP,
            GuideTargets.TOUCHPAD_DOCK_MUTE,
            GuideTargets.TOUCHPAD_DOCK_PLAY_PAUSE,
          ),
      ),
      GuideStep(
        number = 10,
        title = "আরও বাটন (More)",
        message = "আরও বাটন: তীর, OK, মিডিয়া, Channel, Menu, Power।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_DOCK_MORE),
      ),
      GuideStep(
        number = 11,
        title = "কিবোর্ড মোড",
        message = "এটা চাপলে টাইপ মোড, আবার চাপলে টাচপ্যাড মোড। দুটো একসাথে চলে না। বাংলা টাইপ হয় না, শুধু ইংরেজি।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_DOCK_KEYBOARD),
      ),
      GuideStep(
        number = 12,
        title = "সাহায্য ও টিউটোরিয়াল",
        message = "বুঝতে অসুবিধা হলে এখানে চেপে ৩D টিউটোরিয়াল দেখুন।",
        route = NexRemoteRoute.BluetoothTouchpad,
        targetKeys = listOf(GuideTargets.TOUCHPAD_TUTORIAL_ICON),
      ),
      GuideStep(
        number = 13,
        title = "Remote ট্যাব",
        message = "এখানকার সব বাটনও ব্লুটুথে কাজ করে।",
        route = NexRemoteRoute.Remote,
        targetKeys = listOf(GuideTargets.TAB_REMOTE),
      ),
      GuideStep(
        number = 14,
        title = "Devices ট্যাব",
        message = "আপনার সেভ করা টিভি আর box এখানে থাকে।",
        route = NexRemoteRoute.Devices,
        targetKeys = listOf(GuideTargets.TAB_DEVICES),
      ),
      GuideStep(
        number = 15,
        title = "Settings ট্যাব",
        message = "অ্যাপের সেটিংস এখানে।",
        route = NexRemoteRoute.Settings,
        targetKeys = listOf(GuideTargets.TAB_SETTINGS),
      ),
      GuideStep(
        number = 16,
        title = "সব শেষ!",
        message = "সব শেষ! এখন নিজে চেষ্টা করুন। শুভ ব্যবহার।",
        route = NexRemoteRoute.Home,
      ),
    )
}
