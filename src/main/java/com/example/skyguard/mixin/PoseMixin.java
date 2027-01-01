package com.example.skyguard.mixin;

import com.example.skyguard.SkyguardClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public class PoseMixin {
    @Shadow @Final public ModelPart rightArm, leftArm, rightLeg, leftLeg, head, hat;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void skyguard$pose(LivingEntity e, float swing, float amount, float age, float yaw, float pitch, CallbackInfo ci) {
        // age 0 means the first-person hand renderer is posing the model
        if (e != Minecraft.getInstance().player || !SkyguardClient.heroOn || age == 0) return;
        if (com.example.skyguard.CombatClient.pose(rightArm, leftArm, rightLeg, leftLeg)) return;
        if (SkyguardClient.clapTicks > 0) {
            // ticks 12-9: arms swing wide, 8-6: slam together, 5-1: hold
            int t = SkyguardClient.clapTicks;
            float open = t > 8 ? 1.5f : t > 6 ? 0.4f : -0.45f;
            rightArm.xRot = leftArm.xRot = -1.55f;
            rightArm.yRot = open;
            leftArm.yRot = -open;
            rightArm.zRot = leftArm.zRot = 0;
            return;
        }
        if (!e.getPassengers().isEmpty()) {          // both arms up, holding the mob
            rightArm.xRot = leftArm.xRot = -3.0f;
            rightArm.yRot = leftArm.yRot = 0;
            rightArm.zRot = 0.25f;
            leftArm.zRot = -0.25f;
            return;
        }
        if (!((Player) e).getAbilities().flying) return;
        float lean = SkyguardClient.lean;
        float bob = Mth.sin(age * 0.12f) * 0.06f;
        if (SkyguardClient.booming) {                 // both fists ahead
            rightArm.xRot = leftArm.xRot = -3.1f;
            rightArm.zRot = -0.05f;
            leftArm.zRot = 0.05f;
            rightLeg.xRot = leftLeg.xRot = 0.05f;
        } else if (lean > 20) {                       // cruising: one fist ahead
            rightArm.xRot = -3.0f;
            rightArm.zRot = 0;
            leftArm.xRot = 0.15f + bob;
            leftArm.zRot = -0.12f;
            rightLeg.xRot = bob;
            leftLeg.xRot = 0.15f - bob;
        } else {                                      // hovering
            rightArm.xRot = leftArm.xRot = 0.05f;
            rightArm.zRot = 0.3f + bob;
            leftArm.zRot = -0.3f - bob;
            rightLeg.xRot = -0.25f + bob;
            leftLeg.xRot = 0.15f;
        }
        rightArm.yRot = leftArm.yRot = 0;
        rightLeg.zRot = 0.03f;
        leftLeg.zRot = -0.03f;
        head.xRot -= lean * 0.7f * Mth.DEG_TO_RAD;    // keep looking forward
        hat.xRot = head.xRot;
    }
}
