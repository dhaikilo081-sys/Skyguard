package com.example.skyguard.mixin;

import com.example.skyguard.SkyguardClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class GlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void skyguard$glow(Entity e, CallbackInfoReturnable<Boolean> cir) {
        if (SkyguardClient.xrayOn && e instanceof Mob) cir.setReturnValue(true);
    }
}
