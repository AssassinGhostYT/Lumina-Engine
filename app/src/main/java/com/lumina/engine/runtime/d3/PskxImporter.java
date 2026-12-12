package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonValue;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PskxImporter - Extractor de metadatos para archivos .pskx.
 * <p>
 * El formato .pskx es un contenedor binario propietario. Este importador no
 * decodifica la malla (de eso se encarga {@link PskxConverter}), sino que
 * inspecciona el contenido en busca de cadenas legibles: rutas de texturas
 * (PNG/JPG/TGA/DDS), nombres de nodos/materiales y cadenas de version.
 * </p>
 * <p>
 * Implementa {@link MaterialImporter} por uniformidad con el resto de
 * importadores, pero trabaja sobre {@link FileHandle}, no sobre JSON.
 * </p>
 */
public class PskxImporter implements MaterialImporter {

    /** Rutas de textura tipicas encontradas dentro del bloque de texto del .pskx. */
    private static final Pattern TEXTURE_PATTERN = Pattern.compile(
            "/Game/[a-zA-Z0-9_/.-]+\\.(dxt|tga|dds|png|jpg)|" +
            "t_[a-zA-Z0-9_/\\-]+\\.(dxt|tga|dds|png)|" +
            "[a-zA-Z0-9_/\\-]+\\.(dds|tga|png|jpg)");

    /** Posibles etiquetas de nombre usadas por distintas versiones del exportador. */
    private static final Pattern NAME_PATTERN = Pattern.compile(
            "(?:name|nom)[\\s]*[:=][\\s]*([a-zA-Z0-9_/\\-]+)", Pattern.CASE_INSENSITIVE);

    /** Indicadores de version / build. */
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "(?:version|build)[\\s]*[:=]?[\\s]*[0-9]+", Pattern.CASE_INSENSITIVE);

    /** This importer does not consume JSON material definitions. */
    @Override
    public boolean canHandle(JsonValue json) {
        return false;
    }

    /** Not applicable: .pskx is a binary mesh file, not a material JSON. */
    @Override
    public Map<String, Object> parse(JsonValue json) {
        return new HashMap<>();
    }

    /**
     * Inspecciona un archivo .pskx y devuelve los metadatos encontrados.
     *
     * @param fileHandle archivo .pskx a analizar
     * @return mapa con metadatos; {@code success=false} y {@code error} si falla
     */
    public Map<String, Object> transform(FileHandle fileHandle) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        result.put("format", "pskx");

        if (fileHandle == null || !fileHandle.exists()) {
            result.put("error", "File not found");
            return result;
        }

        try {
            byte[] fileBytes = fileHandle.readBytes();
            result.put("fileSize", (long) fileBytes.length);

            // Texto ASCII del archivo para localizar cadenas legibles.
            String content = new String(fileBytes, StandardCharsets.US_ASCII);

            boolean hasLegibleText = content.contains("ACTR")
                    || content.contains("PNTS")
                    || content.contains("MATERIAL")
                    || content.contains("VTXW")
                    || content.contains("FACE");
            result.put("hasLegibleText", hasLegibleText);

            // Extraer rutas de texturas.
            Set<String> foundTextures = new HashSet<>();
            Matcher texMatcher = TEXTURE_PATTERN.matcher(content);
            while (texMatcher.find()) {
                foundTextures.add(texMatcher.group());
            }
            if (!foundTextures.isEmpty()) {
                result.put("texturesFound", foundTextures);
                result.put("textureCount", foundTextures.size());
            }

            // Extraer nombres de nodos / materiales.
            Set<String> foundNames = new HashSet<>();
            Matcher nameMatcher = NAME_PATTERN.matcher(content);
            while (nameMatcher.find()) {
                foundNames.add(nameMatcher.group(1));
            }
            if (!foundNames.isEmpty()) {
                result.put("namesFound", foundNames);
                result.put("nameCount", foundNames.size());
            }

            // Version / build si aparece.
            Matcher verMatcher = VERSION_PATTERN.matcher(content);
            if (verMatcher.find()) {
                result.put("versionInfo", verMatcher.group());
            }

            // Puntuacion de exito.
            int successScore = 0;
            if (fileBytes.length > 4) successScore++;
            if (!foundTextures.isEmpty()) successScore++;
            if (!foundNames.isEmpty()) successScore++;

            result.put("successScore", successScore);
            result.put("success", successScore >= 1);
            if (successScore >= 1) {
                result.put("message", "Archivo .pskx analizado - se extrajeron metadatos");
            } else {
                result.put("message", "Archivo .pskx analizado - sin metadatos reconocibles");
            }

        } catch (Exception e) {
            result.put("error", String.valueOf(e.getMessage()));
            result.put("success", false);
        }

        return result;
    }
}