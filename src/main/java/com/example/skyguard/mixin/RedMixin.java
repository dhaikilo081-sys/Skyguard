package com.example.skyguard.mixin;

import com.example.skyguard.SkyguardClient;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public class RedMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void skyguard$red(CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        if (SkyguardClient.xrayOn && self instanceof Mob && self.level().isClientSide()) cir.setReturnValue(0xFF2020);
    }
}
