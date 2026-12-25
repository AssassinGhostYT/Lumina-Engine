package com.lumina.engine.ElementDefs;

import com.lumina.engine.runtime.Items.StageImp;
import com.lumina.engine.runtime.Items.MapItem;
import java.lang.reflect.Field;

public class MapDef extends ItemDef {
	public ElementEvent elementEvents;
	public static final String TYPE="MAP";
	public String name="",Map="",Tint="",parentName ="",Script="",type="DYNAMIC";
	public boolean Visible=true;
	public float x=0,y=0,z=0,rotation=0;
	
	public MapDef(){
		
	}
	
	public MapItem build(StageImp stageImp){
		if(name.equals("")) throw new RuntimeException("set name to the item..!!");
		if(Version.equals(""))
		    throw new RuntimeException("Version of this scene is old, repoen the scene and click run to fix that");
		if(parentName!=null && parentName.equals(""))
		    parentName = name;
		return MapItem.create(stageImp,this,elementEvents);
	}
	
	public MapDef getClone(String newName) {
        MapDef clone = new MapDef();
		clone.Pivot = this.Pivot;
		clone.Pivot_X = this.Pivot_X;
		clone.Pivot_Y = this.Pivot_Y;
        clone.elementEvents = this.elementEvents;
        clone.type = this.type;
        clone.name = newName;
        clone.parentName = (parentName != null && !parentName.equals("")) ? parentName : name;
        clone.Map = this.Map;
        clone.Tint = this.Tint;
        clone.Script = this.Script;
        clone.Visible = this.Visible;
        clone.x = this.x;
        clone.y = this.y;
        clone.z = this.z;
        clone.rotation = this.rotation;
        return clone;
    }
}