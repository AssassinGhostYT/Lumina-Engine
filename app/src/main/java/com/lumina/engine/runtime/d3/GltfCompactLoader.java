package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.utils.TextureDescriptor;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.ObjectMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

import net.mgsx.gltf.data.GLTF;
import net.mgsx.gltf.data.data.GLTFBufferView;
import net.mgsx.gltf.data.texture.GLTFImage;
import net.mgsx.gltf.data.texture.GLTFSampler;
import net.mgsx.gltf.data.texture.GLTFTexture;
import net.mgsx.gltf.data.texture.GLTFTextureInfo;
import net.mgsx.gltf.loaders.exceptions.GLTFIllegalException;
import net.mgsx.gltf.loaders.exceptions.GLTFRuntimeException;
import net.mgsx.gltf.loaders.gltf.SeparatedDataFileResolver;
import net.mgsx.gltf.loaders.shared.GLTFLoaderBase;
import net.mgsx.gltf.loaders.shared.GLTFTypes;
import net.mgsx.gltf.loaders.shared.data.DataFileResolver;
import net.mgsx.gltf.loaders.shared.texture.PixmapBinaryLoaderHack;
import net.mgsx.gltf.loaders.shared.texture.TextureResolver;
import net.mgsx.gltf.scene3d.scene.SceneAsset;

/**
 * Memory-friendly gdx-gltf loader for the editor and the exported games.
 *
 * <p>The stock {@code GLTFLoader} decodes every embedded image up front, keeps all {@link Pixmap}s alive on the
 * asset and then creates every texture at once. A scene with dozens of 1024px textures therefore needs far more
 * memory than a phone gives to one app (it works on desktop, closes silently on Android). This loader:</p>
 * <ul>
 *   <li>reads the GLB JSON header and maps the BIN chunk from the file instead of copying the whole model to the
 *       heap (no withData retention either),</li>
 *   <li>decodes one image at a time, uploads it to a {@link Texture} and disposes the pixmap immediately,</li>
 *   <li>scales textures down when a model carries many images, keeping the GPU texture budget bounded.</li>
 * </ul>
 */
final class GltfCompactLoader extends GLTFLoaderBase {
    /** Above this many embedded images the loader caps each texture, keeping the total GPU budget bounded. */
    private static final int MANY_IMAGES = 16;
    private static final int MANY_IMAGES_MAX = 512;
    private static final int FEW_IMAGES_MAX = 2048;

    private final CompactTextureResolver compactTextures;

    GltfCompactLoader() {
        this(new CompactTextureResolver());
    }

    private GltfCompactLoader(CompactTextureResolver resolver) {
        super(resolver);
        this.compactTextures = resolver;
    }

    SceneAsset load(FileHandle file) {
        DataFileResolver resolver;
        if ("glb".equalsIgnoreCase(file.extension())) {
            CompactGlbResolver glb = new CompactGlbResolver();
            glb.load(file);
            resolver = glb;
        } else {
            SeparatedDataFileResolver gltf = new SeparatedDataFileResolver();
            gltf.load(file);
            resolver = gltf;
        }
        compactTextures.prepare(resolver);
        // withData = false: the JSON object graph is only needed while the scene is built, not afterwards.
        return super.load(resolver, false);
    }

    /** Textures are loaded on first use: one pixmap at a time, disposed right after the upload. */
    private static final class CompactTextureResolver extends TextureResolver {
        private DataFileResolver data;
        private GLTF root;
        private int maxSize = FEW_IMAGES_MAX;

        void prepare(DataFileResolver dataFileResolver) {
            data = dataFileResolver;
            root = dataFileResolver.getRoot();
            glTextures = root.textures;
            glSamplers = root.samplers;
            int images = root.images == null ? 0 : root.images.size;
            maxSize = images > MANY_IMAGES ? MANY_IMAGES_MAX : FEW_IMAGES_MAX;
        }

        @Override
        public TextureDescriptor<Texture> getTexture(GLTFTextureInfo glMap) {
            ensureLoaded(glMap);
            return super.getTexture(glMap);
        }

        private void ensureLoaded(GLTFTextureInfo glMap) {
            if (glTextures == null || glMap == null || glMap.index == null
                    || glMap.index < 0 || glMap.index >= glTextures.size) {
                throw new GLTFRuntimeException("texture not found");
            }
            GLTFTexture glTexture = glTextures.get(glMap.index);
            if (glTexture == null || glTexture.source == null) {
                throw new GLTFRuntimeException("texture source missing");
            }
            boolean useMipMaps = false;
            if (glTexture.sampler != null && glSamplers != null
                    && glTexture.sampler >= 0 && glTexture.sampler < glSamplers.size) {
                GLTFSampler sampler = glSamplers.get(glTexture.sampler);
                if (sampler != null) useMipMaps = GLTFTypes.isMipMapFilter(sampler);
            }
            ObjectMap<Integer, Texture> textureMap = useMipMaps ? texturesMipmap : texturesSimple;
            if (textureMap.containsKey(glTexture.source)) return;
            textureMap.put(glTexture.source, loadTexture(glTexture.source, useMipMaps));
        }

