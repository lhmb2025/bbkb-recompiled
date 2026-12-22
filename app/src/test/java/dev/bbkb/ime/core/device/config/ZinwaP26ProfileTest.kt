package dev.bbkb.ime.core.device.config

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import dev.bbkb.ime.core.device.config.parser.DeviceInputMappingParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The Zinwa P26 profile: selected by the P26's Build ids alone, with a three-row keypad. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class ZinwaP26ProfileTest {

    private lateinit var context: Context

    private val saved = listOf("BRAND", "DEVICE", "MODEL").associateWith {
        ReflectionHelpers.getStaticField<String>(Build::class.java, it)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() = saved.forEach { (field, value) ->
        ReflectionHelpers.setStaticField(Build::class.java, field, value)
    }

    private fun build(brand: String, device: String, model: String) {
        ReflectionHelpers.setStaticField(Build::class.java, "BRAND", brand)
        ReflectionHelpers.setStaticField(Build::class.java, "DEVICE", device)
        ReflectionHelpers.setStaticField(Build::class.java, "MODEL", model)
    }

    /** Every preloaded profile matching this phone with a keyboard of an unlisted name. */
    private fun matching() = CustomDeviceConfigManager.getInstance(context).availableConfigs
        .filter { it.type == CustomDeviceConfigManager.ConfigType.PRELOADED }
        .mapNotNull { info ->
            DeviceInputMappingParser.parseConfigFromXmlResource(context, info.resourceId)
                .findMappingForDevice("some-keypad")?.let { info.path to it }
        }

    @Test
    fun theP26_selectsOnlyItsOwnProfile() {
        build("Xelex", "P26", "Zinwa P26")
        val (path, mapping) = matching().single()
        assertEquals("device_config_p26", path)
        assertEquals("3row", mapping.keypadType)
        assertNull(mapping.keypadLayout)
        assertEquals(listOf("qwerty", "qwertz", "azerty"), mapping.keypadLayoutOptions)
    }

    @Test
    fun anotherXelexPhone_doesNotSelectIt() {
        build("Xelex", "Q25", "Zinwa Q25")
        assertEquals(emptyList<String>(), matching().map { it.first })
    }
}
