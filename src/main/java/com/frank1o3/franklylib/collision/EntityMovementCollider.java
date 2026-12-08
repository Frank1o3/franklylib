package com.frank1o3.franklylib.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.Consumer;

/** Supplies world-space boxes that jointly constrain an entity's movement. */
@FunctionalInterface
public interface EntityMovementCollider {
    /** Emits the core and any articulated collision boxes for the entity's current pose. */
    void forEachCollisionBox(Entity entity, Consumer<AABB> output);

    /** Emits logical collision shapes; implementations may expose one deforming mesh shape. */
    default void forEachCollisionShape(Entity entity, Consumer<VoxelShape> output) {
        forEachCollisionBox(entity, box -> output.accept(Shapes.create(box)));
    }
}
