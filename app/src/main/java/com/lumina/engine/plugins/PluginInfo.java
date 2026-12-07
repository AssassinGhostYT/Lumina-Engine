package com.lumina.engine.plugins;

import java.util.ArrayList;

public final class PluginInfo {
    public String id = "", name = "", version = "", description = "", entry = "main.js";
    public String dir = "", projectPath = "";
    public final ArrayList<String[]> commands = new ArrayList<>();
    public boolean enabled = true;
    public String error = "";
}
