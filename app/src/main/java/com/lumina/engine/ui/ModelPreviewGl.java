package com.lumina.engine.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.ScreenUtils;
import com.lumina.engine.ElementDefs.Object3DDef;
import com.lumina.engine.runtime.d3.Assets3D;
import com.lumina.engine.runtime.d3.Object3D;
import com.lumina.engine.runtime.d3.Shaders3D;
import com.lumina.engine.runtime.d3.World3D;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

public final class ModelPreviewGl {
    private static World3D world;
    private static Object owner;
    private static Object3D current;

    private ModelPreviewGl() {
    }

    public static final class Result {
        public final int[] pixels;
        public final String error;

        Result(int[] pixels, String error) {
            this.pixels = pixels;
            this.error = error == null ? "" : error;
        }
    }

    private static World3D world() {
        if (world != null && owner != Gdx.app) {
            try {
                world.dispose();
            } catch (Throwable ignored) {
            }
            world = null;
            current = null;
        }
        if (world == null) {
            world = new World3D(null);
            world.editor = true;
            world.renderMode = Shaders3D.PBR;
            world.sunShadows = false;
            world.skyMode = "COLOR";
            owner = Gdx.app;
        }
        return world;
    }

    public static int[] render(String projectPath, String modelPath, int size, int bg) {
        return renderResult(projectPath, modelPath, size, bg, false).pixels;
    }

    /**
     * Renders one model to an ARGB array. When the model cannot be loaded it returns no pixels plus the
     * reason from Assets3D (unsupported compression, conversion failure, missing file...).
     */
    public static Result renderResult(String projectPath, String modelPath, int size, int bg, boolean retry) {
        if (size < 16) size = 16;
        int[] out = null;
        World3D world = world();
        FrameBuffer fb = null;
        IntBuffer saved = BufferUtils.newIntBuffer(16);
        try {
            Assets3D.projectPath = projectPath == null ? "" : projectPath;
            if (retry) Assets3D.clearError(modelPath);
            world.skyBottom.set(((bg >> 16) & 255) / 255f, ((bg >> 8) & 255) / 255f, (bg & 255) / 255f, 1f);
            world.skyTop.set(world.skyBottom);

            Model model = Assets3D.modelOf(modelPath);
            if (model == null) return new Result(null, modelError(modelPath));
            if (model.meshes.size == 0) return new Result(null, "the model has no geometry");

            if (current != null) {
                world.remove(current);
                current = null;
            }
            Object3DDef def = new Object3DDef();
            def.name = "preview";
            def.Mesh = "MODEL";
            def.Model = modelPath;
            def.Keep_Model_Material = true;
            def.Body = "NONE";
            def.Static_Object = true;
            current = Object3D.forWorld(world, def);

            BoundingBox bb = current.localBounds();
            if (!bb.isValid()) return new Result(null, "the model has no size");
            Vector3 center = new Vector3();
            Vector3 dims = new Vector3();
            bb.getCenter(center);
            bb.getDimensions(dims);
            float radius = Math.max(0.001f, dims.len() * 0.5f);

            PerspectiveCamera cam = world.defaultCamera;
            cam.fieldOfView = 35f;
            cam.near = Math.max(0.01f, radius * 0.02f);
            cam.far = Math.max(10f, radius * 20f);
            cam.viewportWidth = size;
            cam.viewportHeight = size;
            float d = radius * 2.4f;
            cam.position.set(center.x + d * 0.8f, center.y + d * 0.55f, center.z + d * 0.95f);
            cam.lookAt(center);
            cam.update();
            world.camera = cam;

            fb = new FrameBuffer(Pixmap.Format.RGBA8888, size, size, true);
            Gdx.gl.glGetIntegerv(GL20.GL_VIEWPORT, saved);
            boolean scissor = Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST);
            fb.begin();
            try {
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                Gdx.gl.glViewport(0, 0, size, size);
                Gdx.gl.glClearColor(((bg >> 16) & 255) / 255f, ((bg >> 8) & 255) / 255f, (bg & 255) / 255f, 1f);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);
                world.render(cam, size, size, false);
                Pixmap pm = ScreenUtils.getFrameBufferPixmap(0, 0, size, size);
                ByteBuffer b = pm.getPixels();
                out = new int[size * size];
                for (int y = 0; y < size; y++) {
                    int srcRow = size - 1 - y;
                    for (int x = 0; x < size; x++) {
                        int i = (srcRow * size + x) * 4;
                        out[y * size + x] = 0xFF000000 | ((b.get(i) & 255) << 16) | ((b.get(i + 1) & 255) << 8) | (b.get(i + 2) & 255);
                    }
                }
                pm.dispose();
            } finally {
                fb.end();
                Gdx.gl.glViewport(saved.get(0), saved.get(1), saved.get(2), saved.get(3));
                if (scissor) Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            }
        } catch (Throwable t) {
            if (Gdx.app != null) Gdx.app.error("Lumina", "model preview: " + t);
            return new Result(null, String.valueOf(t));
        } finally {
            if (fb != null) fb.dispose();
        }
        return new Result(out, "");
    }

    private static String modelError(String path) {
        String error = Assets3D.error(path);
        return error == null || error.length() == 0 ? "the model could not be loaded" : error;
    }
}
