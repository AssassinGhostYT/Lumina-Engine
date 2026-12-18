package com.lumina.engine.ui.modeling;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure-Java scene exporters: Wavefront OBJ and binary glTF 2.0 (GLB). */
final class StudioExport {
    private static final int MAX_EXPORT_VERTICES = 1000000;
    private static final int MAX_EXPORT_FACES = 1500000;

    private StudioExport() {}

    static int exportObj(File file, List<StudioObject> objects) throws IOException {
        if (file == null || objects == null) throw new IOException("Invalid export");
        StringBuilder text = new StringBuilder(4096);
        text.append("# Lumina modeling studio OBJ export\n");
        int objectCount = 0;
        int vertexOffset = 1;
        int totalVertices = 0;
        int totalFaces = 0;
        for (int oi = 0; oi < objects.size(); oi++) {
            StudioObject o = objects.get(oi);
            if (o == null || o.primitive == null || o.primitive.wire || !o.visible) continue;
            EditableMesh mesh = o.primitive == StudioPrimitive.IMPORTED
                    ? o.mesh
                    : (o.mesh != null ? o.mesh : o.ensureMesh());
            if (mesh == null || mesh.vertexCount() < 3 || mesh.faces.length == 0) continue;
            totalVertices += mesh.vertexCount();
            totalFaces += mesh.faces.length;
            if (totalVertices > MAX_EXPORT_VERTICES || totalFaces > MAX_EXPORT_FACES) {
                throw new IOException("Scene too large to export");
            }
            String name = safeObjName(o, oi);
            text.append("o ").append(name).append('\n');
            text.append("g ").append(name).append('\n');
            float[] m = o.modelMatrix();
            for (int v = 0; v < mesh.vertexCount(); v++) {
                int p = v * 3;
                float lx = mesh.positions[p], ly = mesh.positions[p + 1], lz = mesh.positions[p + 2];
                float wx = m[0] * lx + m[4] * ly + m[8] * lz + m[12];
                float wy = m[1] * lx + m[5] * ly + m[9] * lz + m[13];
                float wz = m[2] * lx + m[6] * ly + m[10] * lz + m[14];
                appendFloat(text, "v ", wx, wy, wz);
            }
            for (int[] face : mesh.faces) {
                if (face == null || face.length < 3) continue;
                text.append("f");
                for (int v : face) {
                    text.append(' ').append(v + vertexOffset);
                }
                text.append('\n');
            }
            vertexOffset += mesh.vertexCount();
            objectCount++;
        }
        if (objectCount == 0) throw new IOException("No solid meshes to export");
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (WriterHandle h = new WriterHandle(file)) {
            h.writer.write(text.toString());
        }
        return objectCount;
    }

