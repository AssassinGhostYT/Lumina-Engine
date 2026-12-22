package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;

import java.io.File;

import net.mgsx.gltf.scene3d.scene.SceneAsset;

/**
 * Loads and caches the files of a 3D scene: glTF / GLB models (with their animations) and textures.
 * Paths are project relative ("/car.glb" = models/car.glb, "/wood.png" = images/wood.png); absolute paths work too.
 * One cache for the whole game: two elements using the same model share the meshes and the textures.
 *
 * <p>FBX, OBJ, BLEND, DAE, 3DS, STL and the other Assimp formats are converted to a sibling .glb once (see
 * {@link ModelImporter}); the rest of the engine only ever sees a glTF asset, so animations, skins and materials take
 * the same path as a normal .glb. A GLB / GLTF that gdx-gltf rejects (Draco, meshopt) is retried through Assimp.</p>
 */
public final class Assets3D {
	private static final ObjectMap<String, SceneAsset> MODELS = new ObjectMap<String, SceneAsset>();
	private static final ObjectMap<String, Texture> TEXTURES = new ObjectMap<String, Texture>();
	private static final ObjectMap<String, String> ERRORS = new ObjectMap<String, String>();
	/** Last observed source stamp per cache key, used to reload only when the file really changed. */
	private static final ObjectMap<String, String> STAMPS = new ObjectMap<String, String>();
	/** Assets replaced by a newer file version: kept alive for instances that still reference them. */
	private static final Array<SceneAsset> RETIRED = new Array<SceneAsset>();
	/** Folder of the project (set by the scene / the editor). */
	public static String projectPath = "";

	private Assets3D() {
	}

	public static FileHandle file(String path, String folder) {
		if (path == null || path.length() == 0) return null;
		path = path.replace(com.lumina.engine.runtime.Utils.Utils.seperator, "/");
		FileHandle f;
		if (path.startsWith("/") && Gdx.files.absolute(path).exists() && path.length() > 1 && path.indexOf('/', 1) > 0 && new java.io.File(path).isAbsolute() && path.startsWith(projectPath.length() > 0 ? projectPath : "/\u0000"))
			return Gdx.files.absolute(path);
		String rel = path.startsWith("/") ? path.substring(1) : path;
		if (projectPath != null && projectPath.length() > 0) {
			f = Gdx.files.absolute(projectPath + "/" + folder + "/" + rel);
			if (f.exists()) return f;
			f = Gdx.files.absolute(projectPath + "/" + rel);
			if (f.exists()) return f;
		}
		f = Gdx.files.absolute(path);
		if (f.exists()) return f;
		f = Gdx.files.internal(folder + "/" + rel);
		return f.exists() ? f : null;
	}

	/** The model file (null + an error message in {@link #error} when it cannot be read). */
	public static SceneAsset model(String path) {
		if (path == null || path.length() == 0) return null;
		// cached per project: two projects (or an example and a game) may have different files with the same name
		final String k = cacheKey(path);
		STAMPS.put(k, fileStamp(path));
		SceneAsset a = MODELS.get(k);
		if (a != null) return a;
		if (ERRORS.containsKey(k)) return null;
		FileHandle f = file(path, "models");
		if (f == null) {
			ERRORS.put(k, "model not found: " + path);
			return null;
		}
		File original = null;
		FileHandle repaired = null;
		try {
			if (ModelImporter.isRaw(f)) {
				FileHandle glb = ModelImporter.convert(f);
				if (glb == null) {
					ERRORS.put(k, "model conversion error " + path + ": " + ModelImporter.lastError());
					return null;
				}
				f = glb;
			}
			original = f.file();
			if (ModelFormats.isGltf(f)) {
				// Every GLB / GLTF loads directly through the compact layer-by-layer loader, regardless of weight
				// (the BIN chunk is mapped and textures are decoded one at a time; no size-based pre-optimization).
				try {
					a = loadGltf(f);
				} catch (Throwable first) {
					// Never retry through heavy copies when the heap was the problem.
					if (isMemoryError(first)) throw first;
					// Some exporters write a GLB whose images use "uri" instead of a bufferView, and/or skins whose
					// inverseBindMatrices 4th row is not (0,0,0,1). Repair a cached copy and retry before Assimp.
					repaired = GlbFixer.repair(f);
					if (repaired == null) throw first;
					try {
						a = loadGltf(repaired);
					} catch (Throwable second) {
						if (isMemoryError(second)) throw second;
						throw new RuntimeException(String.valueOf(first.getMessage()) + " (repaired: " + second.getMessage() + ")", second);
					}
				}
				Materials3D.fixImported(a.scene.model);
				MODELS.put(k, a);
				return a;
			}
			ERRORS.put(k, "unsupported model format: " + f.extension() + " (use " + ModelFormats.list() + ")");
			return null;
		} catch (Throwable t) {
			String error = String.valueOf(t);
			boolean memory = isMemoryError(t);
			if (ModelFormats.isGltf(f)) {
				if (memory) {
					error += " (memoria insuficiente)";
				} else {
					// Draco / meshopt / a required extension gdx-gltf does not implement: let Assimp decode it and
					// write a plain GLB that gdx-gltf can read. Prefer the repaired copy (images in the BIN chunk and
					// the inverseBindMatrices already normalized), otherwise Assimp would reject the original again.
					File fallback = ModelImporter.convertFallback(repaired != null ? repaired.file()
							: original != null ? original : f.file());
					if (fallback != null) {
						try {
							a = loadGltf(Gdx.files.absolute(fallback.getAbsolutePath()));
							Materials3D.fixImported(a.scene.model);
							MODELS.put(k, a);
							return a;
						} catch (Throwable t2) {
							error += "; Assimp fallback: " + t2;
						}
					} else {
						String conversion = ModelImporter.lastError();
						if (conversion != null && conversion.length() > 0) error += "; Assimp fallback: " + conversion;
					}
					if (error.contains("texCoord") || error.contains("normal map")) {
						error += " (el mapa de normales usa coordenadas UV no validas)";
					}
				}
			}
			ERRORS.put(k, modelError(path, f, error));
			return null;
		}
	}

