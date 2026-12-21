/**
 * Model conversion bridge: reads FBX / OBJ / BLEND with Assimp and writes a binary glTF (GLB) that the
 * gdx-gltf loader of the runtime already understands. Bones, skins and animation clips are kept.
 * Runs in the editor (import / export); exported games only load the generated .glb files.
 */
#include <jni.h>
#include <android/log.h>

#include <assimp/Exporter.hpp>
#include <assimp/Importer.hpp>
#include <assimp/postprocess.h>
#include <assimp/scene.h>

#include <exception>
#include <string>

#include "model_optimizer.h"

#define LOG_TAG "LuminaAssimp"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::string jstringToStd(JNIEnv *env, jstring value) {
    if (value == nullptr) return std::string();
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return std::string();
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_lumina_engine_runtime_d3_ModelImporter_nativeConvert(JNIEnv *env, jclass, jstring input, jstring output) {
    const std::string in = jstringToStd(env, input);
    const std::string out = jstringToStd(env, output);
    if (in.empty() || out.empty()) return env->NewStringUTF("empty input/output path");

    try {
        Assimp::Importer importer;
        importer.SetPropertyBool(AI_CONFIG_IMPORT_FBX_READ_TEXTURES, true);
        importer.SetPropertyBool(AI_CONFIG_IMPORT_FBX_PRESERVE_PIVOTS, false);
        importer.SetPropertyBool(AI_CONFIG_IMPORT_FBX_READ_ALL_GEOMETRY_LAYERS, true);

        // aiProcess_CalcTangentSpace is omitted on purpose: gdx-gltf derives tangents for normal-mapped
        // materials at load time, and generating them here doubles the per-vertex native storage.
        // aiProcess_JoinIdenticalVertices and aiProcess_ImproveCacheLocality are omitted as well: their
        // extra vertex/index copies raise the native peak memory on large imports without being needed
        // for the exported GLB (indices are already triangulated).
        const unsigned int flags =
                aiProcess_Triangulate |
                aiProcess_GenSmoothNormals |
                aiProcess_LimitBoneWeights |
                aiProcess_RemoveRedundantMaterials |
                aiProcess_FindInvalidData |
                aiProcess_ValidateDataStructure |
                // External textures (Meshy FBX / glTF packages): read them into the scene so the
                // optimizer can shrink them and the exported GLB stays self-contained on the phone.
                aiProcess_EmbedTextures;

        const aiScene *loaded = importer.ReadFile(in, flags);
        if (loaded == nullptr || loaded->mRootNode == nullptr) {
            const char *error = importer.GetErrorString();
            LOGE("import failed: %s (%s)", error == nullptr ? "unknown" : error, in.c_str());
            return env->NewStringUTF(error == nullptr ? "Assimp could not read the file" : error);
        }

        // Heavy Meshy-style models can freeze or close the mobile app when rendered at full resolution:
        // simplify dense meshes and shrink large embedded textures before writing the GLB.
        aiScene *scene = const_cast<aiScene *>(loaded);
        LuminaOptimizeStats stats;
        try {
            luminaOptimizeScene(scene, &stats);
        } catch (const std::exception &e) {
            LOGE("optimization failed: %s (%s)", e.what(), in.c_str());
            return env->NewStringUTF(e.what());
        } catch (...) {
            LOGE("optimization failed: unknown error (%s)", in.c_str());
            return env->NewStringUTF("Assimp could not optimize the model");
        }
        if (stats.trianglesBefore != stats.trianglesAfter || stats.texturesResized > 0) {
            LOGI("optimized %s: triangles %llu -> %llu, textures resized %d",
                 in.c_str(),
                 static_cast<unsigned long long>(stats.trianglesBefore),
                 static_cast<unsigned long long>(stats.trianglesAfter),
                 stats.texturesResized);
        }

        Assimp::Exporter exporter;
        Assimp::ExportProperties properties;
        // glTF only writes node TRS when animations exist unless this is set; set it so every converted
        // file keeps the same hierarchy layout and plays clips the same way.
        properties.SetPropertyBool("GLTF2_NODE_IN_TRS", true);
        // Textures were embedded at import time (aiProcess_EmbedTextures); the GLB exporter packs those
        // hidden "*id" textures into the BIN chunk so the converted file travels self-contained.
        const aiReturn result = exporter.Export(scene, "glb2", out, 0, &properties);
        if (result != AI_SUCCESS) {
            const char *error = exporter.GetErrorString();
            LOGE("export failed: %s (%s)", error == nullptr ? "unknown" : error, out.c_str());
            return env->NewStringUTF(error == nullptr ? "Assimp could not write the GLB" : error);
        }

        LOGI("converted %s -> %s", in.c_str(), out.c_str());
        return nullptr;
    } catch (const std::exception &e) {
        LOGE("conversion failed: %s (%s)", e.what(), in.c_str());
        return env->NewStringUTF(e.what());
    } catch (...) {
        LOGE("conversion failed: unknown error (%s)", in.c_str());
        return env->NewStringUTF("Assimp could not convert the model");
    }
}