        private Texture loadTexture(int source, boolean useMipMaps) {
            if (root.images == null || source < 0 || source >= root.images.size) {
                throw new GLTFRuntimeException("image not found: " + source);
            }
            GLTFImage glImage = root.images.get(source);
            if (glImage == null) throw new GLTFRuntimeException("image not found: " + source);
            Pixmap pixmap = null;
            try {
                pixmap = data.load(glImage);
                if (pixmap == null) throw new GLTFRuntimeException("image could not be decoded");
                int w = pixmap.getWidth();
                int h = pixmap.getHeight();
                int longest = Math.max(w, h);
                if (longest > maxSize && longest > 0) {
                    int nw = Math.max(1, Math.round((float) w * maxSize / longest));
                    int nh = Math.max(1, Math.round((float) h * maxSize / longest));
                    Pixmap scaled = new Pixmap(nw, nh, pixmap.getFormat());
                    try {
                        scaled.setFilter(Pixmap.Filter.BiLinear);
                        scaled.setBlending(Pixmap.Blending.None);
                        scaled.drawPixmap(pixmap, 0, 0, w, h, 0, 0, nw, nh);
                    } catch (Throwable t) {
                        scaled.dispose();
                        throw t;
                    }
                    pixmap.dispose();
                    pixmap = scaled;
                }
                return new Texture(pixmap, useMipMaps);
            } finally {
                if (pixmap != null) pixmap.dispose();
            }
        }

        @Override
        public void dispose() {
            super.dispose();
            data = null;
            root = null;
            glTextures = null;
            glSamplers = null;
        }
    }

    /**
     * GLB reader that parses the chunk headers directly and memory-maps the BIN chunk. The stock
     * {@code BinaryDataFileResolver} copies the complete file into a byte array and then copies the BIN chunk
     * again into a heap buffer, which is a large peak for 40-100 MB models that only need part of their data.
     */
    private static final class CompactGlbResolver implements DataFileResolver {
        private static final int MAGIC = 0x46546C67;
        private static final int CHUNK_JSON = 0x4E4F534A;
        private static final int CHUNK_BIN = 0x004E4942;
        private static final long MAX_JSON_BYTES = 64L * 1024 * 1024;
        private final ObjectMap<Integer, ByteBuffer> buffers = new ObjectMap<Integer, ByteBuffer>();
        private GLTF glModel;

        @Override
        public void load(FileHandle file) {
            File source = file.file();
            try (RandomAccessFile raf = new RandomAccessFile(source, "r")) {
                long fileLength = raf.length();
                if (fileLength < 12) throw new GLTFIllegalException("bad glb");
                byte[] headerBytes = new byte[12];
                raf.readFully(headerBytes);
                ByteBuffer header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN);
                int magic = header.getInt();
                int version = header.getInt();
                long declared = header.getInt() & 0xFFFFFFFFL;
                if (magic != MAGIC) throw new GLTFIllegalException("bad magic");
                if (version != 2) throw new GLTFIllegalException("bad version");
                long length = Math.min(declared, fileLength);
                byte[] chunkHeaderBytes = new byte[8];
                String jsonData = null;
                long pos = 12;
                while (pos + 8 <= length) {
                    raf.seek(pos);
                    raf.readFully(chunkHeaderBytes);
                    ByteBuffer chunkHeader = ByteBuffer.wrap(chunkHeaderBytes).order(ByteOrder.LITTLE_ENDIAN);
                    long chunkLen = chunkHeader.getInt() & 0xFFFFFFFFL;
                    int chunkType = chunkHeader.getInt();
                    pos += 8;
                    if (pos + chunkLen > length || pos + chunkLen > fileLength) {
                        throw new GLTFIllegalException("premature end of file");
                    }
                    if (chunkType == CHUNK_JSON) {
                        if (chunkLen > MAX_JSON_BYTES) throw new GLTFIllegalException("glb JSON chunk too large");
                        byte[] data = new byte[(int) chunkLen];
                        raf.readFully(data);
                        jsonData = new String(data, StandardCharsets.UTF_8);
                    } else if (chunkType == CHUNK_BIN && chunkLen > 0) {
                        try (FileInputStream in = new FileInputStream(source)) {
                            FileChannel channel = in.getChannel();
                            ByteBuffer mapped = channel.map(FileChannel.MapMode.READ_ONLY, pos, chunkLen);
                            mapped.order(ByteOrder.LITTLE_ENDIAN);
                            buffers.put(buffers.size, mapped);
                        }
                    }
                    pos += chunkLen;
                }
                if (jsonData == null) throw new GLTFIllegalException("missing JSON chunk");
                glModel = new Json().fromJson(GLTF.class, jsonData);
                if (glModel == null) throw new GLTFIllegalException("invalid glTF JSON");
            } catch (GLTFRuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new GLTFRuntimeException(e);
            }
        }

        @Override
        public GLTF getRoot() {
            return glModel;
        }

        @Override
        public ByteBuffer getBuffer(int buffer) {
            return buffers.get(buffer);
        }

        @Override
        public Pixmap load(GLTFImage glImage) {
            if (glImage == null || glImage.bufferView == null) {
                throw new GLTFIllegalException("GLB image should have bufferView");
            }
            if (glModel.bufferViews == null || glImage.bufferView < 0
                    || glImage.bufferView >= glModel.bufferViews.size) {
                throw new GLTFIllegalException("invalid image bufferView");
            }
            GLTFBufferView view = glModel.bufferViews.get(glImage.bufferView);
            ByteBuffer source = view == null ? null : buffers.get(view.buffer == null ? 0 : view.buffer);
            if (source == null) throw new GLTFIllegalException("missing image buffer");
            if (view.byteOffset < 0 || view.byteLength < 0
                    || (long) view.byteOffset + view.byteLength > source.capacity()) {
                throw new GLTFIllegalException("image outside buffer");
            }
            ByteBuffer slice = source.duplicate();
            slice.position(view.byteOffset);
            byte[] data = new byte[view.byteLength];
            slice.get(data);
            return PixmapBinaryLoaderHack.load(data, 0, data.length);
        }
    }
}