	/** True when the throwable (or one of its causes) is an {@link OutOfMemoryError}. */
	private static boolean isMemoryError(Throwable t) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (c instanceof OutOfMemoryError) return true;
			if (c.getCause() == c) break;
		}
		return false;
	}

	/**
	 * Loads any GLB / GLTF, regardless of weight, with {@link GltfCompactLoader}: chunks are mapped, geometry is
	 * built layer by layer and textures are decoded one at a time (no retained pixmaps). If the heap runs out the
	 * loader retries with a 64px texture budget and placeholders for unreadable images.
	 */
	private static SceneAsset loadGltf(FileHandle file) {
		SceneAsset asset = new GltfCompactLoader().load(file);
		if (asset != null && asset.pixmaps != null) {
			for (Pixmap pixmap : asset.pixmaps) {
				try {
					if (pixmap != null) pixmap.dispose();
				} catch (Throwable ignored) {
				}
			}
			asset.pixmaps.clear();
		}
		return asset;
	}

	private static String modelError(String path, FileHandle file, String error) {
		StringBuilder out = new StringBuilder("model error ").append(path).append(": ").append(error);
		String unsupported = ModelFormats.unsupportedRequired(file);
		if (unsupported.length() > 0) out.append(" [unsupported compression: ").append(unsupported).append(']');
		return out.toString();
	}

	public static Model modelOf(String path) {
		SceneAsset a = model(path);
		return a == null ? null : a.scene.model;
	}

	/** Names of the animations of a model. */
	public static Array<String> animations(String path) {
		Array<String> out = new Array<String>();
		Model m = modelOf(path);
		if (m == null) return out;
		for (int i = 0; i < m.animations.size; i++) out.add(m.animations.get(i).id);
		return out;
	}

	private static String cacheKey(String path) {
		return (projectPath == null ? "" : projectPath) + "|" + path;
	}

	/** Lightweight source stamp (size + modification time) of the model and its converted siblings. */
	private static String fileStamp(String path) {
		if (path == null || path.length() == 0) return "missing";
		FileHandle f = file(path, "models");
		File source = f == null ? null : f.file();
		if (source == null || !source.isFile()) {
			File absolute = new File(path);
			if (absolute.isFile()) source = absolute;
		}
		if (source == null || !source.isFile()) return "missing";
		StringBuilder stamp = new StringBuilder();
		appendStamp(stamp, source);
		File parent = source.getParentFile();
		String name = source.getName();
		int dot = name.lastIndexOf('.');
		String base = dot > 0 ? name.substring(0, dot) : name;
		if (parent != null) {
			appendStamp(stamp, new File(parent, base + ".glb"));
			appendStamp(stamp, new File(parent, base + ".assimp.glb"));
		}
		return stamp.toString();
	}

	private static void appendStamp(StringBuilder out, File file) {
		if (file == null || !file.isFile()) return;
		out.append(file.getName()).append(':').append(file.length()).append(':')
				.append(file.lastModified()).append('|');
	}

	/**
	 * Prepares a model for adding to a scene without touching healthy cached assets. If the file is unchanged
	 * the cached asset is reused; if it changed (or failed before and was replaced) the cache entry is refreshed
	 * so the next {@link #model} call loads the new version. Old assets stay alive while existing scene
	 * instances still use them.
	 */
	public static void refreshIfChanged(String path) {
		if (path == null || path.length() == 0) return;
		final String k = cacheKey(path);
		final String stamp = fileStamp(path);
		String previous = STAMPS.get(k);
		STAMPS.put(k, stamp);
		if (previous == null) {
			// First observation: keep any asset already cached by a preview, but allow a retry after errors.
			if (ERRORS.containsKey(k)) ERRORS.remove(k);
			return;
		}
		if (previous.equals(stamp)) return;
		SceneAsset old = MODELS.remove(k);
		ERRORS.remove(k);
		if (old != null) RETIRED.add(old);
	}

	public static void refreshIfChanged(File file) {
		if (file != null) refreshIfChanged(file.getAbsolutePath());
	}

	private static void retire(SceneAsset asset) {
		if (asset != null) RETIRED.add(asset);
	}

	private static void disposeRetired() {
		for (SceneAsset a : RETIRED) {
			try {
				a.dispose();
			} catch (Throwable ignored) {
			}
		}
		RETIRED.clear();
	}

	/**
	 * Default texture assigned to a model in Model Studio. It lives in a "model.glb.texture" sidecar next to the
	 * model (an image path like "/zombie.png"), so a model whose texture comes in a separate file uses it even when
	 * the glTF does not point to it. Empty when none was assigned.
	 */
	public static String modelTexture(String modelPath) {
		FileHandle model = file(modelPath, "models");
		if (model == null) return "";
		FileHandle sidecar = model.sibling(model.name() + ".texture");
		if (!sidecar.exists()) return "";
		try {
			return sidecar.readString("UTF-8").trim();
		} catch (Throwable t) {
			return "";
		}
	}

	/** Saves (or clears, with an empty path) the default texture of a model. */
	public static boolean setModelTexture(String modelPath, String texturePath) {
		FileHandle model = file(modelPath, "models");
		if (model == null) return false;
		try {
			FileHandle sidecar = model.sibling(model.name() + ".texture");
			String value = texturePath == null ? "" : texturePath.trim();
			if (value.isEmpty()) {
				return !sidecar.exists() || sidecar.delete();
			}
			sidecar.writeString(value, false, "UTF-8");
			return true;
		} catch (Throwable t) {
			return false;
		}
	}

	public static String error(String path) {
		return ERRORS.get(cacheKey(path));
	}

	/** Forgets a previous load error so the next access retries (the user may have replaced the file). */
	public static void clearError(String path) {
		ERRORS.remove(cacheKey(path));
	}

	public static Texture texture(String path, boolean repeat) {
		if (path == null || path.length() == 0) return null;
		String key = cacheKey(path) + (repeat ? "|r" : "");
		Texture t = TEXTURES.get(key);
		if (t != null) return t;
		FileHandle f = file(path, "images");
		Pixmap merged = f == null ? mergedPixmap(path) : null;
		Pixmap decoded = merged == null ? decodedPixmap(f) : null;
		if (f == null && merged == null && decoded == null) return null;
		try {
			Pixmap source = merged != null ? merged : decoded;
			t = source != null ? new Texture(source, true) : new Texture(f, true);
			if (merged != null) merged.dispose();
			if (decoded != null) decoded.dispose();
			t.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
			if (repeat) t.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
			TEXTURES.put(key, t);
			return t;
		} catch (Throwable e) {
			return null;
		}
	}

	/**
	 * An Unreal RMA texture (R = roughness, G = metallic, B = ambient occlusion) converted to the glTF
	 * metallic-roughness / occlusion layout (R = AO, G = roughness, B = metallic). Cached like {@link #texture}.
	 * The returned texture feeds both the metallic-roughness and the occlusion samplers of the PBR shader.
	 */
	public static Texture rmaTexture(String path, boolean repeat) {
		if (path == null || path.length() == 0) return null;
		String key = cacheKey(path) + "|rma" + (repeat ? "|r" : "");
		Texture t = TEXTURES.get(key);
		if (t != null) return t;
		Pixmap src = pixmap(path);
		if (src == null) return null;
		Pixmap work = src;
		try {
			int w = src.getWidth(), h = src.getHeight();
			// Big PNGs (4K) are decoded as RGBA8888: swizzle in place instead of allocating a second copy.
			if (src.getFormat() != Pixmap.Format.RGBA8888) {
				Pixmap rgba = new Pixmap(w, h, Pixmap.Format.RGBA8888);
				rgba.setBlending(Pixmap.Blending.None);
				rgba.drawPixmap(src, 0, 0);
				work = rgba;
			}
			java.nio.ByteBuffer px = work.getPixels();
			int n = w * h * 4;
			for (int i = 0; i < n; i += 4) {
				byte r = px.get(i), g = px.get(i + 1), b = px.get(i + 2); // R = roughness, G = metallic, B = AO
				px.put(i, b);       // occlusion -> R
				px.put(i + 1, r);   // roughness -> G
				px.put(i + 2, g);   // metallic  -> B
			}
			t = new Texture(work, true);
			t.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
			if (repeat) t.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
			TEXTURES.put(key, t);
			return t;
		} catch (Throwable e) {
			return null;
		} finally {
			if (work != src) work.dispose();
			src.dispose();
		}
	}

	/** A picture merged into a tileset page at export ("Merge images into tilesets"), or null. */
	private static Pixmap mergedPixmap(String path) {
		if (com.lumina.engine.runtime.Utils.AtlasIndex.isEmpty() || path == null) return null;
		String rel = path.replace('\\', '/');
		while (rel.startsWith("/")) rel = rel.substring(1);
		if (rel.startsWith("images/")) rel = rel.substring(7);
		return com.lumina.engine.runtime.Utils.AtlasIndex.pixmap("images/" + rel);
	}

	public static Pixmap pixmap(String path) {
		FileHandle f = file(path, "images");
		if (f == null) return mergedPixmap(path);
		try {
			Pixmap decoded = decodedPixmap(f);
			return decoded != null ? decoded : new Pixmap(f);
		} catch (Throwable e) {
			return null;
		}
	}

	/** libGDX does not decode TGA / DDS / PSD: the readers handle the files Unity and Unreal export. */
	public static boolean isTga(FileHandle f) {
		return f != null && "tga".equalsIgnoreCase(f.extension());
	}

	public static boolean isDds(FileHandle f) {
		return f != null && "dds".equalsIgnoreCase(f.extension());
	}

	public static boolean isPsd(FileHandle f) {
		return f != null && "psd".equalsIgnoreCase(f.extension());
	}

	private static Pixmap decodedPixmap(FileHandle f) {
		if (f == null) return null;
		if (isTga(f)) return TgaReader.pixmap(f.readBytes());
		if (isDds(f)) return DdsReader.pixmap(f.readBytes());
		if (isPsd(f)) return PsdReader.pixmap(f.readBytes());
		return null;
	}

	private static Object glOwner;

	/**
	 * The caches here (and the shared shapes / water grids / shader programs) hold GL objects of one GL context. A new
	 * activity (editor reopened, the game started again in the same process) has a new context where those handles mean
	 * nothing: forget them (no dispose, their context is gone) and build again.
	 */
	public static void checkContext() {
		Object app = Gdx.app;
		if (app == null || app == glOwner) return;
		boolean first = glOwner == null;
		glOwner = app;
		if (first) return;
		MODELS.clear();
		TEXTURES.clear();
		ERRORS.clear();
		STAMPS.clear();
		RETIRED.clear();
		Shapes3D.forgetGL();
		Water3D.forgetGL();
		Outline3D.OutlineShader.program = null;
		B3.forgetSounds();
	}

	/** Frees everything (game exit / editor project change). */
	public static void disposeAll() {
		for (SceneAsset a : MODELS.values()) {
			try {
				a.dispose();
			} catch (Throwable ignored) {
			}
		}
		for (Texture t : TEXTURES.values()) {
			try {
				t.dispose();
			} catch (Throwable ignored) {
			}
		}
		MODELS.clear();
		TEXTURES.clear();
		ERRORS.clear();
		STAMPS.clear();
		disposeRetired();
	}

	/** Forgets one model so the next access loads the current file (live instances stay valid). */
	public static void reload(String path) {
		if (path == null) return;
		String k = cacheKey(path);
		SceneAsset a = MODELS.remove(k);
		ERRORS.remove(k);
		STAMPS.remove(k);
		retire(a);
	}
}
