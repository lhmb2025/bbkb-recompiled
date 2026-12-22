package dev.bbkb.ime.core.keyevent;

import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import dev.bbkb.ime.core.shared.WeakOwnerHandler;
import dev.bbkb.ime.core.device.detection.KeyEventDeviceClassifier;
import dev.bbkb.ime.core.device.profile.DeviceProfile;
import dev.bbkb.ime.core.BlackBerryIME;
import dev.bbkb.ime.core.KeyboardLayoutCallback;
import dev.bbkb.ime.core.layout.PhysicalKeyResolver;
import dev.bbkb.ime.core.settings.util.SettingsValues;
import dev.bbkb.ime.core.textinput.InputLogic;

import java.util.Locale;

public final class MultitapEventHandler extends WeakOwnerHandler<BlackBerryIME> implements KeyCharacterInterpreter {

    private int multitapKeyCode;

    private String multitapBaseChar;

    private int multitapIndex;

    private boolean multitapInProgress;

    private boolean altMultitapSupported;

    /** The current sequence is one of the layout the user chose, see {@link #interpretChosenLayout}. */
    private boolean fromChosenLayout;

    private final KeyboardLayoutCallback keyboardLayoutCallback;

    public KeyCharacterInterpreter asKeyCharacterInterpreter() {
        return this;
    }

    public MultitapEventHandler(BlackBerryIME blackBerryIME, KeyboardLayoutCallback keyboardLayoutCallback) {
        super(blackBerryIME);
        this.multitapKeyCode = 0;
        this.multitapBaseChar = null;
        this.multitapIndex = -1;
        this.multitapInProgress = false;
        this.keyboardLayoutCallback = keyboardLayoutCallback;
    }

    public void onInputEvent(InputEvent event) {
        if (!event.isModifierKey()) {
            commitMultitapIfActive();
            return;
        }
        this.multitapInProgress = true;
        int i = event.mKeyCode;
        if (this.multitapKeyCode == i) {
            this.multitapIndex++;
            // Null when the keyboard is gone or the base character is unmapped.
            String[] moreKeys = sequenceFor(this.multitapBaseChar);
            if (moreKeys == null || this.multitapIndex >= moreKeys.length) {
                this.multitapIndex = -1;
            }
        } else {
            this.multitapIndex = -1;
            this.multitapBaseChar = String.valueOf(Character.toChars(event.mCodePoint));
            this.multitapKeyCode = i;
        }
        getOwner().uiUpdateHandler.postMultitapTimeout(this.fromChosenLayout);
    }

    public void commitMultitapIfActive() {
        if (isMultitapInProgress()) {
            commitMultitap();
        }
    }

    public void commitMultitap() {
        BlackBerryIME ime = getOwner();
        ime.uiUpdateHandler.removeMultitapTimeout();
        ime.commitTouchEventText();
        this.multitapKeyCode = 0;
        this.multitapBaseChar = null;
        this.multitapIndex = -1;
        this.multitapInProgress = false;
    }

    /**
     * Drops multitap state and the pending timeout without committing: at session teardown a commit would
     * flush the character into the next editor, and leftover state would swallow the next field's keystroke.
     */
    public void resetMultitapState() {
        BlackBerryIME ime = getOwner();
        if (ime != null) {
            ime.uiUpdateHandler.removeMultitapTimeout();
        }
        this.multitapKeyCode = 0;
        this.multitapBaseChar = null;
        this.multitapIndex = -1;
        this.multitapInProgress = false;
    }

    /**
     * @param baseChar the multitap base character
     * @param index index into its more-keys, or -1 for the base itself
     */
    private String getMultitapCandidate(String baseChar, int index) {
        String[] moreKeys = sequenceFor(baseChar);
        if (moreKeys == null || index >= moreKeys.length) {
            index = -1;
        }
        return index == -1 ? baseChar : moreKeys[index];
    }

    private String[] sequenceFor(String baseChar) {
        return this.fromChosenLayout
                ? PhysicalKeyResolver.chosenMultitap(baseChar)
                : this.keyboardLayoutCallback.getMoreKeysForKeyByStyle(baseChar);
    }

    public void refreshAltMultitapSupport() {
        this.altMultitapSupported = DeviceProfile.current().hasAltSymKey();
    }

    public boolean isMultitapInProgress() {
        return this.multitapInProgress;
    }

    public boolean isAltMultitapSupported() {
        return this.altMultitapSupported;
    }

