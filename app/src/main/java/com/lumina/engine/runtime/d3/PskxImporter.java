package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonValue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PskxImporter - Transformador de archivos .pskx a formatos compatibles con Lumina Engine.
 * <p>
 * Este importador intenta extraer información de archivos .pskx (formato binario usado
 * por S.T.A.L.K.E.R. y juegos derivados) y convertirla a una estructura que Lumina
 * Engine pueda utilizar para importación posterior.
 * <p>
 * <strong>NOTA:</strong> El formato .pskx no está documentado públicamente. Este importador
 * extrae lo que es legible en el archivo y proporciona una estructura de mapeo. Para
 * soporte completo se requiere reverse engineering del formato binario.
 * </p>
 */
public class PskxImporter implements MaterialImporter {

    /** Patrones comunes que se pueden encontrar en archivos .pskx */
    private static final Pattern TEXTURE_PATTERN = Pattern.compile(
            "/Game/[a-zA-Z0-9_/.-]+\\.(dxt|tga|dds|png|jpg)|" +
            "t_[a-zA-Z0-9_/\\-]+\\.(dxt|tga|dds|png)|" +
            "[a-zA-Z0-9_/\\-]+\\.(dds|tga|png|jpg)");

    private static final Pattern NAME_PATTERN = Pattern.compile(
            "name[\\s]:?[\\s]*([a-zA-Z0-9_/\\-]+)|" +
            "nom[\\s]:?[\\s]*([a-zA-Z0-9_/\\-]+)");

    /** Intenta transformar un archivo .pskx a un mapa de datos compatibles con Lumina Engine.
     * <p>
     * <ul>
     *   <li>Extrae rutas de texturas si están en formato texto dentro del archivo</li>
     *   <li>Extrae nombres de modelos o nodos</li>
     *   <li>Proporciona metadatos sobre el archivo</li>
 * </ul>
     * </p>
     *
     * @param fileHandle El archivo .pskx a transformar
     * @return Mapa con datos transformados o metadatos de error
     */
    public Map<String, Object> transform(FileHandle fileHandle) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        result.put("format", "pskx");

        File file = fileHandle.file();
        if (!file.exists()) {
            result.put("error", "File not found: " + file.getAbsolutePath());
            return result;
        }

        try {
            long fileSize = file.length();
            result.put("fileSize", fileSize);

            // Leer contenido del archivo como bytes
            ByteBuffer fileBytes = java.nio.ByteBuffer.allocate((int) fileSize);
            java.io.FileInputStream fis = new java.io.FileInputStream(file.getAbsolutePath());
            fis.read(fileBytes);
            fis.close();

            // Convertir a String para análisis de texto legible
            String content = new String(java.nio.charset.StandardCharsets.US_ASCII)
                    .bufferToString(java.nio.ByteBuffer.wrap(fileBytes));

            // Verificar firma del archivo buscando patrones conocidos
            boolean hasLegibleText = content.contains("PSKX") || content.contains("BINARY_FORMAT")
                    || content.contains("XRAY") || content.contains("MATERIAL");

            result.put("hasLegibleText", hasLegibleText);

            // Extraer nombres de texturas usando patrones regex
            Matcher texMatcher = TEXTURE_PATTERN.matcher(content);
            java.util.Set<String> foundTextures = new java.util.HashSet<>();

            while (texMatcher.find()) {
                foundTextures.add(texMatcher.group());
            }

            if (!foundTextures.isEmpty()) {
                result.put("texturesFound", foundTextures);
                result.put("textureCount", foundTextures.size());
            }

            // Extraer nombres de nodos o materiales usando patrones NAME_PATTERN
            Matcher nameMatcher = NAME_PATTERN.matcher(content);
            java.util.Set<String> foundNames = new java.util.HashSet<>();

            while (nameMatcher.find()) {
                foundNames.add(nameMatcher.group(1));
            }

            if (!foundNames.isEmpty()) {
                result.put("namesFound", foundNames);
                result.put("nameCount", foundNames.size());
            }

            // Determinar nivel de éxito basado en qué fue encontrado
            int successScore = 0;
            if (hasLegibleText) successScore++;
            if (foundTextures.size() > 0) successScore++;
            if (foundNames.size() > 0) successScore++;

            result.put("successScore", successScore);

            if (successScore >= 2) {
                result.put("success", true);
                result.put("message", "Archivo .pskx analizado - se encontraron indicadores de contenido legible");
            } else if (successScore == 1) {
                result.put("success", false);
                result.put("message", "Archivo .pskx analizado - se encontraron algunos indicadores legibles");
            } else {
                result.put("success", false);
                result.put("message", "Archivo .pskx analizado - no se encontraron indicadores legibles claros");
            }
        } catch (Exception e) {
            result.put("error", e.getMessage());
            result.put("success", false);
        }