    static int exportGlb(File file, List<StudioObject> objects) throws IOException {
        if (file == null || objects == null) throw new IOException("Invalid export");
        ArrayList<ExportMesh> meshes = new ArrayList<>();
        for (int oi = 0; oi < objects.size(); oi++) {
            StudioObject o = objects.get(oi);
            if (o == null || o.primitive == null || o.primitive.wire || !o.visible) continue;
            EditableMesh mesh = o.primitive == StudioPrimitive.IMPORTED
                    ? o.mesh
                    : (o.mesh != null ? o.mesh : o.ensureMesh());
            if (mesh == null || mesh.triangles.length < 3) continue;
            ExportMesh em = buildGlbMesh(o, mesh, oi);
            if (em != null && em.vertexCount > 0) meshes.add(em);
        }
        if (meshes.isEmpty()) throw new IOException("No solid meshes to export");

        ByteArrayOutputStream bin = new ByteArrayOutputStream(8192);
        JsonObject root = new JsonObject();
        JsonObject asset = new JsonObject();
        asset.addProperty("version", "2.0");
        asset.addProperty("generator", "Lumina modeling studio");
        root.add("asset", asset);

        JsonArray bufferViews = new JsonArray();
        JsonArray accessors = new JsonArray();
        JsonArray materials = new JsonArray();
        JsonArray glbMeshes = new JsonArray();
        JsonArray nodes = new JsonArray();
        JsonArray nodeIndices = new JsonArray();
        int byteOffset = 0;
        for (int i = 0; i < meshes.size(); i++) {
            ExportMesh em = meshes.get(i);
            byteOffset = pad4(bin, byteOffset);
            int posOffset = byteOffset;
            int posView = bufferViews.size();
            JsonObject posViewObj = new JsonObject();
            posViewObj.addProperty("buffer", 0);
            posViewObj.addProperty("byteOffset", posOffset);
            posViewObj.addProperty("byteLength", em.vertexCount * 12);
            posViewObj.addProperty("target", 34962);
            bufferViews.add(posViewObj);
            writeFloats(bin, em.positions);
            byteOffset += em.positions.length * 4;

            int normOffset = byteOffset;
            int normView = bufferViews.size();
            JsonObject normViewObj = new JsonObject();
            normViewObj.addProperty("buffer", 0);
            normViewObj.addProperty("byteOffset", normOffset);
            normViewObj.addProperty("byteLength", em.normals.length * 4);
            normViewObj.addProperty("target", 34962);
            bufferViews.add(normViewObj);
            writeFloats(bin, em.normals);
            byteOffset += em.normals.length * 4;

            int posAccessor = accessors.size();
            JsonObject posAcc = new JsonObject();
            posAcc.addProperty("bufferView", posView);
            posAcc.addProperty("componentType", 5126);
            posAcc.addProperty("count", em.vertexCount);
            posAcc.addProperty("type", "VEC3");
            posAcc.add("min", floatArray(em.minX, em.minY, em.minZ));
            posAcc.add("max", floatArray(em.maxX, em.maxY, em.maxZ));
            accessors.add(posAcc);

            int normAccessor = accessors.size();
            JsonObject normAcc = new JsonObject();
            normAcc.addProperty("bufferView", normView);
            normAcc.addProperty("componentType", 5126);
            normAcc.addProperty("count", em.vertexCount);
            normAcc.addProperty("type", "VEC3");
            accessors.add(normAcc);

            JsonObject material = new JsonObject();
            material.addProperty("name", em.name);
            JsonObject pbr = new JsonObject();
            pbr.add("baseColorFactor", floatArray(em.r, em.g, em.b, em.opacity));
            pbr.addProperty("metallicFactor", clamp01(em.metallic));
            pbr.addProperty("roughnessFactor", clamp01(em.roughness));
            material.add("pbrMetallicRoughness", pbr);
            material.add("emissiveFactor", floatArray(em.r * em.emissive, em.g * em.emissive, em.b * em.emissive));
            if (em.opacity < 0.999f) material.addProperty("alphaMode", "BLEND");
            else material.addProperty("alphaMode", "OPAQUE");
            material.addProperty("doubleSided", true);
            int materialIndex = materials.size();
            materials.add(material);

            JsonObject meshObj = new JsonObject();
            meshObj.addProperty("name", em.name);
            JsonArray primitives = new JsonArray();
            JsonObject primitive = new JsonObject();
            JsonObject attrs = new JsonObject();
            attrs.addProperty("POSITION", posAccessor);
            attrs.addProperty("NORMAL", normAccessor);
            primitive.add("attributes", attrs);
            primitive.addProperty("material", materialIndex);
            primitive.addProperty("mode", 4);
            primitives.add(primitive);
            meshObj.add("primitives", primitives);
            int meshIndex = glbMeshes.size();
            glbMeshes.add(meshObj);

            JsonObject node = new JsonObject();
            node.addProperty("name", em.name);
            node.addProperty("mesh", meshIndex);
            int nodeIndex = nodes.size();
            nodes.add(node);
            nodeIndices.add(nodeIndex);
        }
        byteOffset = pad4(bin, byteOffset);
        byte[] binBytes = bin.toByteArray();

        JsonArray buffers = new JsonArray();
        JsonObject buffer = new JsonObject();
        buffer.addProperty("byteLength", binBytes.length);
        buffers.add(buffer);
        root.addProperty("scene", 0);
        JsonObject scene = new JsonObject();
        scene.add("nodes", nodeIndices);
        JsonArray scenes = new JsonArray();
        scenes.add(scene);
        root.add("scenes", scenes);
        root.add("nodes", nodes);
        root.add("meshes", glbMeshes);
        root.add("materials", materials);
        root.add("accessors", accessors);
        root.add("bufferViews", bufferViews);
        root.add("buffers", buffers);

        byte[] jsonBytes = new Gson().toJson(root).getBytes(StandardCharsets.UTF_8);
        int jsonPad = (4 - (jsonBytes.length % 4)) % 4;
        int jsonChunkLength = jsonBytes.length + jsonPad;
        int totalLength = 12 + 8 + jsonChunkLength + 8 + binBytes.length;

        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (OutputStream out = new FileOutputStream(file)) {
            writeIntLE(out, 0x46546C67);
            writeIntLE(out, 2);
            writeIntLE(out, totalLength);
            writeIntLE(out, jsonChunkLength);
            writeIntLE(out, 0x4E4F534A);
            out.write(jsonBytes);
            for (int i = 0; i < jsonPad; i++) out.write(' ');
            writeIntLE(out, binBytes.length);
            writeIntLE(out, 0x004E4942);
            out.write(binBytes);
        }
        return meshes.size();
    }

