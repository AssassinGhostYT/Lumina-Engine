package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.utils.JsonValue;

import java.util.HashMap;
import java.util.Map;

/**
 * Generic PBR material importer that supports multiple JSON formats.
 * Can parse various material definition formats from different engines.
 * <p>
 * Supported formats:
 * <ul>
 *   <li>Format A: PM_ prefixed textures, BlendMode/ShadingModel scalars</li>
 *   <li>Format B: Albedo/Roughness/Normal texture keys, different scalar names</li>
 *   <li>Format C: Custom property overrides, various blend modes</li>
 * </ul>
 * </p>
 */
public class GenericPbrImporter implements MaterialImporter {

    @Override
    public boolean canHandle(JsonValue json) {
        if (json == null) return false;
        
        // Check for Format A: Has PM_ textured and Parameters with BlendMode
        JsonValue texturesA = json.get("Textures");
        JsonValue paramsA = json.get("Parameters");
        if (texturesA != null && texturesA.isObject() && paramsA != null && paramsA.isObject()) {
            // Check for PM_ keys or Albedo key
            JsonValue texObj = texturesA.asObject();
            if (texObj != null) {
                boolean hasPmFormat = texObj.get("PM_Diffuse") != null || texObj.get("Albedo") != null;
                if (hasPmFormat) return true;
            }
        }
        
        // Check for Format B: Has Albedo/Roughness/Normal keys without PM_ prefix
        JsonValue texturesB = json.get("Textures");
        if (texturesB != null && texturesB.isObject()) {
            JsonValue texObj = texturesB.asObject();
            if (texObj != null) {
                // Check for common PBR texture keys
                boolean hasPbrKeys = texObj.get("Albedo") != null 
                    || texObj.get("Roughness") != null 
                    || texObj.get("Normal") != null;
                if (hasPbrKeys) return true;
            }
        }
        
        // Check for Format C: Has Properties with BasePropertyOverrides
        JsonValue properties = json.get("Properties");
        if (properties != null && properties.isObject()) {
            JsonValue overrides = properties.get("BasePropertyOverrides");
            if (overrides != null && overrides.isObject()) return true;
        }
        
        return false;
    }

    @Override
    public Map<String, Object> parse(JsonValue json) {
        Map<String, Object> settings = new HashMap<>();
        
        if (json == null) return settings;
        
        // Detect format and parse accordingly
        if (canHandle(json)) {
            // Try Format A first (PM_ textures)
            JsonValue texturesA = json.get("Textures");
            if (texturesA != null && texturesA.isObject()) {
                JsonValue texObj = texturesA.asObject();
                
                // PM_ format or Albedo format
                String diffuse = texObj.get("PM_Diffuse") != null ? texObj.get("PM_Diffuse").asString()
                        : texObj.get("Albedo") != null ? texObj.get("Albedo").asString() : null;
                String normal = texObj.get("PM_Normals") != null ? texObj.get("PM_Normals").asString()
                        : texObj.get("Normal") != null ? texObj.get("Normal").asString() : null;
                String rma = texObj.get("PM_SpecularMasks") != null ? texObj.get("PM_SpecularMasks").asString() : null;
                
                settings.put("diffusePath", diffuse);
                settings.put("normalPath", normal);
                settings.put("rmaPath", rma);
            }
            
            // Format B: Albedo/Roughness/Normal
            if (settings.get("diffusePath") == null) {
                JsonValue texturesB = json.get("Textures");
                if (texturesB != null && texturesB.isObject()) {
                    JsonValue texObj = texturesB.asObject();
                    String diffuse = texObj.get("Albedo") != null ? texObj.get("Albedo").asString() : null;
                    String normal = texObj.get("Roughness") != null ? texObj.get("Roughness").asString() : null; // Roughness often used as height/normal fallback
                    String rma = texObj.get("RMA") != null ? texObj.get("RMA").asString() : null;
                    settings.put("diffusePath", diffuse);
                    settings.put("normalPath", normal);
                    settings.put("rmaPath", rma);
                }
            }
            
            // Parse Parameters
            JsonValue params = json.get("Parameters");
            if (params != null && params.isObject()) {
                settings.put("blendMode", params.get("BlendMode", 0));
                settings.put("shadingModel", params.get("ShadingModel", 0));
                
                // Scalars - check different possible names
                JsonValue scalars = params.get("Scalars");
                if (scalars != null && scalars.isObject()) {
                    // Different engines use different scalar names
                    settings.put("rougnessGamma", scalars.get("RougnessGamma", 10.0f));
                    settings.put("zMaskContrast", scalars.get("ZMaskContrast", 5.0f));
                    settings.put("refractionDepthBias", scalars.get("RefractionDepthBias", 0.0f));
                }
            }
            
            // Parse Properties
            JsonValue props = json.get("Properties");
            if (props != null && props.isObject()) {
                JsonValue overrides = props.get("BasePropertyOverrides");
                if (overrides != null && overrides.isObject()) {
                    settings.put("opacityMaskClipValue", overrides.get("OpacityMaskClipValue", 0.3333f));
                    settings.put("ditheredLODTransition", overrides.get("DitheredLODTransition", true));
                }
            }
        }
        
        return settings;
    }
}
