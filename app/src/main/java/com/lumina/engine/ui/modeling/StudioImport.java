package com.lumina.engine.ui.modeling;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Pure-Java Wavefront OBJ importer producing an editable mesh object. */
final class StudioImport {
    private static final int MAX_VERTICES = 200000;
    private static final int MAX_FACES = 200000;
    private static final int MAX_FACE_VERTS = 4096;
    private static final long MAX_FILE_BYTES = 64L * 1024L * 1024L;
    private static final int MAX_NAME = 48;

    private StudioImport() {}

    /** Loads the first/only object geometry in a Wavefront OBJ file as an IMPORTED studio object. */
    static StudioObject importObj(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("OBJ file not found");
        if (file.length() > MAX_FILE_BYTES) throw new IOException("OBJ file too large");
        ArrayList<float[]> vertices = new ArrayList<>();
        ArrayList<int[]> faces = new ArrayList<>();
        String objectName = "";
        String groupName = "";
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            int lineCount = 0;
            while ((line = reader.readLine()) != null) {
                if (++lineCount > MAX_FACES * 8 + 500000) throw new IOException("OBJ has too many lines");
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                String[] parts = trimmed.split("\\s+");
                if (parts.length == 0) continue;
                if ("v".equals(parts[0])) {
                    if (vertices.size() >= MAX_VERTICES) throw new IOException("OBJ has too many vertices");
                    if (parts.length < 4) throw new IOException("Malformed vertex");
                    float x = parseFloat(parts[1]);
                    float y = parseFloat(parts[2]);
                    float z = parseFloat(parts[3]);
                    vertices.add(new float[]{x, y, z});
                } else if ("f".equals(parts[0])) {
                    if (faces.size() >= MAX_FACES) throw new IOException("OBJ has too many faces");
                    if (parts.length < 4 || parts.length > MAX_FACE_VERTS + 1) {
                        throw new IOException("Malformed face");
                    }
                    int[] raw = new int[parts.length - 1];
                    int count = 0;
                    for (int i = 1; i < parts.length; i++) {
                        int index = parseFaceIndex(parts[i], vertices.size());
                        if (index < 0) throw new IOException("Face index out of range");
                        if (count > 0 && raw[count - 1] == index) continue;
                        raw[count++] = index;
                    }
                    if (count > 1 && raw[0] == raw[count - 1]) count--;
                    if (count < 3) continue;
                    int[] clean = new int[count];
                    int outCount = 0;
                    for (int i = 0; i < count; i++) {
                        int value = raw[i];
                        boolean duplicate = false;
                        for (int j = 0; j < outCount; j++) {
                            if (clean[j] == value) {
                                duplicate = true;
                                break;
                            }
                        }
                        if (!duplicate) clean[outCount++] = value;
                    }
                    if (outCount < 3) continue;
                    int[] face = new int[outCount];
                    System.arraycopy(clean, 0, face, 0, outCount);
                    faces.add(face);
                } else if ("o".equals(parts[0])) {
                    if (objectName.isEmpty()) objectName = joinName(parts);
                } else if ("g".equals(parts[0])) {
                    if (groupName.isEmpty()) groupName = joinName(parts);
                }
                // vt, vn, s, usemtl, mtllib and unknown directives are ignored.
            }
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("Malformed OBJ file", e);
        }
        if (vertices.size() < 3 || faces.isEmpty()) throw new IOException("OBJ has no usable geometry");
        float[] positions = new float[vertices.size() * 3];
        for (int i = 0; i < vertices.size(); i++) {
            float[] v = vertices.get(i);
            positions[i * 3] = v[0];
            positions[i * 3 + 1] = v[1];
            positions[i * 3 + 2] = v[2];
        }
        int[][] faceArray = faces.toArray(new int[faces.size()][]);
        EditableMesh mesh = EditableMesh.fromPolygons(StudioPrimitive.IMPORTED, positions, faceArray, false);
        if (mesh == null) throw new IOException("Could not build mesh from OBJ");

        StudioObject object = new StudioObject(StudioPrimitive.IMPORTED, 0f, 0f, 0f);
        object.mesh = mesh;
        object.meshEdited = true;
        object.meshTopologyEdited = true;
        object.mesh.revision = 1;
        String name = objectName.isEmpty() ? groupName : objectName;
        if (name.isEmpty()) {
            name = stripExtension(file.getName());
        }
        object.name = sanitizeName(name);
        return object;
    }

    static String sanitizeName(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length() && sb.length() < MAX_NAME; i++) {
            char ch = value.charAt(i);
            if (ch >= 32 && ch != 127) sb.append(ch);
        }
        return sb.toString().trim();
    }

    private static int parseFaceIndex(String token, int vertexCount) {
        if (token == null || token.isEmpty()) return -1;
        int slash = token.indexOf('/');
        String raw = slash < 0 ? token : token.substring(0, slash);
        if (raw.isEmpty()) return -1;
        int index;
        try {
            index = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return -1;
        }
        if (index == 0) return -1;
        if (index < 0) {
            index = vertexCount + index;
        } else {
            index -= 1;
        }
        if (index < 0 || index >= vertexCount) return -1;
        return index;
    }

    private static float parseFloat(String token) throws IOException {
        float value;
        try {
            value = Float.parseFloat(token);
        } catch (NumberFormatException e) {
            throw new IOException("Malformed number in OBJ");
        }
        if (!Float.isFinite(value)) throw new IOException("Non-finite number in OBJ");
        return value;
    }

    private static String joinName(String[] parts) {
        if (parts.length < 2) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < parts.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    private static String stripExtension(String name) {
        if (name == null) return "obj";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
