package com.example.skyguard;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record Sync(boolean on) implements CustomPacketPayload {
    public static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("skyguard", "sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, Sync::on, Sync::new);
    @Override public Type<Sync> type() { return TYPE; }
}
