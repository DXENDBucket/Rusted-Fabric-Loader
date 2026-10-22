package io.github.endx.rustedfabricloader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Inspect real compiled bridges without initializing the native window/audio engine. */
public final class RuntimeBridgeRegressionVerification {
    public static void main(String[] args) throws Exception {
        Path api = Path.of(args[0]);
        String prefix = "io/github/endx/rustedfabricapi/";
        ClassNode sounds = read(api, prefix + "api/audio/Sounds");
        MethodNode play = method(sounds, "playAt", "(Lrustedwarfare/client/audio/GameSound;FFFF)V");
        require(floatArguments(play, "playGameSoundAtWithPitch").equals(Arrays.asList(1,4,2,3)),
                "API must forward volume,pitch,x,y to native sound");
        ClassNode soundMixin = read(api, prefix + "mixin/SoundEnginePlaybackNamedMixin");
        int positionalHooks = 0;
        for (MethodNode m : soundMixin.methods) {
            String annotations = String.valueOf(m.visibleAnnotations);
            for (AnnotationNode a : m.visibleAnnotations == null ? new ArrayList<AnnotationNode>() : m.visibleAnnotations) {
                annotations += a.values;
            }
            require(!annotations.contains("playGameSoundAt("), "wrapper overload must not dispatch twice");
            if (m.name.endsWith("PositionPitch")) {
                positionalHooks++;
                require(floatArguments(m, "positional").equals(Arrays.asList(2,4,5,3)),
                        "native sound event must independently map volume,x,y,pitch");
            }
        }
        require(positionalHooks == 2, "expected one BEFORE and one AFTER positional hook");
        ClassNode tick = read(api, prefix + "mixin/SimulationTickNamedMixin");
        MethodNode step = tick.methods.stream().filter(m -> m.name.contains("afterSimulationStep")).findFirst().orElseThrow();
        String injection = step.visibleAnnotations.get(0).values.toString();
        require(injection.contains("a(F)V"), "scheduler must target simulation, not frame loop");
        Object atValue = step.visibleAnnotations.get(0).values.get(
                step.visibleAnnotations.get(0).values.indexOf("at") + 1);
        AnnotationNode at = (AnnotationNode) ((List<?>) atValue).get(0);
        require(at.values.contains("RETURN"), "tasks must run after native simulation updates");
        require(calls(step, "executeUpdateTick"), "simulation hook must drive tasks");
        for (MethodNode m : read(api, prefix + "mixin/SlickGameUpdateNamedMixin").methods)
            require(!calls(m, "executeUpdateTick"), "frame loop must not also drive simulation tasks");
        MethodNode replace = method(read(api, prefix + "api/client/screen/ClientScreens"), "replaceList", null);
        require(previousOpcode(replace, "openList") == Opcodes.ICONST_0, "replace must not add history");
        MethodNode open = method(read(api, prefix + "internal/client/screen/ScreenRuntime"), "openList",
                "(Lio/github/endx/rustedfabricapi/api/client/screen/ListScreenSpec;Z)V");
        require(calls(open, "setDocument"), "list must use native document navigation");
        for (AbstractInsnNode i : open.instructions) if (i instanceof MethodInsnNode && ((MethodInsnNode)i).name.equals("setDocument"))
            require(((MethodInsnNode)i).desc.contains(";Z)"), "history flag must reach native navigation");
        MethodNode reload = method(read(Path.of(args[1]), "io/github/endx/javamodmenu/JavaModMenu"), "reloadResources", null);
        require(previousOpcode(reload, "open") == Opcodes.ICONST_1, "reload must replace, not push a new page");
        System.out.println("Runtime bridge regression checks passed (simulation, sound, history)");
    }
    private static ClassNode read(Path root, String name) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(root.resolve(name + ".class"))).accept(node, 0);
        return node;
    }
    private static MethodNode method(ClassNode c, String name, String desc) {
        return c.methods.stream().filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc))).findFirst().orElseThrow();
    }
    private static List<Integer> floatArguments(MethodNode m, String target) {
        List<Integer> loads = new ArrayList<Integer>();
        for (AbstractInsnNode i : m.instructions) {
            if (i.getOpcode() == Opcodes.FLOAD) loads.add(((VarInsnNode)i).var);
            if (i instanceof MethodInsnNode && ((MethodInsnNode)i).name.equals(target))
                return loads.subList(loads.size() - 4, loads.size());
        }
        throw new AssertionError("missing call " + target);
    }
    private static boolean calls(MethodNode m, String target) {
        for (AbstractInsnNode i : m.instructions)
            if (i instanceof MethodInsnNode && ((MethodInsnNode)i).name.equals(target)) return true;
        return false;
    }
    private static int previousOpcode(MethodNode m, String target) {
        for (AbstractInsnNode i : m.instructions) if (i instanceof MethodInsnNode && ((MethodInsnNode)i).name.equals(target)) {
            AbstractInsnNode previous = i.getPrevious();
            while (previous.getOpcode() < 0) previous = previous.getPrevious();
            return previous.getOpcode();
        }
        throw new AssertionError("missing call " + target);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
