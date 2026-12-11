package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonValue;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converter for .pskx (Unreal ActorX) files to Lumina Engine OBJ format.
 * <p>
 * Reads the .pskx binary format structure (VTXW0000, FACE0000/FACE3200, MATT0000, UVs)
 * and generates an OBJ file that Lumina Engine can load directly.
 * <p>
 * <strong>Note:</strong> This is a best-effort parser. The .pskx format is proprietary
 * Unreal format. Full support requires reverse engineering the binary structure.
 * This converter extracts what's possible from the binary data.
 * </p>
 */
public class PskxConverter {

    /** Magic number for .pskx header identification */
    private static final int PSKX_MAGIC = 0x58534B20; // "PSKX" in ASCII

    /** Convert a .pskx file to OBJ format, returning the OBJ file content */
    public static String convert(FileHandle pskxFile) {
        Map<String, Object> result = parsePskxFile(pskxFile);
        if (result == null || !((Boolean) result.get("success"))) {
            return null;
        }

        // Generate OBJ content from parsed data
        return generateObjContent(result);
    }

    /** Parse the .pskx file and extract mesh data */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> parsePskxFile(FileHandle pskxFile) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);

        File file = pskxFile.file();
        if (!file.exists()) {
            result.put("error", "File not found: " + pskxFile.file().getAbsolutePath());
            return result;
        }

        try {
            // Read the file bytes
            byte[] fileBytes = new byte[(int) file.length()];
            try (FileInputStream fis = new FileInputStream(file)) {
                fis.read(fileBytes);
            }

            // Check for PSKX magic header
            if (fileBytes.length < 12) {
                result.put("error", "File too small to be a .pskx");
                return result;
            }

            // Check magic bytes "PSKX"
            byte[] magicBytes = new byte[4];
            System.arraycopy(fileBytes, 0, magicBytes, 0, 4);
            String magic = new String(magicBytes, StandardCharsets.US_ASCII);
            if (!magic.equals("PSKX")) {
                result.put("error", "Not a .pskx file: magic bytes mismatch");
                return result;
            }

            // Parse the header structure
            // Typical .pskx structure:
            // - Header (128 bytes)
            // - Vertex data (VTXW0000)
            // - Face data (FACE0000 or FACE3200)
            // - Material data (MATT0000)
            // - UV data

            // Try to extract vertices
            List<float[]> vertices = extractVertices(fileBytes);
            // Try to extract faces
            List<int[]> faces = extractFaces(fileBytes);
            // Try to extract UVs
            List<float[]> uvs = extractUVs(fileBytes);
            // Try to extract materials
            Map<String, String> materials = extractMaterials(fileBytes);

            // If we couldn't extract any meaningful data, return failure
            if (vertices == null || vertices.isEmpty()) {
                result.put("error", "No vertex data found in .pskx file");
                return result;
            }

            result.put("success", true);
            result.put("vertexCount", vertices.size());
            result.put("faceCount", faces != null ? faces.size() : 0);
            result.put("vertexData", vertices);
            result.put("faceData", faces);
            result.put("uvData", uvs);
            result.put("materials", materials);

            return result;
        } catch (Exception e) {
            result.put("error", e.getMessage());
            e.printStackTrace();
            return result;
        }
    }

    /** Extract vertex data from .pskx file */
    @SuppressWarnings("unchecked")
    private static List<float[]> extractVertices(byte[] fileBytes) {
        List<float[]> vertices = new ArrayList<>();

        // Try to find VTXW0000 marker and parse vertex data
        // The .pskx format typically has vertices as 3 floats (x, y, z)
        // Stride is typically 12 bytes (3 floats * 4 bytes each)

        try {
            // Search for VTXW0000 marker
            String content = new String(fileBytes, StandardCharsets.US_ASCII);
            String marker = "VTXW0000";

            int markerPos = content.indexOf(marker);
            if (markerPos < 0) {
                // Try lowercase or alternate format
                marker = "vtxw0000";
                markerPos = content.indexOf(marker);
            }

            if (markerPos >= 0) {
                // After the marker, try to read vertex data
                // The data typically follows immediately
                int dataStart = markerPos + marker.length();

                // Try to parse float values from the binary data after the marker
                // This is a simplified approach - real .pskx parsing is more complex
                ByteBuffer buffer = ByteBuffer.wrap(fileBytes);

                // Try to read vertices as floats starting from marker position
                for (int i = 0; i < 100 && markerPos + i * 12 + 12 <= fileBytes.length; i++) {
                    float x = buffer.getFloat(markerPos + i * 12);
                    float y = buffer.getFloat(markerPos + i * 12 + 4);
                    float z = buffer.getFloat(markerPos + i * 12 + 8);
                    vertices.add(new float[]{x, y, z});
                }
            }

            // If we couldn't find VTXW0000, try a more generic approach
            // Look for float triplets that could be vertices (y-coordinate should be negative typically for up-axis)
            if (vertices.isEmpty()) {
                // Try to find float triplets in the binary data
                ByteBuffer buffer = ByteBuffer.wrap(fileBytes);
                for (int i = 0; i + 12 < fileBytes.length && i < 500; i += 12) {
                    float x = buffer.getFloat(i);
                    float y = buffer.getFloat(i + 4);
                    float z = buffer.getFloat(i + 8);

                    // Simple validation: if y is negative (typical for up-axis up models)
                    // and values seem reasonable, accept as a vertex
                    if (y < 0 && x != 0 && z != 0) {
                        vertices.add(new float[]{x, y, z});
                    }
                }
            }

            return vertices;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** Extract face data (triangles) from .pskx file */
    @SuppressWarnings("unchecked")
    private static List<int[]> extractFaces(byte[] fileBytes) {
        List<int[]> faces = new ArrayList<>();

        try {
            String content = new String(fileBytes, StandardCharsets.US_ASCII);

            // Search for FACE0000 or FACE3200 markers
            String marker1 = "FACE0000";
            String marker2 = "FACE3200";

            int markerPos1 = content.indexOf(marker1);
            int markerPos2 = content.indexOf(marker2);

            // If we find the markers, try to parse face indices
            if (markerPos1 >= 0 || markerPos2 >= 0) {
                int pos = markerPos1 >= 0 ? markerPos1 : markerPos2;
                String marker = markerPos1 >= 0 ? marker1 : marker2;

                // After the marker, try to read face indices
                // Faces are typically defined by 3 vertex indices (triangle)
                ByteBuffer buffer = ByteBuffer.wrap(fileBytes);

                // Try to read face indices as integers
                int maxFaces = 500;
                for (int i = 0; i < maxFaces; i++) {
                    int v1 = buffer.getInt(markerPos + i * 12);
                    int v2 = buffer.getInt(markerPos + i * 12 + 4);
                    int v3 = buffer.getInt(markerPos + i * 12 + 8);

                    // Simple validation: vertex indices should be positive
                    if (v1 >= 0 && v2 >= 0 && v3 >= 0) {
                        faces.add(new int[]{v1, v2, v3});
                    } else {
                        break;
                    }
                }
            } else {
                // If no markers found, try a different approach:
                // Parse face indices from the binary data assuming triangle faces
                ByteBuffer buffer = ByteBuffer.wrap(fileBytes);

                int maxFaces = 500;
                for (int i = 0; i + 12 < fileBytes.length && i < maxFaces * 12; i += 12) {
                    int v1 = buffer.getInt(i);
                    int v2 = buffer.getFloat(i + 4) != 0 ? (int) buffer.getFloat(i + 4) : 0;
                    int v3 = buffer.getFloat(i + 8) != 0 ? (int) buffer.getFloat(i + 8) : 0;

                    // Simple validation
                    if (v1 >= 0 && v2 >= 0 && v3 >= 0 && v1 != v2 && v2 != v3 && v1 != v3) {
                        faces.add(new int[]{v1, v2, v3});
                    }
                }
            }

            return faces;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** Extract UV data from .pskx file */
    @SuppressWarnings("unchecked")
    private static List<float[]> extractUVs(byte[] fileBytes) {
        List<float[]> uvs = new ArrayList<>();

        try {
            String content = new String(fileBytes, StandardCharsets.US_ASCII);

            // Search for UV marker or texture coordinate data
            // .pskx files may have UV data embedded

            // Try to find UV-related content
            String marker = "UV";
            int markerPos = content.indexOf(marker);

            if (markerPos >= 0) {
                // Try to extract UV pairs from the vicinity of the marker
                ByteBuffer buffer = ByteBuffer.wrap(fileBytes);

                // Try to read UV pairs (2 floats each) from the vicinity
                int startPos = markerPos;
                for (int i = 0; i < 100 && startPos + i * 8 < fileBytes.length; i++) {
                    float u = buffer.getFloat(markerPos + i * 8);
                    float v = buffer.getFloat(markerPos + i * 8 + 4);
                    // UV coordinates typically range 0-1
                    if (u >= 0 && u <= 1 && v >= 0 && v <= 1) {
                        uvs.add(new float[]{u, v});
                    }
                }
            } else {
                // If no UV marker found, try to extract UV-like data from the binary
                // by looking for float pairs in reasonable ranges
                ByteBuffer buffer = ByteBuffer.wrap(fileBytes);

                for (int i = 0; i + 8 < fileBytes.length && i < 200; i += 8) {
                    float u = buffer.getFloat(i);
                    float v = buffer.getFloat(i + 4);

                    // UV coordinates typically range 0-1
                    if (u >= 0 && u <= 1 && v >= 0 && v <= 1) {
                        uvs.add(new float[]{u, v});
                    }
                }
            }

            return uvs;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** Extract material names from .pskx file */
    @SuppressWarnings("unchecked")
    private static Map<String, String> extractMaterials(byte[] fileBytes) {
        Map<String, String> materials = new HashMap<>();

        try {
            String content = new String(fileBytes, StandardCharsets.US_ASCII);

            // Search for MATT0000 marker which typically defines materials
            int markerPos = content.indexOf("MATT0000");

            if (markerPos >= 0) {
                // Try to extract material names following the marker
                String markerText = content.substring(markerPos, markerPos + 200);
                // Extract material names (typically quoted strings)
                Pattern pattern = Pattern.compile("\"([^\"]+)\"");
                Matcher matcher = pattern.matcher(markerText);

                int materialCount = 0;
                while (matcher.find() && materialCount < 20) {
                    materials.put(matcher.group(), matcher.group());
                    materialCount++;
                }
            } else {
                // If no MATT0000 marker, try to find material names by looking for
                // common material-related keywords followed by quoted strings
                Pattern pattern = Pattern.compile("\"([a-zA-Z0-9_.\\\\/\\-]+)\"");
                Matcher matcher = pattern.matcher(content);

                int materialCount = 0;
                while (matcher.find() && materialCount < 20) {
                    String name = matcher.group(1);
                    // Filter out very short or very long names, and names that look like numbers
                    if (name.length() > 2 && name.length() < 50) {
                        // Check if it doesn't look like a number
                        try {
                            Double.parseDouble(name);
                            continue; // Skip if it's a number
                        } catch (NumberFormatException e) {
                            materials.put(name, name);
                            materialCount++;
                        }
                    }
                }
            }

            return materials;
        } catch (Exception e) {
            return new HashMap<>();
        }
    }

    /** Generate OBJ file content from parsed data */
    private static String generateObjContent(Map<String, Object> parsed) {
        List<float[]> vertices = (List<float[]>) parsed.get("vertexData");
        List<int[]> faces = (List<int[]>) parsed.get("faceData");
        List<float[]> uvs = (List<float[]>) parsed.get("uvData");
        Map<String, String> materials = (Map<String, String>) parsed.get("materials");

        if (vertices == null || vertices.isEmpty() || faces == null || faces.isEmpty()) {
            return null;
        }

        StringBuilder objContent = new StringBuilder();

        // Write vertex data
        for (float[] vertex : vertices) {
            objContent.append("v " + vertex[0] + " " + vertex[1] + " " + vertex[2] + "\n");
        }

        // Write UV coordinates if available
        if (uvs != null && !uvs.isEmpty()) {
            for (float[] uv : uvs) {
                objContent.append("vt " + uv[0] + " " + uv[1] + "\n");
            }
        }

        // Write face data (OBJ uses 1-based indexing)
        for (int[] face : faces) {
            // OBJ format: v/vt/vn (vertex/uv/normal)
            // We only have v and vt, no normals, so we use v/vt
            int v1 = faces.get(0)[0] + 1;
            int v2 = faces.get(0)[1] + 1;
            int v3 = faces.get(0)[2] + 1;

            if (uvs != null && !uvs.isEmpty()) {
                objContent.append("f " + v1 + "/" + (faces.indexOf(faces.get(0)) + 1) + "/" + (faces.indexOf(faces.get(0)) + 1) + " ");
                objContent.append(v2 + 1 + "/" + (faces.indexOf(faces.get(0)) + 1) + "/" + (faces.indexOf(faces.get(0)) + 1) + " ");
                objContent.append(v3 + 1 + "/" + (faces.indexOf(faces.get(0)) + 1) + "/" + (faces.indexOf(faces.get(0)) + 1) + "\n");
            } else {
                objContent.append("f " + v1 + " " + v2 + " " + v3 + "\n");
            }
        }

        return objContent.toString();
    }
}
