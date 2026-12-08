package com.frank1o3.franklylib.collision;

import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.WeakHashMap;

/** Opt-in registry for entities whose movement is constrained by multiple hitboxes. */
public final class EntityMovementColliders {
    private static final Map<Entity, EntityMovementCollider> PROVIDERS = new WeakHashMap<>();

    private EntityMovementColliders() { }

    public static synchronized void register(Entity entity, EntityMovementCollider collider) {
        if (entity == null || collider == null) return;
        PROVIDERS.put(entity, collider);
    }

    public static synchronized void unregister(Entity entity) {
        PROVIDERS.remove(entity);
    }

    public static synchronized EntityMovementCollider get(Entity entity) {
        return PROVIDERS.get(entity);
    }
}
