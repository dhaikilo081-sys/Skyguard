package com.example.skyguard;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record Power(int id) implements CustomPacketPayload {
    public static final int HERO = 0, LASER = 1, CARRY = 2, CLAP = 3, SPEED = 4, SENSES = 5, BOOM = 6, SLAM = 7;
    public static final Type<Power> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("skyguard", "power"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Power> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, Power::id, Power::new);
    @Override public Type<Power> type() { return TYPE; }
}
