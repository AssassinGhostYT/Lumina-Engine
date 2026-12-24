#include "model_optimizer.h"

#include <assimp/scene.h>
#include <assimp/mesh.h>
#include <assimp/texture.h>

#include "meshoptimizer.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <vector>

// Decode embedded FBX / glTF images and re-encode the downscaled copies. STB_IMAGE_STATIC keeps these helpers
// private to this translation unit (Assimp has its own copy of the image decoder).
#define STB_IMAGE_IMPLEMENTATION
#define STB_IMAGE_STATIC
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-function"
#include "stb_image.h"
#pragma GCC diagnostic pop

#define STB_IMAGE_WRITE_IMPLEMENTATION
#define STB_IMAGE_WRITE_STATIC
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-function"
#include "stb_image_write.h"
#pragma GCC diagnostic pop

namespace {

// Phone-friendly limits: a ~600k triangle / 4K texture export shrinks to ~100k triangles and 1K textures.
constexpr size_t kSimplifyTriggerTriangles = 150000;
constexpr size_t kMaxTriangles = 100000;
constexpr int kMaxTextureSize = 1024;
constexpr float kSimplifyTargetError = 0.05f;
// Attribute-aware simplification allocates extra per-vertex temporary data; very dense Meshy-style
// meshes simplify by position only to keep the peak memory of an import bounded on mobile.
constexpr size_t kAttributeSimplifyMaxVertices = 300000;

bool isTriangleMesh(const aiMesh* mesh) {
    if (mesh == nullptr || mesh->mVertices == nullptr || mesh->mNumVertices < 3 || mesh->mNumFaces == 0) return false;
    for (unsigned int f = 0; f < mesh->mNumFaces; ++f) {
        const aiFace& face = mesh->mFaces[f];
        if (face.mNumIndices != 3 || face.mIndices == nullptr) return false;
        for (unsigned int k = 0; k < 3; ++k) {
            if (face.mIndices[k] >= mesh->mNumVertices) return false;
        }
    }
    return true;
}

template <typename T>
T* remapArray(const T* source, size_t oldCount, size_t newCount, const std::vector<unsigned int>& remap) {
    if (source == nullptr || newCount == 0) return nullptr;
    T* out = new T[newCount];
    for (size_t i = 0; i < oldCount; ++i) {
        unsigned int mapped = remap[i];
        if (mapped < newCount) out[mapped] = source[i];
    }
    return out;
}

template <typename T>
void replaceRemapped(T*& field, size_t oldCount, size_t newCount, const std::vector<unsigned int>& remap) {
    if (field == nullptr) return;
    T* replacement = remapArray(field, oldCount, newCount, remap);
    delete[] field;
    field = replacement;
}

void remapAnimMesh(aiAnimMesh* anim, size_t oldCount, size_t newCount, const std::vector<unsigned int>& remap) {
    if (anim == nullptr) return;
    replaceRemapped(anim->mVertices, oldCount, newCount, remap);
    replaceRemapped(anim->mNormals, oldCount, newCount, remap);
    replaceRemapped(anim->mTangents, oldCount, newCount, remap);
    replaceRemapped(anim->mBitangents, oldCount, newCount, remap);
    for (unsigned int c = 0; c < AI_MAX_NUMBER_OF_COLOR_SETS; ++c)
        replaceRemapped(anim->mColors[c], oldCount, newCount, remap);
    for (unsigned int c = 0; c < AI_MAX_NUMBER_OF_TEXTURECOORDS; ++c)
        replaceRemapped(anim->mTextureCoords[c], oldCount, newCount, remap);
    anim->mNumVertices = static_cast<unsigned int>(newCount);
}

/** Decimates one mesh towards targetFaces and compacts its vertex streams. Returns the new face count. */
size_t simplifyMesh(aiMesh* mesh, size_t targetFaces) {
    const size_t vertexCount = mesh->mNumVertices;
    const size_t faceCount = mesh->mNumFaces;
    if (targetFaces >= faceCount) return faceCount;
    if (targetFaces < 1) targetFaces = 1;
    // Morph targets share the host mesh vertex layout; don't compact the host if a file has mismatched counts.
    for (unsigned int a = 0; a < mesh->mNumAnimMeshes; ++a) {
        aiAnimMesh* anim = mesh->mAnimMeshes[a];
        if (anim != nullptr && anim->mNumVertices != vertexCount) return faceCount;
    }

    std::vector<unsigned int> indices(faceCount * 3);
    for (size_t f = 0; f < faceCount; ++f) {
        const aiFace& face = mesh->mFaces[f];
        indices[f * 3] = face.mIndices[0];
        indices[f * 3 + 1] = face.mIndices[1];
        indices[f * 3 + 2] = face.mIndices[2];
    }
    for (size_t i = 0; i < vertexCount; ++i) {
        const aiVector3D& p = mesh->mVertices[i];
        if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z)) return faceCount;
    }

    const bool useAttributes = mesh->HasNormals() && vertexCount <= kAttributeSimplifyMaxVertices;
    std::vector<float> attributes;
    const float* attributeData = nullptr;
    float attributeWeights[3] = {0.5f, 0.5f, 0.5f};
    if (useAttributes) {
        attributes.resize(vertexCount * 3);
        for (size_t i = 0; i < vertexCount; ++i) {
            const aiVector3D& n = mesh->mNormals[i];
            attributes[i * 3] = n.x;
            attributes[i * 3 + 1] = n.y;
            attributes[i * 3 + 2] = n.z;
        }
        attributeData = attributes.data();
    }

    std::vector<unsigned int> result(indices.size());
    size_t newIndexCount = 0;
    if (useAttributes) {
        newIndexCount = meshopt_simplifyWithAttributes(
                result.data(), indices.data(), indices.size(),
                &mesh->mVertices[0].x, vertexCount, sizeof(aiVector3D),
                attributeData, 3 * sizeof(float), attributeWeights, 3, nullptr,
                targetFaces * 3, kSimplifyTargetError, 0, nullptr);
    } else {
        newIndexCount = meshopt_simplify(
                result.data(), indices.data(), indices.size(),
                &mesh->mVertices[0].x, vertexCount, sizeof(aiVector3D),
                targetFaces * 3, kSimplifyTargetError, 0, nullptr);
    }
    if (newIndexCount == 0 || newIndexCount >= indices.size()) return faceCount;
    newIndexCount -= newIndexCount % 3;
    if (newIndexCount == 0) return faceCount;
    result.resize(newIndexCount);
    result.shrink_to_fit();
    // Release the temporary index and attribute buffers before allocating compacted arrays.
    std::vector<unsigned int>().swap(indices);
    std::vector<float>().swap(attributes);

    std::vector<unsigned int> remap(vertexCount, ~0u);
    unsigned int unique = 0;
    for (unsigned int index : result) {
        if (index >= vertexCount) return faceCount;
        if (remap[index] == ~0u) remap[index] = unique++;
    }
    if (unique == 0) return faceCount;
    for (unsigned int& index : result) index = remap[index];

    size_t newFaces = newIndexCount / 3;
    // The result only holds compacted indices now: free the old face list before building the new one.
    // aiFace owns its mIndices array and its destructor deletes it: deleting them individually and then
    // delete[] mFaces double-frees every face index buffer (native heap corruption).
    delete[] mesh->mFaces;
    mesh->mFaces = nullptr;
    mesh->mNumFaces = 0;
    aiFace* faces = new aiFace[newFaces];
    for (size_t f = 0; f < newFaces; ++f) {
        faces[f].mNumIndices = 3;
        faces[f].mIndices = new unsigned int[3];
        faces[f].mIndices[0] = result[f * 3];
        faces[f].mIndices[1] = result[f * 3 + 1];
        faces[f].mIndices[2] = result[f * 3 + 2];
    }
    mesh->mFaces = faces;
    mesh->mNumFaces = static_cast<unsigned int>(newFaces);

    // Replace each vertex stream in turn so an old array is freed as soon as its compacted copy exists.
    replaceRemapped(mesh->mVertices, vertexCount, unique, remap);
    replaceRemapped(mesh->mNormals, vertexCount, unique, remap);
    replaceRemapped(mesh->mTangents, vertexCount, unique, remap);
    replaceRemapped(mesh->mBitangents, vertexCount, unique, remap);
    for (unsigned int c = 0; c < AI_MAX_NUMBER_OF_COLOR_SETS; ++c)
        replaceRemapped(mesh->mColors[c], vertexCount, unique, remap);
    for (unsigned int c = 0; c < AI_MAX_NUMBER_OF_TEXTURECOORDS; ++c)
        replaceRemapped(mesh->mTextureCoords[c], vertexCount, unique, remap);

    for (unsigned int b = 0; b < mesh->mNumBones; ++b) {
        aiBone* bone = mesh->mBones[b];
        if (bone == nullptr) continue;
        unsigned int write = 0;
        for (unsigned int w = 0; w < bone->mNumWeights; ++w) {
            aiVertexWeight weight = bone->mWeights[w];
            if (weight.mVertexId >= vertexCount) continue;
            unsigned int mapped = remap[weight.mVertexId];
            if (mapped >= unique) continue;
            weight.mVertexId = mapped;
            bone->mWeights[write++] = weight;
        }
        bone->mNumWeights = write;
    }
    for (unsigned int a = 0; a < mesh->mNumAnimMeshes; ++a)
        remapAnimMesh(mesh->mAnimMeshes[a], vertexCount, unique, remap);

    mesh->mNumVertices = unique;
    mesh->mPrimitiveTypes = aiPrimitiveType_TRIANGLE;
    return newFaces;
}

