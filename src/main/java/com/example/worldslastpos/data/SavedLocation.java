package com.example.worldslastpos.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.phys.Vec3;

public record SavedLocation(
    double x,
    double y,
    double z,
    float yaw,
    float pitch,
    long timestamp
) {
    public static final Codec<SavedLocation> CODEC = RecordCodecBuilder.create(instance ->
        instance.group(
            Codec.DOUBLE.fieldOf("x").forGetter(SavedLocation::x),
            Codec.DOUBLE.fieldOf("y").forGetter(SavedLocation::y),
            Codec.DOUBLE.fieldOf("z").forGetter(SavedLocation::z),
            Codec.FLOAT.fieldOf("yaw").forGetter(SavedLocation::yaw),
            Codec.FLOAT.fieldOf("pitch").forGetter(SavedLocation::pitch),
            Codec.LONG.fieldOf("timestamp").forGetter(SavedLocation::timestamp)
        ).apply(instance, SavedLocation::new)
    );

    public Vec3 toVec3() {
        return new Vec3(x, y, z);
    }

    public SavedLocation withCoordinates(double newX, double newY, double newZ) {
        return new SavedLocation(newX, newY, newZ, yaw, pitch, timestamp);
    }
}
