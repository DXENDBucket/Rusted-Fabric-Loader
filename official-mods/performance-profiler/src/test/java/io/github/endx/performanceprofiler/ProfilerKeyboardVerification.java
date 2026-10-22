package io.github.endx.performanceprofiler;

import java.util.concurrent.atomic.AtomicInteger;

import io.github.endx.rustedfabricapi.api.client.input.ClientInputEvents;
import io.github.endx.rustedfabricapi.api.client.input.InputModifiers;
import io.github.endx.rustedfabricapi.api.client.input.KeyboardAction;
import io.github.endx.rustedfabricapi.api.client.input.KeyboardInput;
import io.github.endx.rustedfabricapi.api.event.RustedFabricEvent;
import rustedwarfare.input.InputAction;

/** Uses the actual input event bus and native binding matcher with deliberately stale game keys. */
final class ProfilerKeyboardVerification {
    private static final int F7 = 65, F8 = 66, F9 = 67, F10 = 68;

    static void verify() {
        PollingAction hud = new PollingAction();
        PollingAction sampling = new PollingAction();
        bind(hud, F8, 0, 0);
        bind(sampling, F9, 0, 0);
        AtomicInteger hudToggles = new AtomicInteger();
        AtomicInteger samplingToggles = new AtomicInteger();
        ProfilerKeyControls controls = new ProfilerKeyControls(() -> hud, () -> sampling,
                hudToggles::incrementAndGet, samplingToggles::incrementAndGet);
        try (RustedFabricEvent.Registration press = ClientInputEvents.KEY_PRESSED.subscribe(
                     controls::onInput);
             RustedFabricEvent.Registration release = ClientInputEvents.KEY_RELEASED.subscribe(
                     controls::onInput)) {
            controls.poll();
            // LibRocket owns this press: the engine-backed native isPressed() remains false.
            press(F9, true, false);
            require(samplingToggles.get() == 1 && !sampling.isPressed(),
                    "Menu shortcut must work without the game key-state array");
            sampling.down = true;
            controls.poll();
            press(F9, true, true);
            press(F9, false, false);
            require(samplingToggles.get() == 1,
                    "Polling, repeat, or crossing into gameplay must not toggle a held key twice");
            release(F9, false);
            press(F9, false, false);
            require(samplingToggles.get() == 2, "Gameplay callback must fire on the next press");
            release(F9, false);

            bind(sampling, F10, 0, 0);
            press(F9, true, false);
            require(samplingToggles.get() == 2, "Old shortcut must stop working after rebinding");
            release(F9, true);
            press(F10, true, false);
            require(samplingToggles.get() == 3, "Primary binding must be read live");
            release(F10, true);

            bind(sampling, F7, 1, InputModifiers.CONTROL_MASK | InputModifiers.SHIFT_MASK);
            press(29, true, false); // Left Ctrl; event.modifiers remains NONE throughout this test.
            press(54, true, false); // Right Shift.
            press(F7, true, false);
            require(samplingToggles.get() == 4, "Secondary Ctrl+Shift binding must work in menus");
            release(F7, true);
            press(157, true, false); // Right Ctrl, then release only Left Ctrl.
            release(29, true);
            press(F7, true, false);
            require(samplingToggles.get() == 5, "Either held Ctrl key must satisfy the modifier");
            release(F7, true);
            release(157, true);
            press(F7, true, false);
            require(samplingToggles.get() == 5, "Released Ctrl must no longer match");
            release(F7, true);
            release(54, true);

            sampling.setKeyCodeBinding(0, 0, 0, true);
            sampling.setKeyCodeBinding(0, 1, 0, true);
            press(F10, true, false);
            require(samplingToggles.get() == 5, "Cleared shortcut must remain disabled");
            release(F10, true);
            bind(sampling, F7, 1, InputModifiers.ALT_MASK);
            sampling.getBinding(1).sourceId = 1;
            press(56, true, false);
            press(F7, true, false);
            require(samplingToggles.get() == 5, "A non-keyboard source must not match desktop input");
            release(F7, true);
            sampling.getBinding(1).sourceId = -1;
            press(F7, true, false);
            require(samplingToggles.get() == 6, "Rebound Alt shortcut must track desktop modifiers");
            release(F7, true);
            release(56, true);

            press(F8, true, false);
            require(hudToggles.get() == 1, "HUD shortcut must use the same menu routing");
            release(F8, true);
        }
        verifyNativeFallback();
    }

    private static void verifyNativeFallback() {
        PollingAction sampling = new PollingAction();
        bind(sampling, F9, 0, 0);
        AtomicInteger toggles = new AtomicInteger();
        ProfilerKeyControls controls = new ProfilerKeyControls(() -> null, () -> sampling,
                () -> { }, toggles::incrementAndGet);
        sampling.down = true;
        controls.poll();
        controls.poll();
        require(toggles.get() == 1, "Native renderer fallback must retain edge-triggered polling");
        sampling.down = false;
        controls.poll();
        sampling.down = true;
        controls.poll();
        require(toggles.get() == 2, "Fallback must allow another press after release");
        controls.onInput(input(F9, KeyboardAction.RELEASE, false, false));
        controls.poll();
        require(toggles.get() == 2, "Desktop callbacks must disable the polling route");
    }

    private static void bind(InputAction action, int desktopCode, int slot, int modifiers) {
        action.setKeyCodeBinding(gameCode(desktopCode), slot, modifiers, true);
    }

    private static void press(int desktopCode, boolean ui, boolean repeated) {
        ClientInputEvents.KEY_PRESSED.invoker().onKeyboardInput(
                input(desktopCode, KeyboardAction.PRESS, ui, repeated));
    }

    private static void release(int desktopCode, boolean ui) {
        ClientInputEvents.KEY_RELEASED.invoker().onKeyboardInput(
                input(desktopCode, KeyboardAction.RELEASE, ui, false));
    }

    private static KeyboardInput input(int desktopCode, KeyboardAction action,
                                       boolean ui, boolean repeated) {
        return new KeyboardInput(action, desktopCode,
                gameCode(desktopCode), '\0', InputModifiers.NONE,
                repeated, ui);
    }

    // KeyboardInput arrives already translated by the API. Avoid initializing the native
    // engine/Android compatibility classes merely to repeat that separate translation contract.
    private static int gameCode(int desktopCode) {
        switch (desktopCode) {
            case F7: return 137;
            case F8: return 138;
            case F9: return 139;
            case F10: return 140;
            case 29: return 113;  // Left Ctrl.
            case 157: return 114; // Right Ctrl.
            case 42: return 59;   // Left Shift.
            case 54: return 60;   // Right Shift.
            case 56: return 57;   // Left Alt.
            case 184: return 58;  // Right Alt.
            default: throw new AssertionError("Unmapped test desktop key: " + desktopCode);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class PollingAction extends InputAction {
        boolean down;
        @Override public boolean isPressed() { return down; }
    }
}