void optimizeGeometry(aiScene* scene, LuminaOptimizeStats* stats) {
    size_t totalTriangles = 0;
    for (unsigned int m = 0; m < scene->mNumMeshes; ++m) {
        const aiMesh* mesh = scene->mMeshes[m];
        if (isTriangleMesh(mesh)) totalTriangles += mesh->mNumFaces;
    }
    stats->trianglesBefore = totalTriangles;
    if (totalTriangles > kSimplifyTriggerTriangles) {
        size_t remainingBudget = kMaxTriangles;
        size_t remainingTriangles = totalTriangles;
        for (unsigned int m = 0; m < scene->mNumMeshes && remainingBudget > 0 && remainingTriangles > 0; ++m) {
            aiMesh* mesh = scene->mMeshes[m];
            if (!isTriangleMesh(mesh)) continue;
            size_t triangles = mesh->mNumFaces;
            size_t target = static_cast<size_t>(
                    (static_cast<double>(remainingBudget) * static_cast<double>(triangles)) /
                    static_cast<double>(remainingTriangles));
            if (target < 1) target = 1;
            if (target > triangles) target = triangles;
            size_t newTriangles = triangles;
            if (target < triangles) newTriangles = simplifyMesh(mesh, target);
            remainingBudget = remainingBudget > newTriangles ? remainingBudget - newTriangles : 0;
            remainingTriangles = remainingTriangles > triangles ? remainingTriangles - triangles : 0;
        }
    }
    size_t after = 0;
    for (unsigned int m = 0; m < scene->mNumMeshes; ++m) {
        const aiMesh* mesh = scene->mMeshes[m];
        if (isTriangleMesh(mesh)) after += mesh->mNumFaces;
    }
    stats->trianglesAfter = after;
}

