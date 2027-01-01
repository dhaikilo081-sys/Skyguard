package com.example.skyguard.mixin;

import com.example.skyguard.Visions;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class GlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void skyguard$glow(Entity e, CallbackInfoReturnable<Boolean> cir) {
        if (Visions.glowColor(e) >= 0) cir.setReturnValue(true);
    }
}
