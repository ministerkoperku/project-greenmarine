package com.koper.scene.mixin;

import com.koper.scene.GpuMarks;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks full-screen and compute programs of real Iris; absent Iris simply leaves this mixin unused. */
@Pseudo
@Mixin(targets = {"net.irisshaders.iris.gl.program.Program", "net.irisshaders.iris.gl.program.ComputeProgram"}, remap = false)
public abstract class SceneIrisMixin {
    @Inject(method = "use", at = @At("HEAD"), remap = false)
    private void scene$use(CallbackInfo ci) { GpuMarks.gl(getClass().getSimpleName() + "#" + GpuMarks.next()); }
}
