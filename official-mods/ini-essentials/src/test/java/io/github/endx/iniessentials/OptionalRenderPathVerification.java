package io.github.endx.iniessentials;

import io.github.endx.iniessentials.decal.DecalMaskDefinitions;
import io.github.endx.iniessentials.decal.GlobalDecalLayerDefinitions;
import io.github.endx.iniessentials.overlay.OverlayDefinitions;
import io.github.endx.rustedfabricapi.api.unit.Units;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.AbstractList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Exercises the actual render callbacks; no native engine or graphics backend is initialized. */
public final class OptionalRenderPathVerification {
    public static void main(String[] args) throws Exception {
        verifyOverlayLayers();
        verifyGlobalDecalLayers();
        verifyMaskNesting();
        System.out.println("Optional render path contracts passed");
    }

    private static void verifyOverlayLayers() throws Exception {
        Class<?> owner = OverlayDefinitions.class;
        Class<?> layerType = nested(owner, "Layer");
        Object[] layers = layerType.getEnumConstants();
        Map<Object, Object> definitions = map(owner, "BY_METADATA");
        Method render = method(owner, "render");
        render.invoke(null, null, layers[0]);
        render.invoke(null, null, layers[1]);

        // A lightweight template is sufficient: the registry tripwire stops before evaluation.
        Constructor<?> constructor = nested(owner, "Template").getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Class<?>[] parameters = constructor.getParameterTypes();
        Object[] values = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            if (parameters[i] == boolean.class) values[i] = false;
            else if (parameters[i] == int.class) values[i] = 0;
            else if (parameters[i] == layerType) values[i] = layers[1];
        }
        Object template = constructor.newInstance(values);
        definitions.put(null, Collections.singletonMap("test", template));
        try {
            render.invoke(null, null, layers[0]);
            try {
                render.invoke(null, null, layers[1]);
                throw new AssertionError("configured overlay did not visit units");
            } catch (InvocationTargetException expected) {
                require(expected.getCause() == Units.SCANNED,
                        "configured overlay failed before visiting units: " + expected.getCause());
            }
        } finally {
            definitions.clear();
        }
        render.invoke(null, null, layers[1]); // no stale enabled flag after reload/removal
    }

    private static void verifyGlobalDecalLayers() throws Exception {
        Class<?> owner = GlobalDecalLayerDefinitions.class;
        Class<?> layerType = nested(owner, "GlobalLayer");
        Object[] layers = layerType.getEnumConstants();
        Method draw = method(owner, "draw");
        Map<Object, Object> definitions = map(owner, "BY_METADATA");
        draw.invoke(null, null, layers[0]);
        Constructor<?> constructor = nested(owner, "LayerLists").getDeclaredConstructor();
        constructor.setAccessible(true);
        Object lists = constructor.newInstance();
        @SuppressWarnings("unchecked")
        List<Object> decals = (List<Object>) method(lists.getClass(), "get")
                .invoke(lists, layers[1]);
        decals.add(new Object());
        definitions.put(null, lists);
        try {
            draw.invoke(null, null, layers[0]); // unused layer must not touch null context
            try {
                draw.invoke(null, null, layers[1]);
                throw new AssertionError("configured global decal layer was skipped");
            } catch (InvocationTargetException expected) {
                require(expected.getCause() instanceof NullPointerException,
                        "configured layer must reach its drawing context");
            }
        } finally {
            definitions.clear();
        }
        draw.invoke(null, null, layers[1]);
    }

    private static void verifyMaskNesting() throws Exception {
        Class<?> owner = DecalMaskDefinitions.class;
        Method before = method(owner, "beforeLayer");
        Method after = method(owner, "afterLayer");
        ThreadLocal<?> local = (ThreadLocal<?>) field(owner, "STATES").get(null);
        Deque<?> stack = (Deque<?>) local.get();
        List<?> untouchable = new AbstractList<Object>() {
            @Override public int size() { throw new AssertionError("unused decals scanned"); }
            @Override public Object get(int index) { throw new AssertionError("unused decals read"); }
        };
        before.invoke(null, null, 0.0F, null, untouchable);
        after.invoke(null, null, 0.0F, null, untouchable);
        require(stack.isEmpty() && local.get() == stack, "idle stack must be reused");

        Map<Object, Object> sources = map(owner, "MASK_SOURCES");
        Object marker = new Object();
        sources.put(marker, Boolean.TRUE);
        try {
            before.invoke(null, null, 0.0F, null, Collections.emptyList());
            require(stack.size() == 1, "outer mask layer missing");
            Object outer = stack.peek();
            sources.clear(); // Exercise an empty registry while an outer layer still needs restoration.
            before.invoke(null, null, 0.0F, null, Collections.emptyList());
            require(stack.size() == 2, "nested no-op must preserve callback pairing");
            after.invoke(null, null, 0.0F, null, Collections.emptyList());
            require(stack.size() == 1 && stack.peek() == outer, "nested exit consumed outer swaps");
            after.invoke(null, null, 0.0F, null, Collections.emptyList());
            require(stack.isEmpty() && local.get() == stack, "completed stack must be retained empty");
        } finally {
            sources.clear();
            stack.clear();
            local.remove();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> map(Class<?> owner, String name) throws Exception {
        return (Map<Object, Object>) field(owner, name).get(null);
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Class<?> nested(Class<?> owner, String name) throws Exception {
        return Class.forName(owner.getName() + "$" + name);
    }

    private static Method method(Class<?> owner, String name) {
        for (Method method : owner.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                method.setAccessible(true);
                return method;
            }
        }
        throw new AssertionError("method missing: " + name);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
