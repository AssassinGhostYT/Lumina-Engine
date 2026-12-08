package com.lumina.engine.runtime.Utils;

import com.lumina.engine.runtime.Items.StageImp;
import java.util.Random;

public abstract class SceneScript {
	public StageImp stage;
	private SceneScript linkedScript;
	public final SceneScript setStage(StageImp stageImp){
		this.stage = stageImp;
		return this;
	}
	public final StageImp getStage(){
		return stage;
	}
	/** The element called name in this scene, or null: findItem("player") / item("player") (no getStage() needed). */
	public PlayerItem findItem(String name){
		try {
			return stage == null ? null : stage.findItem(name);
		} catch(Exception ex){
			return null;
		}
	}
	public PlayerItem item(String name){
		return findItem(name);
	}
	public com.badlogic.gdx.physics.box2d.Joint getJoint(String name){
		return stage == null ? null : stage.getJoint(name);
	}
	/** A Godot-style autoload singleton by name, or null. */
	public <T> T autoload(String name){
		return com.lumina.engine.runtime.Autoload.get(name);
	}
	/** Input Map action from configs/project.json: true while any of its keys is held. */
	public boolean actionPressed(String action){
		return stage != null && stage.actionPressed(action);
	}
	/** Input Map action from configs/project.json: true on the frame it went down. */
	public boolean actionJustPressed(String action){
		return stage != null && stage.actionJustPressed(action);
	}
	public box2dLight.Light findLight(String name){
		return stage == null ? null : stage.findLight(name);
	}
	/** Filled by the generated <scene>SceneRefs base class (elements as fields); a linked script gets them too. */
	public void bindRefs(java.util.Map<String,PlayerItem> items){
		if(linkedScript != null) linkedScript.bindRefs(items);
	}
	public abstract void create();
	public abstract void draw();
	public abstract void pause();
	public abstract void resume();
	
	public final void onCreate(){
		if(linkedScript!=null)
			linkedScript.create();
		create();
	}
	
	public final void onDraw(){
		if(linkedScript!=null)
			linkedScript.onDraw();
		draw();
	}
	
	public final void onPause(){
		if(linkedScript!=null)
			linkedScript.onPause();
		pause();
	}
	
	public final void onResume(){
		if(linkedScript!=null)
			linkedScript.onResume();
		resume();
	}
	
	public SceneScript linkTo(SceneScript sceneScript){
		if(sceneScript.ID == this.ID)
			new RuntimeException("Can\'t link script to itself!");
		else linkedScript = sceneScript;
		if(linkedScript!=null)
			linkedScript.setStage(stage).onCreate();
		return this;
	}
	
	public SceneScript linkTo(Class<? extends SceneScript> cls){
		try {
			SceneScript script = (SceneScript)cls.getConstructors()[0].newInstance();
			linkTo(script);
		} catch(Exception ex){
			
		}
		return this;
	}
	
	public int ID = new Random().nextInt(Integer.MAX_VALUE);
}