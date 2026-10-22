package io.github.endx.performanceprofiler;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

import io.github.endx.rustedfabricapi.api.client.input.InputModifiers;
import io.github.endx.rustedfabricapi.api.client.input.KeyboardAction;
import io.github.endx.rustedfabricapi.api.client.input.KeyboardInput;
import rustedwarfare.input.InputAction;
import rustedwarfare.input.InputBinding;
import rustedwarfare.input.KeyInputBinding;

/** Observes desktop callbacks even while LibRocket keeps keys out of the game key-state array. */
final class ProfilerKeyControls {
    // Slick/LWJGL desktop codes, not the Android-style codes stored in native bindings.
    private static final int LEFT_CONTROL = 29, RIGHT_CONTROL = 157;
    private static final int LEFT_SHIFT = 42, RIGHT_SHIFT = 54;
    private static final int LEFT_ALT = 56, RIGHT_ALT = 184;

    private final Supplier<InputAction> hudBinding;
    private final Supplier<InputAction> samplingBinding;
    private final Runnable toggleHud;
    private final Runnable toggleSampling;
    private final Set<Integer> desktopKeysDown = new HashSet<Integer>();
    private boolean desktopObserved;
    private boolean hudPressed;
    private boolean samplingPressed;

    ProfilerKeyControls(Supplier<InputAction> hudBinding, Supplier<InputAction> samplingBinding,
                        Runnable toggleHud, Runnable toggleSampling) {
        this.hudBinding = hudBinding;
        this.samplingBinding = samplingBinding;
        this.toggleHud = toggleHud;
        this.toggleSampling = toggleSampling;
    }

    void onInput(KeyboardInput input) {
        desktopObserved = true;
        if (input.action() == KeyboardAction.RELEASE) {
            desktopKeysDown.remove(input.desktopKeyCode());
            return;
        }
        if (!desktopKeysDown.add(input.desktopKeyCode()) || input.repeated()
                || !input.gameKeyCode().isPresent()) return;

        // Menu callbacks cannot use input.modifiers(): that also reads the game key-state array.
        int modifiers = modifiers();
        InputBinding pressed = new InputAction().setKeyCodeBinding(
                input.gameKeyCode().getAsInt(), 0, modifiers, false).getBinding(0);
        if (matches(hudBinding.get(), pressed)) toggleHud.run();
        if (matches(samplingBinding.get(), pressed)) toggleSampling.run();
    }

    /** Non-desktop renderers keep their native polling path; desktop must never trigger both. */
    void poll() {
        if (desktopObserved) return;
        InputAction hud = hudBinding.get();
        boolean nextHud = hud != null && hud.isPressed();
        if (nextHud && !hudPressed) toggleHud.run();
        hudPressed = nextHud;
        InputAction sampling = samplingBinding.get();
        boolean nextSampling = sampling != null && sampling.isPressed();
        if (nextSampling && !samplingPressed) toggleSampling.run();
        samplingPressed = nextSampling;
    }

    private int modifiers() {
        int mask = 0;
        if (desktopKeysDown.contains(LEFT_CONTROL) || desktopKeysDown.contains(RIGHT_CONTROL)) {
            mask |= InputModifiers.CONTROL_MASK;
        }
        if (desktopKeysDown.contains(LEFT_SHIFT) || desktopKeysDown.contains(RIGHT_SHIFT)) {
            mask |= InputModifiers.SHIFT_MASK;
        }
        if (desktopKeysDown.contains(LEFT_ALT) || desktopKeysDown.contains(RIGHT_ALT)) {
            mask |= InputModifiers.ALT_MASK;
        }
        return mask;
    }

    private static boolean matches(InputAction action, InputBinding pressed) {
        if (action == null) return false;
        for (Object value : action.bindings) {
            if (value instanceof KeyInputBinding && !((KeyInputBinding) value).isCleared()
                    && ((KeyInputBinding) value).matches(pressed)) return true;
        }
        return false;
    }
}
