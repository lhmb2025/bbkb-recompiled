package dev.bbkb.ime.core.device.state;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.view.InputDevice;
import android.view.KeyEvent;

import androidx.test.core.app.ApplicationProvider;

import dev.bbkb.ime.core.device.config.resolver.DeviceInputResolver;
import dev.bbkb.ime.core.device.detection.KeyEventDeviceClassifier;
import dev.bbkb.ime.core.device.profile.DeviceCapabilities;
import dev.bbkb.ime.core.device.profile.DeviceProfile;
import dev.bbkb.ime.core.settings.util.SettingsManager;
import dev.bbkb.ime.core.textinput.connection.EditorCapabilities;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Locale;

/**
 * The hardware Shift as words see it ({@link PhysicalKeyboardStateTracker#wordShiftMode()}): what
 * predictions and picked words take their capitals from, when its listener runs, and that a picked
 * word spends the Shift. Without the spend one Shift tap capitalized every pick that followed.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class WordShiftModeTest {

    private static final int SHIFT = KeyEvent.KEYCODE_SHIFT_LEFT;
    private static final int KEY_A = KeyEvent.KEYCODE_A;

    private PhysicalKeyboardStateTracker tracker;
    private int changes;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        SettingsManager.initialize(context);
        SettingsManager.getInstance().loadSettings(context, Locale.US,
                new EditorCapabilities(null, false, context.getPackageName(), Locale.US, false));
        DeviceProfile.installForTest(DeviceCapabilities.forShape(
                DeviceCapabilities.DetectedDeviceType.PKB,
                /* hasPhysicalKeyboard */ true, /* hasTouchKeypad */ false,
                /* isBlackBerryDevice */ false, "qwerty", "4row"));
        DeviceInputResolver.resetConfig();
        KeyEventDeviceClassifier.getInstance().clearCache();
        tracker = new PhysicalKeyboardStateTracker(null);
        changes = 0;
        tracker.setWordShiftListener(() -> changes++);
    }

    @After
    public void tearDown() {
        DeviceInputResolver.resetConfig();
        KeyEventDeviceClassifier.getInstance().clearCache();
        DeviceProfile.initialize(null);
    }

    private static KeyEvent event(int action, int keyCode, int repeat) {
        return new KeyEvent(0L, 0L, action, keyCode, repeat, /* metaState */ 0,
                /* deviceId */ 0, /* scanCode */ keyCode, /* flags */ 0,
                InputDevice.SOURCE_KEYBOARD);
    }

    private void down(int keyCode) {
        tracker.handleKeyDown(keyCode, event(KeyEvent.ACTION_DOWN, keyCode, 0));
    }

    private void up(int keyCode) {
        tracker.handleKeyUp(keyCode, event(KeyEvent.ACTION_UP, keyCode, 0));
    }

    private void tap(int keyCode) {
        down(keyCode);
        up(keyCode);
    }

    private void typeLetter(int keyCode) {
        down(keyCode);
        tracker.consumeModifiersAfterKey(keyCode, /* isPhysicalKeyboard */ true);
        up(keyCode);
    }

    @Test
    public void idle_isZero() {
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(0, changes);
    }

    @Test
    public void heldShift_isOne_fromThePress() {
        down(SHIFT);
        assertEquals(1, tracker.wordShiftMode());
        assertEquals(1, changes);
    }

    @Test
    public void tappedShift_staysOne_andTellsOnce() {
        tap(SHIFT);
        assertEquals(1, tracker.wordShiftMode());
        assertEquals(1, changes);
    }

    @Test
    public void heldShiftRepeats_tellNothingMore() {
        down(SHIFT);
        for (int repeat = 1; repeat <= 10; repeat++) {
            tracker.handleKeyDown(SHIFT, event(KeyEvent.ACTION_DOWN, SHIFT, repeat));
        }
        assertEquals(1, changes);
    }

    @Test
    public void tappedShift_isSpentByALetter() {
        tap(SHIFT);
        typeLetter(KEY_A);
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(2, changes);
    }

    @Test
    public void doubleTap_isCapsLock_andTellsOfTheLock() {
        tap(SHIFT);
        tap(SHIFT);
        assertEquals(3, tracker.wordShiftMode());
        // 0 -> 1 on the first press, 1 -> 0 on the second, 0 -> 3 when it is let go.
        assertEquals(3, changes);
    }

    @Test
    public void pick_spendsATappedShift() {
        tap(SHIFT);
        tracker.spendShiftOnPickedWord();
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(2, changes);
        // The picks after it find nothing left, and neither does the next letter.
        tracker.spendShiftOnPickedWord();
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(0, tracker.getModifierKeyMetaState() & KeyEvent.META_SHIFT_ON);
    }

    @Test
    public void pick_usesAHeldShift_andLettingGoLeavesNothing() {
        down(SHIFT);
        tracker.spendShiftOnPickedWord();
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(true, tracker.isShiftKeyConsumed());
        up(SHIFT);
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(true, tracker.isShiftReleased());
        assertEquals(2, changes);
    }

    @Test
    public void pick_leavesCapsLockOn() {
        tap(SHIFT);
        tap(SHIFT);
        tracker.spendShiftOnPickedWord();
        assertEquals(3, tracker.wordShiftMode());
    }

    @Test
    public void pick_withNoShift_changesNothing() {
        tracker.spendShiftOnPickedWord();
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(0, changes);
    }

    @Test
    public void fullReset_clearsWithoutTelling() {
        tap(SHIFT);
        tracker.resetAllMetaState();
        assertEquals(0, tracker.wordShiftMode());
        assertEquals(1, changes);
    }
}