        return result;
    }

    /** Convierte la información extraída a una estructura compatible con Lumina Engine.
     * <p>
     * <strong>IMPORTANTE:</strong> Este método proporciona una estructura de mapeo
     * basada en lo extraído del archivo .pskx. Los datos reales de transformación
     * requerirían reverse engineering del formato binario completo.
 * </p>
     */
    public Map<String, Object> toLuminaFormat(FileHandle fileHandle) {
        Map<String, Object> luminaFormat = new HashMap<>();
        luminaFormat.put("format", "pskx-converted");
        luminaFormat.put("conversionSuccessful", false);

        File file = fileHandle.file();
        if (!file.exists()) return luminaFormat;

        try {
            String content = java.nio.file.Files.readString(file.toPath());

            // Extraer rutas de texturas usando patrones avanzados
            Pattern texturePattern = Pattern.compile(
                    "/Game/[a-zA-Z0-9_/.-]+\\.(dxt|tga|dds|png|jpg)|" +
                    "t_[a-zA-Z0-9_/\\-]+\\.(dxt|tga|dds|png)|" +
                    "[a-zA-Z0-9_/\\-]+\\.(dds|tga|png|jpg)");

            Matcher texMatcher = texturePattern.matcher(content);
            java.util.List<String> texturePaths = new java.util.ArrayList<>();

            while (texMatcher.find()) {
                texturePaths.add(texMatcher.group());
            }

            if (!texturePaths.isEmpty()) {
                luminaFormat.put("textureCount", texturePaths.size());
                luminaFormat.put("texturePaths", texturePaths);
                luminaFormat.put("conversionSuccessful", true);
            } else {
                // Patrón alternativo para nombres de texturas
                Pattern altPattern = Pattern.compile(
                        "t_[a-zA-Z0-9_/\\-]+\\.(dxt|tga|dds|png)|" +
                        "[a-zA-Z0-9_/\\-]+\\.(dxt|tga|dds|png)");

                Matcher altMatcher = altPattern.matcher(content);

                while (altMatcher.find()) {
                    luminaFormat.put("rawTextureMatch", altMatcher.group());
                }
            }

            // Extraer nombres de materiales o nodos
            Pattern namePattern = Pattern.compile(
                    "name[\\s]:?[\\s]*([a-zA-Z0-9_/\\-]+)|" +
                    "nom[\\s]:?[\\s]*([a-zA-Z0-9_/\\-]+)");

            Matcher nameMatcher = namePattern.matcher(content);
            java.util.List<String> foundNames = new java.util.ArrayList<>();

            while (nameMatcher.find()) {
                foundNames.add(nameMatcher.group(1));
            }

            if (!foundNames.isEmpty()) {
                luminaFormat.put("nameCount", foundNames.size());
                luminaFormat.put("foundNames", foundNames);
            }

            // Buscar indicadores de versión o tipo
            Pattern versionPattern = Pattern.compile(
                    "version[\\s]:?[\\s]*[0-9]+|build[\\s]:?[\\s]*[0-9]+", Pattern.CASE_INSENSITIVE);

            Matcher verMatcher = versionPattern.matcher(content);

            if (verMatcher.find()) {
                luminaFormat.put("versionInfo", verMatcher.group());
            }

            // Determinar éxito general
            int successCount = 0;
            if (texturePaths.size() > 0) successCount++;
            if (!foundNames.isEmpty()) successCount++;
            if (verMatcher.find()) successCount++;

            luminaFormat.put("successCount", successCount);
            if (successCount >= 1) {
                luminaFormat.put("conversionSuccessful", true);
                luminaFormat.put("message", "Transformación parcial exitosa - se extrajeron algunos datos del archivo .pskx");
            } else {
                luminaFormat.put("message", "No se pudieron extraer datos identificables del archivo .pskx");
            }
        } catch (Exception e) {
            luminaFormat.put("error", e.getMessage());
        }

        return luminaFormat;
    }

    @Override
    public boolean canHandle(JsonValue json) {
        return false;
    }
}
