package com.frank1o3.franklylib.mixin;

import com.frank1o3.franklylib.collision.EntityMovementCollider;
import com.frank1o3.franklylib.collision.EntityMovementColliders;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Consumer;

/** Routes opted-in entity movement through each articulated collision box. */
@Mixin(Entity.class)
abstract class EntityMovementCollisionMixin {
    @Unique private static final ThreadLocal<MovementScratch> FRANKLYLIB$SCRATCH =
            ThreadLocal.withInitial(MovementScratch::new);

    @Inject(method = "collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;",
            at = @At("HEAD"), cancellable = true)
    private static void franklylib$clipAgainstPartBoxes(Entity entity, Vec3 movement, AABB vanillaBounds,
            Level level, List<VoxelShape> vanillaShapes, CallbackInfoReturnable<Vec3> cir) {
        EntityMovementCollider collider = EntityMovementColliders.get(entity);
        if (collider == null) return;

        MovementScratch scratch = FRANKLYLIB$SCRATCH.get();
        scratch.reset();
        collider.forEachCollisionShape(entity, scratch);
        if (scratch.count == 0) return;
        List<VoxelShape> shapes = Entity.collectAllColliders(entity, level,
                scratch.bounds.expandTowards(movement).inflate(1.0e-7));
        MovementAccumulator result = new MovementAccumulator(movement);
        for (Direction.Axis axis : Direction.axisStepOrder(movement)) {
            result.clipAxis(axis, scratch.boxes, scratch.count, shapes);
        }
        cir.setReturnValue(result.asVec3());
    }

    private static final class MovementScratch implements Consumer<VoxelShape> {
        private AABB[] boxes = new AABB[16];
        private int count;
        private AABB bounds;

        void reset() { count = 0; bounds = null; }

        @Override public void accept(VoxelShape shape) {
            for (AABB box : shape.toAabbs()) addBox(box);
        }

        private void addBox(AABB box) {
            if (box == null || box.getXsize() <= 0.0 || box.getYsize() <= 0.0 || box.getZsize() <= 0.0) return;
            if (count == boxes.length) boxes = java.util.Arrays.copyOf(boxes, boxes.length * 2);
            boxes[count++] = box;
            bounds = bounds == null ? box : bounds.minmax(box);
        }
    }

    private static final class MovementAccumulator {
        private final Vec3 requested;
        private double x, y, z;

        MovementAccumulator(Vec3 requested) {
            this.requested = requested;
        }

        void clipAxis(Direction.Axis axis, AABB[] boxes, int count, List<VoxelShape> shapes) {
            double amount = requested.get(axis);
            if (amount == 0.0) return;
            for (int i = 0; i < count; i++) {
                AABB moved = boxes[i].move(x, y, z);
                amount = nearer(requested.get(axis), amount, Shapes.collide(axis, moved, shapes, requested.get(axis)));
            }
            switch (axis) {
                case X -> x = amount;
                case Y -> y = amount;
                case Z -> z = amount;
            }
        }

        private static double nearer(double requested, double current, double candidate) {
            return requested >= 0.0 ? Math.min(current, candidate) : Math.max(current, candidate);
        }

        Vec3 asVec3() { return new Vec3(x, y, z); }
    }
}
