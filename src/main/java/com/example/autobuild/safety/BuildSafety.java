package com.example.autobuild.safety;

import com.example.autobuild.BuildConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;

import java.util.List;

public final class BuildSafety {
    private float lastHealth = -1.0f;

    public void reset(ClientPlayerEntity p) {
        lastHealth = p.getHealth();
    }

    /** Mengembalikan alasan berhenti, atau null kalau aman. */
    public String check(MinecraftClient mc, ClientPlayerEntity p, ClientWorld w) {
        float hp = p.getHealth();
        float prev = lastHealth;
        lastHealth = hp;

        if (!p.isAlive()) return "Player mati";
        if (hp < BuildConfig.minHealth) return "HP terlalu rendah (" + (int) hp + ")";
        if (!BuildConfig.safetyStop) return null;
        if (prev >= 0.0f && hp < prev - 0.001f) return "Kena damage";

        final double r = BuildConfig.hostileRadius;
        List<LivingEntity> mobs = w.getEntitiesByClass(LivingEntity.class,
                p.getBoundingBox().expand(r),
                e -> e instanceof Monster && e.isAlive() && e.squaredDistanceTo(p) <= r * r);
        if (!mobs.isEmpty()) return "Mob hostile dekat: " + mobs.get(0).getName().getString();
        return null;
    }
}