void appendBytes(void* context, void* data, int size) {
    if (context == nullptr || data == nullptr || size <= 0) return;
    auto* out = static_cast<std::vector<unsigned char>*>(context);
    const unsigned char* bytes = static_cast<const unsigned char*>(data);
    out->insert(out->end(), bytes, bytes + size);
}

/** Area-average downscale in premultiplied-unaware RGBA/etc. channels (good enough for albedo and maps). */
void resizeArea(const unsigned char* src, int sw, int sh, int comp, int dw, int dh, std::vector<unsigned char>& dst) {
    dst.resize(static_cast<size_t>(dw) * static_cast<size_t>(dh) * static_cast<size_t>(comp));
    for (int y = 0; y < dh; ++y) {
        int sy0 = static_cast<int>((static_cast<long long>(y) * sh) / dh);
        int sy1 = static_cast<int>((static_cast<long long>(y + 1) * sh) / dh);
        if (sy1 <= sy0) sy1 = sy0 + 1;
        if (sy1 > sh) sy1 = sh;
        for (int x = 0; x < dw; ++x) {
            int sx0 = static_cast<int>((static_cast<long long>(x) * sw) / dw);
            int sx1 = static_cast<int>((static_cast<long long>(x + 1) * sw) / dw);
            if (sx1 <= sx0) sx1 = sx0 + 1;
            if (sx1 > sw) sx1 = sw;
            unsigned int sum[4] = {0, 0, 0, 0};
            unsigned int count = static_cast<unsigned int>(sx1 - sx0) * static_cast<unsigned int>(sy1 - sy0);
            for (int sy = sy0; sy < sy1; ++sy) {
                const unsigned char* row = src + (static_cast<size_t>(sy) * sw + sx0) * comp;
                for (int sx = sx0; sx < sx1; ++sx) {
                    for (int c = 0; c < comp; ++c) sum[c] += row[c];
                    row += comp;
                }
            }
            unsigned char* pixel = &dst[(static_cast<size_t>(y) * dw + x) * comp];
            for (int c = 0; c < comp; ++c) pixel[c] = static_cast<unsigned char>((sum[c] + count / 2) / count);
        }
    }
}