    /** @param metaState the meta state to interpret the key under */
    @Override
    public KeyCharacterResult.Interpretation interpretKeyCharacter(KeyEvent keyEvent, int metaState) {
        if (!KeyEventDeviceClassifier.getInstance().isPhysicalKeyboardEvent(keyEvent)) {
            return null;
        }
        int keyCode = keyEvent.getKeyCode();
        // Only what the layout itself types: 0 with Alt, Ctrl or Sym, whose character is not a tap.
        int layoutLetter = PhysicalKeyResolver.letter(keyEvent, metaState);
        if (layoutLetter != 0) {
            String letter = String.valueOf(Character.toChars(layoutLetter));
            String[] chosen = PhysicalKeyResolver.chosenMultitap(letter);
            if (chosen != null) {
                return interpretChosenLayout(keyEvent, letter, chosen);
            }
        }
        if (this.fromChosenLayout) {
            // The same key typing something else, such as its Alt character.
            endSequenceOf(keyCode);
            this.fromChosenLayout = false;
        }
        if (!isAltMultitapSupported()) {
            return null;
        }
        if (keyCode != 0 && this.multitapKeyCode == keyCode) {
            return interpretation(getMultitapCandidate(this.multitapBaseChar, this.multitapIndex + 1), true);
        }
        String typed = typedCharacter(keyEvent, metaState, layoutLetter);
        if (typed == null || PhysicalKeyResolver.chosenMultitap(typed) != null || sequenceFor(typed) == null) {
            return null;
        }
        return interpretation(typed, false);
    }

    /**
     * A key of the layout the user chose, on every phone. Stricter than the built-in sequences: these
     * are common letters, so a tap only cycles while it can replace the letter in the composing word.
     *
     * @param typed the character the key types
     * @param sequence what further taps give; empty when nothing fits
     */
    private KeyCharacterResult.Interpretation interpretChosenLayout(KeyEvent keyEvent, String typed, String[] sequence) {
        int keyCode = keyEvent.getKeyCode();
        InputLogic logic = getOwner().getInputLogic();
        SettingsValues settings = getOwner().getSettingsManager().getSettingsValues();
        if (sequence.length == 0 || keyEvent.getRepeatCount() != 0 || !composesHere(logic, settings)) {
            endSequenceOf(keyCode);
            this.fromChosenLayout = false;
            return null;
        }
        boolean continues = this.fromChosenLayout && isMultitapInProgress() && this.multitapKeyCode == keyCode
                && typed.equalsIgnoreCase(this.multitapBaseChar)
                && logic.mComposingTracker.isComposing() && logic.mTouchHighlightTracker.isHighlightActive();
        if (continues) {
            // The first tap decides the case.
            return interpretation(getMultitapCandidate(this.multitapBaseChar, this.multitapIndex + 1), true);
        }
        endSequenceOf(keyCode);
        this.fromChosenLayout = true;
        return interpretation(autoCapitalized(typed, logic, settings), false);
    }

    /**
     * Whether a typed letter joins a composing word at its end. Elsewhere (passwords, addresses, inside
     * a word) the letter before the cursor is not ours to replace.
     */
    private static boolean composesHere(InputLogic logic, SettingsValues settings) {
        return settings.shouldShowLxxButton && !logic.isAnyPasswordField()
                && !(logic.mComposingTracker.isComposing() && logic.mComposingTracker.isCursorMoved());
    }

    /** InputLogic leaves multitap events out of its auto-capitalization, so the first tap gets it here. */
    private static String autoCapitalized(String typed, InputLogic logic, SettingsValues settings) {
        if (!logic.capitalizesNextLetter(settings)) {
            return typed;
        }
        String upper = typed.toUpperCase(settings.locale != null ? settings.locale : Locale.ROOT);
        return upper.codePointCount(0, upper.length()) == 1 ? upper : typed;
    }

    /** Ends the sequence in progress when it is {@code keyCode}'s, so its next tap starts anew. */
    private void endSequenceOf(int keyCode) {
        if (isMultitapInProgress() && this.multitapKeyCode == keyCode) {
            commitMultitap();
        }
    }

    /**
     * The character the key types: letter layouts first (the multitap base is the script letter), then
     * their Alt character, then the KCM, dead keys as their accent; null for none.
     */
    private static String typedCharacter(KeyEvent keyEvent, int metaState, int layoutLetter) {
        int codePoint = layoutLetter;
        if (codePoint == 0) {
            codePoint = PhysicalKeyResolver.altFor(keyEvent, metaState);
        }
        if (codePoint == 0) {
            codePoint = keyEvent.getUnicodeChar(metaState);
        }
        if ((codePoint & KeyCharacterMap.COMBINING_ACCENT) != 0) {
            codePoint = codePoint & KeyCharacterMap.COMBINING_ACCENT_MASK;
        }
        if (codePoint <= 0 || !Character.isValidCodePoint(codePoint)) {
            return null;
        }
        return String.valueOf(Character.toChars(codePoint));
    }

    /** @param replaces true to replace the letter of the tap before */
    private static KeyCharacterResult.Interpretation interpretation(String text, boolean replaces) {
        return new KeyCharacterResult.Interpretation(text.codePointAt(0), replaces, true);
    }
}
