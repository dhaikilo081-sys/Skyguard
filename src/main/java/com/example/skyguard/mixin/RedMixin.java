package com.example.skyguard.mixin;

import com.example.skyguard.Visions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public class RedMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void skyguard$red(CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide()) return;
        int color = Visions.glowColor(self);
        if (color >= 0) cir.setReturnValue(color);
    }
}