    private static ExportMesh buildGlbMesh(StudioObject o, EditableMesh mesh, int index) {
        float[] solid = mesh.solidGeometry();
        if (solid.length < 18 || solid.length % 18 != 0) return null;
        int count = solid.length / 6;
        if (count <= 0 || count > MAX_EXPORT_VERTICES) return null;
        float[] positions = new float[count * 3];
        float[] normals = new float[count * 3];
        float[] m = o.modelMatrix();
        float[] n = o.normalMatrix();
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        int w = 0;
        for (int i = 0; i < count; i++) {
            int src = i * 6;
            float lx = solid[src], ly = solid[src + 1], lz = solid[src + 2];
            float nx = solid[src + 3], ny = solid[src + 4], nz = solid[src + 5];
            float wx = m[0] * lx + m[4] * ly + m[8] * lz + m[12];
            float wy = m[1] * lx + m[5] * ly + m[9] * lz + m[13];
            float wz = m[2] * lx + m[6] * ly + m[10] * lz + m[14];
            positions[w] = wx;
            positions[w + 1] = wy;
            positions[w + 2] = wz;
            if (!Float.isFinite(wx) || !Float.isFinite(wy) || !Float.isFinite(wz)) return null;
            if (wx < minX) minX = wx;
            if (wy < minY) minY = wy;
            if (wz < minZ) minZ = wz;
            if (wx > maxX) maxX = wx;
            if (wy > maxY) maxY = wy;
            if (wz > maxZ) maxZ = wz;
            float tnx = n[0] * nx + n[3] * ny + n[6] * nz;
            float tny = n[1] * nx + n[4] * ny + n[7] * nz;
            float tnz = n[2] * nx + n[5] * ny + n[8] * nz;
            float len = (float) Math.sqrt(tnx * tnx + tny * tny + tnz * tnz);
            if (len > 1e-8f) {
                normals[w] = tnx / len;
                normals[w + 1] = tny / len;
                normals[w + 2] = tnz / len;
            } else {
                normals[w] = 0f;
                normals[w + 1] = 1f;
                normals[w + 2] = 0f;
            }
            w += 3;
        }
        ExportMesh em = new ExportMesh();
        em.name = safeName(o, index);
        em.vertexCount = count;
        em.positions = positions;
        em.normals = normals;
        em.minX = minX;
        em.minY = minY;
        em.minZ = minZ;
        em.maxX = maxX;
        em.maxY = maxY;
        em.maxZ = maxZ;
        em.r = clamp01(o.r);
        em.g = clamp01(o.g);
        em.b = clamp01(o.b);
        em.metallic = clamp01(o.metallic);
        em.roughness = clamp01(o.roughness);
        em.emissive = clamp01(o.emissive);
        em.opacity = clamp01(o.opacity);
        return em;
    }

    private static String safeName(StudioObject o, int index) {
        String name = o.name == null ? "" : o.name.trim();
        if (name.isEmpty()) name = o.primitive.id + "_" + (index + 1);
        return name.replaceAll("[^A-Za-z0-9_\\- ]", "_");
    }

    private static String safeObjName(StudioObject o, int index) {
        String name = safeName(o, index).trim();
        if (name.isEmpty()) name = "object_" + (index + 1);
        return name.replace(' ', '_');
    }

    private static void appendFloat(StringBuilder sb, String prefix, float a, float b, float c) {
        sb.append(prefix)
                .append(String.format(Locale.ROOT, "%.6f %.6f %.6f", a, b, c))
                .append('\n');
    }

    private static void writeFloats(ByteArrayOutputStream out, float[] values) {
        for (float value : values) {
            int bits = Float.floatToIntBits(Float.isFinite(value) ? value : 0f);
            out.write(bits & 0xFF);
            out.write((bits >>> 8) & 0xFF);
            out.write((bits >>> 16) & 0xFF);
            out.write((bits >>> 24) & 0xFF);
        }
    }

    private static int pad4(ByteArrayOutputStream out, int current) {
        int pad = (4 - (current % 4)) % 4;
        for (int i = 0; i < pad; i++) out.write(0);
        return current + pad;
    }

    private static void writeIntLE(OutputStream out, int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    private static JsonArray floatArray(float... values) {
        JsonArray array = new JsonArray();
        for (float value : values) array.add(Float.isFinite(value) ? value : 0f);
        return array;
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) return 0f;
        if (value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }

    private static final class ExportMesh {
        String name;
        int vertexCount;
        float[] positions;
        float[] normals;
        float minX, minY, minZ, maxX, maxY, maxZ;
        float r, g, b, metallic, roughness, emissive, opacity;
    }

    private static final class WriterHandle implements AutoCloseable {
        final BufferedWriter writer;

        WriterHandle(File file) throws IOException {
            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            writer.close();
        }
    }
}
