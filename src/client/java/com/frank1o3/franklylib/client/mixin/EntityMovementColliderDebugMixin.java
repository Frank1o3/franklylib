package com.frank1o3.franklylib.client.mixin;

import com.frank1o3.franklylib.collision.EntityMovementCollider;
import com.frank1o3.franklylib.collision.EntityMovementColliders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityHitboxDebugRenderer.class)
abstract class EntityMovementColliderDebugMixin {
    @Inject(method = "emitGizmos", at = @At("TAIL"))
    private void franklylib$renderExtraMovementBoxes(CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        GizmoStyle style = GizmoStyle.stroke(0xFF00FF00);
        for (var entity : level.players()) {
            EntityMovementCollider collider = EntityMovementColliders.get(entity);
            if (collider == null) continue;
            collider.forEachCollisionBox(entity, (AABB box) -> Gizmos.cuboid(box, style));
        }
    }
}
