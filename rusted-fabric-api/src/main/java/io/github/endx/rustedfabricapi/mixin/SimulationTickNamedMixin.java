package io.github.endx.rustedfabricapi.mixin;

import io.github.endx.rustedfabricapi.api.scheduler.GameTickScheduler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rustedwarfare.core.RustedWarfareGameEngine;

/** Run simulation tasks once per actual simulation step, independently of presentation. */
@Mixin(value = RustedWarfareGameEngine.class, remap = false)
public abstract class SimulationTickNamedMixin {
    // a(F)V is the native simulation step (increments currentTick), not gameLoop(FI)V.
    // At RETURN all unit updates are complete. Deferred damage queued by tasks is consumed
    // by the next unit update, including the next step within the same catch-up frame.
    @Inject(method = "a(F)V", at = @At("RETURN"), require = 1)
    private void rustedfabricapi$afterSimulationStep(float delta, CallbackInfo ci) {
        GameTickScheduler.executeUpdateTick(((RustedWarfareGameEngine) (Object) this).currentTick);
    }
}
