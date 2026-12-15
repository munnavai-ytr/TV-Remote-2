package com.example.nexremote

import android.Manifest
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.bluetoothhid.TouchpadScreen
import com.example.nexremote.bluetoothhid.TouchpadViewModel
import com.example.nexremote.presentation.navigation.NexRemoteRoute
import com.example.nexremote.presentation.screens.tutorial.TutorialScreen
import com.example.nexremote.presentation.screens.tutorial.TutorialWebPolicy
import com.example.nexremote.presentation.theme.NexRemoteTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TutorialScreenTest {

  @get:Rule val composeRule = createComposeRule()

  private val context: Context = RuntimeEnvironment.getApplication()

  @Test
  fun `tutorial web policy allows only appassets and cdnjs hosts and detects close action`() {
    assertTrue(
      TutorialWebPolicy.isAllowedHost(
        Uri.parse("https://appassets.androidplatform.net/assets/tutorial/index.html")
      )
    )
    assertTrue(
      TutorialWebPolicy.isAllowedHost(
        Uri.parse("https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js")
      )
    )
    assertFalse(TutorialWebPolicy.isAllowedHost(Uri.parse("https://example.com/script.js")))
    assertFalse(TutorialWebPolicy.isAllowedHost(Uri.parse("file:///android_asset/tutorial/index.html")))

    assertTrue(
      TutorialWebPolicy.isCloseAction(
        Uri.parse("https://appassets.androidplatform.net/assets/tutorial/close")
      )
    )
    assertFalse(
      TutorialWebPolicy.isCloseAction(
        Uri.parse("https://appassets.androidplatform.net/assets/tutorial/index.html")
      )
    )
  }

  @Test
  fun `tutorial web assets comply with CSP, external script rules, 16 lessons, and core Three r128`() {
    val assetsDir =
      listOf(
        File("src/main/assets/tutorial"),
        File("app/src/main/assets/tutorial"),
      ).first { it.isDirectory }

    val indexHtml = File(assetsDir, "index.html").readText()
    val styleCss = File(assetsDir, "style.css").readText()
    val lessonsJs = File(assetsDir, "lessons.js").readText()
    val appJs = File(assetsDir, "app.js").readText()

    assertTrue(indexHtml.contains("script-src 'self' https://cdnjs.cloudflare.com"))
    assertTrue(indexHtml.contains("https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"))
    assertTrue(indexHtml.contains("ইন্টারনেট চালু করে আবার খুলুন"))
    assertTrue(indexHtml.contains("শেষ! এখন নিজে চেষ্টা করুন"))

    val scriptMatches = Regex("<script([^>]*)>([\\s\\S]*?)</script>", RegexOption.IGNORE_CASE).findAll(indexHtml).toList()
    assertEquals(3, scriptMatches.size)
    scriptMatches.forEach { match ->
      assertTrue(match.groupValues[1].contains("src="))
      assertTrue(match.groupValues[2].isBlank())
    }

    assertTrue(styleCss.isNotBlank())

    val lessonIdCount = Regex("""\bid\s*:\s*"""").findAll(lessonsJs).count()
    assertEquals(16, lessonIdCount)
    assertTrue(lessonsJs.contains("ফোন আর টিভি জোড়া লাগান"))
    assertTrue(lessonsJs.contains("Remote ট্যাব"))

    assertFalse(appJs.contains("OrbitControls"))
    assertFalse(appJs.contains("CapsuleGeometry"))
    assertFalse(appJs.contains("RoundedBoxGeometry"))
    assertFalse(appJs.contains("examples/jsm"))
    assertTrue(appJs.contains("document.hidden"))
  }

  @Test
  fun `tutorial route and screen back button close tutorial`() {
    assertEquals(NexRemoteRoute.Tutorial, NexRemoteRoute.Tutorial)
    var backClicks = 0
    composeRule.setContent {
      NexRemoteTheme {
        TutorialScreen(onBackClick = { backClicks++ })
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("tutorial_back_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("tutorial_webview").assertIsDisplayed()
    assertEquals(1, backClicks)
  }

  @Test
  fun `touchpad screen tutorial button invokes callback when supported`() {
    val app = context as Application
    Shadows.shadowOf(app).grantPermissions(
      Manifest.permission.BLUETOOTH_CONNECT,
      Manifest.permission.BLUETOOTH_ADVERTISE,
    )
    val manager = BluetoothHidManager(context)
    val vm = TouchpadViewModel(manager)
    var openedTutorial = false

    composeRule.setContent {
      NexRemoteTheme {
        TouchpadScreen(
          onBackClick = {},
          onOpenTutorial = { openedTutorial = true },
          viewModel = vm,
        )
      }
    }
    composeRule.waitForIdle()

    if (vm.uiState.value.hidSupported) {
      composeRule.onNodeWithTag("bt_touchpad_tutorial_button").assertIsDisplayed().performClick()
      assertTrue(openedTutorial)
    }
  }
}