bool resizeEmbeddedTexture(aiTexture* texture) {
    if (texture == nullptr || texture->pcData == nullptr || texture->mHeight != 0 || texture->mWidth == 0) return false;
    if (texture->mWidth > 256u * 1024u * 1024u) return false;
    int sw = 0, sh = 0, comp = 0;
    unsigned char* pixels = stbi_load_from_memory(reinterpret_cast<const stbi_uc*>(texture->pcData),
                                                 static_cast<int>(texture->mWidth), &sw, &sh, &comp, 0);
    if (pixels == nullptr) return false;
    bool changed = false;
    if (sw > 0 && sh > 0 && comp >= 1 && comp <= 4 && std::max(sw, sh) > kMaxTextureSize) {
        int longest = std::max(sw, sh);
        int dw = std::max(1, static_cast<int>(std::lround(static_cast<double>(sw) * kMaxTextureSize / longest)));
        int dh = std::max(1, static_cast<int>(std::lround(static_cast<double>(sh) * kMaxTextureSize / longest)));
        std::vector<unsigned char> resized;
        resizeArea(pixels, sw, sh, comp, dw, dh, resized);
        const unsigned char *raw = reinterpret_cast<const unsigned char *>(texture->pcData);
        const bool sourceJpeg = texture->CheckFormat("jpg") || texture->CheckFormat("jpeg")
                || (texture->mWidth >= 3 && raw[0] == 0xFF && raw[1] == 0xD8 && raw[2] == 0xFF);
        const bool useJpeg = sourceJpeg && comp == 3;
        std::vector<unsigned char> encoded;
        encoded.reserve(resized.size() / 2 + 4096);
        int ok;
        if (useJpeg) {
            ok = stbi_write_jpg_to_func(appendBytes, &encoded, dw, dh, comp, resized.data(), 88);
        } else {
            ok = stbi_write_png_to_func(appendBytes, &encoded, dw, dh, comp, resized.data(), dw * comp);
        }
        if (ok && !encoded.empty()) {
            size_t slots = (encoded.size() + sizeof(aiTexel) - 1) / sizeof(aiTexel);
            aiTexel* replacement = new aiTexel[slots];
            std::memset(replacement, 0, slots * sizeof(aiTexel));
            std::memcpy(replacement, encoded.data(), encoded.size());
            delete[] texture->pcData;
            texture->pcData = replacement;
            texture->mWidth = static_cast<unsigned int>(encoded.size());
            texture->mHeight = 0;
            std::memset(texture->achFormatHint, 0, sizeof(texture->achFormatHint));
            const char* format = useJpeg ? "jpg" : "png";
            std::memcpy(texture->achFormatHint, format, std::strlen(format));
            changed = true;
        }
    }
    stbi_image_free(pixels);
    return changed;
}

void optimizeTextures(aiScene* scene, LuminaOptimizeStats* stats) {
    for (unsigned int i = 0; i < scene->mNumTextures; ++i) {
        if (resizeEmbeddedTexture(scene->mTextures[i])) stats->texturesResized++;
    }
}

} // namespace

void luminaOptimizeScene(aiScene* scene, LuminaOptimizeStats* stats) {
    if (stats != nullptr) *stats = LuminaOptimizeStats{};
    if (scene == nullptr) return;
    LuminaOptimizeStats local;
    optimizeGeometry(scene, stats != nullptr ? stats : &local);
    optimizeTextures(scene, stats != nullptr ? stats : &local);
}
