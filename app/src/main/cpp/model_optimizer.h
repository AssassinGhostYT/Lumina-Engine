#ifndef LUMINA_MODEL_OPTIMIZER_H
#define LUMINA_MODEL_OPTIMIZER_H

#include <cstddef>

struct aiScene;

/** What the importer changed while making a heavy model fit on mobile. */
struct LuminaOptimizeStats {
    size_t trianglesBefore = 0;
    size_t trianglesAfter = 0;
    int texturesResized = 0;
};

/**
 * Reduces very dense imported scenes before they are written to GLB: simplifies meshes over the mobile triangle
 * budget and downsizes embedded textures larger than 1024 px. Small models are left untouched.
 */
void luminaOptimizeScene(aiScene* scene, LuminaOptimizeStats* stats);

#endif
