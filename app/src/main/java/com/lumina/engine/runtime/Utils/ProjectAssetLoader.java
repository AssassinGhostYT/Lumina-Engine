package com.lumina.engine.runtime.Utils;

import com.badlogic.gdx.assets.AssetManager;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g3d.particles.ParticleEffect;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.lumina.engine.Helpers.Project;
import java.io.File;
import com.badlogic.gdx.assets.loaders.resolvers.AbsoluteFileHandleResolver;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TmxMapLoader;

public class ProjectAssetLoader extends AssetManager {
	Project project;
	AssetsLoadListener loadListener;
	boolean isListenerCalled = false;
	public ProjectAssetLoader(Project p){
	    super(new AbsoluteFileHandleResolver());
	    setLoader(Texture.class, ".tga", new TgaTextureLoader(new AbsoluteFileHandleResolver()));
	    setLoader(Texture.class, ".dds", new DdsTextureLoader(new AbsoluteFileHandleResolver()));
	    setLoader(Texture.class, ".psd", new PsdTextureLoader(new AbsoluteFileHandleResolver()));
	    setLoader(TiledMap.class, new TmxMapLoader(new AbsoluteFileHandleResolver()));
		load(p);
	}
	
	public void load(Project p){
		this.project = p;
		AtlasIndex.init(p, this);
		GameStrings.init(p);
		setErrorListener((descriptor,error)->{
			Utils.Log("assets load error : \nfile : "+descriptor.fileName,Utils.getStackTraceString(error));
		});
		load(new File(project.getImagesPath()),Texture.class);
		load(new File(project.getImagesPath()),TiledMap.class);
		//load(new File(project.get("files")),null);
		load(new File(project.get("sounds")),Music.class);
	}
	
	public ProjectAssetLoader setAssetsLoadListener(AssetsLoadListener listener){
		isListenerCalled = false;
		loadListener = listener;
		//if(update()) listener.onLoad();
		return this;
	}
	
	public void setProject(Project p){
		project = p;
	}
	
	@Override
	public boolean update() {
		boolean ends = super.update();
		if(ends && loadListener!=null && !isListenerCalled){
			isListenerCalled = true;
			loadListener.onLoad();
		}
		return ends;
	}
	
	@Override
	public void finishLoading() {
		super.finishLoading();
		if(loadListener!=null && !isListenerCalled){ isListenerCalled = true; loadListener.onLoad(); }
	}
	
	public void loadFile(String file,Class<?> Type){
		if(file==null || file.trim().isEmpty()) return;
		try {
			// name.9.png is drawn through NinePatchLoader (cropped, with stretch splits), not as a plain Texture
			if(NinePatchLoader.is9(file)) return;
			if(endsWith(file,".jpg",".png",".jpeg",".tga",".dds",".psd",".bmp")){
				load(file,Texture.class);
				return;
			}
			if(endsWith(file,".tmx")){
				load(file,TiledMap.class);
				return;
			}
			if(endsWith(file,".fnt")){
				load(file,BitmapFont.class);
				return;
			}
			if(endsWith(file,".p",".particle")){
				load(file,ParticleEffect.class);
				return;
			}
			if(Type!=null){
				load(file,Type);
				return;
			}
		} catch (GdxRuntimeException e) {
			// A stale loader (scene closed/disposed) or an unsupported file must never take down the game/editor.
			android.util.Log.w("ProjectAssetLoader", "Skipped asset " + file + ": " + e);
		}
	}
	
	public static boolean endsWith(String string,String... with){
		for(String s:with)
			if(string.toLowerCase().endsWith(s.toLowerCase()))
				return true;
		return false;
	}
	
	public void load(File dir,Class<?> Type) {
		if(dir.isFile() && !contains(dir.getAbsolutePath())){
			if(NinePatchLoader.is9(dir.getName())) return;
			load(dir.getAbsolutePath(),Type);
			return;
		}
		if (!dir.exists() || dir.isFile()) return;
		
		File[] listFiles = dir.listFiles();
		if (listFiles == null || listFiles.length <= 0) return;
		
		for (File file:listFiles) {
			if(file.isDirectory())
				load(file,Type);
			else loadFile(file.getAbsolutePath(),Type);
		}
	}
	
	public interface AssetsLoadListener {
		public void onLoad();
	}
}