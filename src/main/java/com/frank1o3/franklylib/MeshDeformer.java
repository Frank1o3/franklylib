package com.frank1o3.franklylib;

@FunctionalInterface
public interface MeshDeformer {
    Vec3[] deform(Mesh baseMesh, float partialTick);

    MeshDeformer IDENTITY = (mesh, partialTick) -> {
        Vec3[] out = new Vec3[mesh.vertexCount()];
        for (int i = 0; i < out.length; i++) {
            out[i] = mesh.vertex(i).position();
        }
        return out;
    };
}
