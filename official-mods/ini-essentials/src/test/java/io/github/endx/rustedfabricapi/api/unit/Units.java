package io.github.endx.rustedfabricapi.api.unit;

import rustedwarfare.unit.Unit;
import java.util.List;

/** Test-only tripwire: optional rendering must not visit the registry when its layer is unused. */
public final class Units {
    public static final AssertionError SCANNED = new AssertionError("unit registry visited");

    public static List<Unit> snapshot() {
        throw SCANNED;
    }
}
