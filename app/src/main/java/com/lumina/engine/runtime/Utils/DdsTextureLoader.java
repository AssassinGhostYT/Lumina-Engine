package com.lumina.engine.runtime.Utils;

import com.badlogic.gdx.assets.AssetDescriptor;
import com.badlogic.gdx.assets.AssetManager;
import com.badlogic.gdx.assets.loaders.FileHandleResolver;
import com.badlogic.gdx.assets.loaders.SynchronousAssetLoader;
import com.badlogic.gdx.assets.loaders.TextureLoader.TextureParameter;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.utils.Array;
import com.lumina.engine.runtime.d3.DdsReader;

/** AssetManager loader for the compressed DDS textures exported by Unity / Unreal. */
public class DdsTextureLoader extends SynchronousAssetLoader<Texture, TextureParameter> {
    public DdsTextureLoader(FileHandleResolver resolver) {
        super(resolver);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Array<AssetDescriptor> getDependencies(String fileName, FileHandle file, TextureParameter parameter) {
        return null;
    }

    @Override
    public Texture load(AssetManager assetManager, String fileName, FileHandle file, TextureParameter parameter) {
        Pixmap pixmap = DdsReader.pixmap(file.readBytes());
        if (pixmap == null) return null;
        Pixmap.Format format = parameter != null && parameter.format != null ? parameter.format : pixmap.getFormat();
        boolean mipMaps = parameter != null && parameter.genMipMaps;
        Texture texture = new Texture(new PixmapTextureData(pixmap, format, mipMaps, true, false));
        if (parameter != null) {
            if (parameter.minFilter != null && parameter.magFilter != null) texture.setFilter(parameter.minFilter, parameter.magFilter);
            if (parameter.wrapU != null && parameter.wrapV != null) texture.setWrap(parameter.wrapU, parameter.wrapV);
        }
        return texture;
    }
}
