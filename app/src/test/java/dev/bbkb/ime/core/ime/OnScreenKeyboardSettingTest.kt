package dev.bbkb.ime.core.ime

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.bbkb.ime.R
import dev.bbkb.ime.core.device.config.model.DeviceInputMapping
import dev.bbkb.ime.core.device.config.model.DeviceQuirk
import dev.bbkb.ime.core.device.config.parser.DeviceInputMappingParser
import dev.bbkb.ime.core.device.profile.DeviceProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The Titan 2 Elite's Android 17 firmware needs "Use on-screen keyboard" on for the bar alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class OnScreenKeyboardSettingTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    @After
    fun reset() {
        OnScreenKeyboardSetting.resetForTest()
    }

    private fun configsWithQuirk(sdk: Int): Set<String> {
        val real = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
        try {
            return R.xml::class.java.fields.filter { it.name.startsWith("device_config_") }.filter { field ->
                DeviceInputMappingParser.parseConfigFromXmlResource(context, field.getInt(null)).mappings
                    .any { m: DeviceInputMapping -> m.hasQuirk(DeviceQuirk.INSETS_NEED_ON_SCREEN_SETTING) }
            }.map { it.name }.toSet()
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", real)
        }
    }

    private fun onPhone(needsSetting: Boolean, body: () -> Unit) {
        val profile = Mockito.mock(DeviceProfile::class.java)
        Mockito.`when`(profile.hasQuirk(DeviceQuirk.INSETS_NEED_ON_SCREEN_SETTING)).thenReturn(needsSetting)
        Mockito.mockStatic(DeviceProfile::class.java).use {
            it.`when`<DeviceProfile> { DeviceProfile.current() }.thenReturn(profile)
            body()
        }
    }

    private fun setting(value: Int) =
        Settings.Secure.putInt(context.contentResolver, OnScreenKeyboardSetting.KEY, value)

    @Test
    fun onlyTheTitan2EliteFromAndroid17() {
        assertEquals(emptySet<String>(), configsWithQuirk(36))
        assertEquals(setOf("device_config_titan2_elite"), configsWithQuirk(37))
    }

    @Test
    fun needed_isOffUntilTheSettingIsOn() = onPhone(needsSetting = true) {
        assertTrue("never set counts as off", OnScreenKeyboardSetting.isOffButNeeded(context))
        setting(1)
        assertFalse(OnScreenKeyboardSetting.isOffButNeeded(context))
    }

    @Test
    fun otherPhones_areNeverAsked() = onPhone(needsSetting = false) {
        setting(0)
        assertFalse(OnScreenKeyboardSetting.isOffButNeeded(context))
        assertFalse(OnScreenKeyboardSetting.takeReminder(context))
    }

    @Test
    fun theReminderShowsOnce() = onPhone(needsSetting = true) {
        setting(0)
        assertEquals(listOf(true, false, false), List(3) { OnScreenKeyboardSetting.takeReminder(context) })
    }

    @Test
    fun physicalKeysUnavailable_readsOnlyTheConfiguration() {
        setting(1)
        val config = Configuration().apply {
            keyboard = Configuration.KEYBOARD_QWERTY
            hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO
        }
        assertFalse("the setting alone is no request for the full keyboard",
            OnScreenKeyboardSetting.physicalKeysUnavailable(config))
        config.hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES
        assertTrue(OnScreenKeyboardSetting.physicalKeysUnavailable(config))
        config.hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO
        config.keyboard = Configuration.KEYBOARD_NOKEYS
        assertTrue(OnScreenKeyboardSetting.physicalKeysUnavailable(config))
    }
}
