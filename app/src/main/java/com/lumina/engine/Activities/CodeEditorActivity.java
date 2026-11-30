package com.lumina.engine.Activities;

import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.lumina.engine.CodeEditor.EngineLanguage;
import com.lumina.engine.CodeEditor.SmartEditor;
import com.lumina.engine.Helpers.EngineSettings;
import com.lumina.engine.Helpers.FileUtil;
import com.lumina.engine.Items.Editor;
import com.lumina.engine.editor.TestApp;
import com.lumina.engine.R;
import com.lumina.engine.team.TeamSession;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.Utils;
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme;
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage;
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry;
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry;
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver;
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel;
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry;
import io.github.rosemoe.sora.text.ContentIO;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.event.ContentChangeEvent;
import io.github.rosemoe.sora.widget.CodeEditor;
import io.github.rosemoe.sora.widget.SelectionMovement;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.eclipse.tm4e.core.registry.IThemeSource;
/*
    Advanced code editor using tyron java completion library and sora editor.....
*/
public class CodeEditorActivity extends AppCompatActivity {

	/** Code is always edited in portrait; when it closes the game editor returns to the project's orientation. */
	public static Class<? extends CodeEditorActivity> forScene(){
		return CodeEditorPortraitActivity.class;
	}

	/** The new script extends the scene's generated Refs base class: make sure that class exists (from the saved scene). */
	private File[] csharpSources(){
		List<File> files = new ArrayList<>();
		File current = new File(path);
		try {
			String root = com.lumina.engine.CodeEditor.SmartProject.rootOf(path);
			if(root != null) collectCSharp(new File(root), files);
		} catch(Throwable ignored){}
		if(!files.contains(current)) files.add(current);
		Collections.sort(files);
		return files.toArray(new File[0]);
	}

	private static void collectCSharp(File dir, List<File> out){
		File[] children = dir.listFiles();
		if(children == null) return;
		for(File child : children){
			if(child.isDirectory()){
				String name = child.getName();
				if(name.startsWith(".") || name.equals("build") || name.equals("bin") || name.equals("obj")) continue;
				collectCSharp(child, out);
			} else if(child.getName().toLowerCase().endsWith(".cs")){
				out.add(child);
			}
		}
	}

	private void writeSceneRefs(String scene){
		try {
			String root = com.lumina.engine.CodeEditor.SmartProject.rootOf(path);
			if(root != null)
				com.lumina.engine.Helpers.CodeGenerator.writeRefs(new com.lumina.engine.Helpers.editor.Project(root), scene);
		} catch(Throwable ignored){}
	}

	CodeEditor editor;
	SmartEditor smart;
	String path;
	View save;
	TextView save_info;
	private boolean teamReady;
	private boolean applyingRemote;
	private final TeamSession.Listener teamListener = new TeamSession.Listener() {
		@Override public void onText(TeamSession session, String changed, String text) {
			if (path != null && path.equals(changed)) applyRemote(text);
		}
		@Override public void onError(TeamSession session, String message) {
			runOnUiThread(() -> android.widget.Toast.makeText(CodeEditorActivity.this, message, android.widget.Toast.LENGTH_SHORT).show());
		}
	};
	@Override
	protected void onCreate(Bundle arg0) {
		super.onCreate(arg0);
		Utils.setLanguage(this);
		setContentView(R.layout.code_editor);
		save = findViewById(R.id.save);
		save_info = findViewById(R.id.save_info);
		path = getIntent().getStringExtra("path");
		editor = findViewById(R.id.editor);
		try {
			String fileName = new File(path).getName();
			((TextView) findViewById(R.id.textview1)).setText(fileName);
			((TextView) findViewById(R.id.file_badge)).setText(fileName.isEmpty() ? "?" : fileName.substring(0, 1).toUpperCase());
		} catch (Throwable ignored) {}
		// a binary or huge file would freeze / crash the editor: show it by pages instead
		try {
			File big = new File(path);
			if(big.isFile() && (com.lumina.engine.ui.PagedFileDialog.looksBinary(big) || big.length() > 1500 * 1024)){
				androidx.appcompat.app.AlertDialog pd = com.lumina.engine.ui.PagedFileDialog.show(this, big, null);
				if(pd != null) pd.setOnDismissListener(x -> finish()); else finish();
				return;
			}
		} catch(Throwable ignored){}
		// the bars (symbols + save) must stay above the keyboard (edge-to-edge ignores adjustResize)
		androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
			androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
			androidx.core.graphics.Insets ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
			v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
			return androidx.core.view.WindowInsetsCompat.CONSUMED;
		});
		// no keyboard suggestions / auto-correct while coding
		editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
				| android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
		try {
			io.github.rosemoe.sora.widget.component.EditorAutoCompletion ac = editor.getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class);
			ac.setEnabledAnimation(true);
			ac.setHighlightMatchedLabel(true);
		} catch(Throwable ignored){}
		if(android.text.TextUtils.getLayoutDirectionFromLocale(java.util.Locale.getDefault()) == android.view.View.LAYOUT_DIRECTION_RTL)
			findViewById(R.id.back).setScaleX(-1f);
		
		findViewById(R.id.keyboard).setOnClickListener(v->{
			if(!showKeyboard())
				hideKeyboard();
		});
		
		View runCs = findViewById(R.id.run_cs);
		if(path != null && path.toLowerCase().endsWith(".cs")
				&& com.lumina.engine.csharp.CSharpRuntime.isAvailable()){
			runCs.setVisibility(View.VISIBLE);
			runCs.setOnClickListener(v->{
				FileUtil.writeFile(path, editor.getText().toString());
				File[] sources = csharpSources();
				String[] paths = new String[sources.length];
				for(int i=0;i<sources.length;i++) paths[i] = sources[i].getAbsolutePath();
				// Mono/Roslyn run in their own process: a native crash or a long
				// stop-the-world pause cannot close the editor or the running game.
				android.content.Intent intent = new android.content.Intent(
						this, com.lumina.engine.csharp.CSharpRunActivity.class);
				intent.putExtra(com.lumina.engine.csharp.CSharpRunActivity.EXTRA_FILES, paths);
				intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
				startActivity(intent);
			});
		}

		findViewById(R.id.back).setOnClickListener(v->{
			back();
		});
		getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
			@Override
			public void handleOnBackPressed() {
				back();
			}
		});
		//adding symbols
		LinearLayout symbolsLinear = findViewById(R.id.symbols);
		symbolsLinear.getChildAt(0).setOnClickListener(v->{
			editor.insertText("    ",4);
			//editor.moveSelectionRight();
		});
		String smbls="{};:()\"'[]%+-*/=&|!?⬿⤳↑↓←→";
		for(char c:smbls.toCharArray()){
			TextView text = new TextView(this);
			int pd = Utils.convertPixelsToDp(this,8);
			int hg = Utils.convertPixelsToDp(this,34);
			int wd = Utils.convertPixelsToDp(this,48);
			text.setTextColor(0xFFF0FFF6);
			text.setGravity(android.view.Gravity.CENTER);
			text.setBackgroundResource(R.drawable.code_key_bg);
			text.setPadding(pd,pd,pd,pd);
			text.setLayoutParams(new LinearLayout.LayoutParams(wd,hg));
			text.setText(c+"");
			text.setOnClickListener(v->{
				switch(c){
					case '→':
					editor.moveSelection(SelectionMovement.RIGHT);
					break;
					case '←':
					editor.moveSelection(SelectionMovement.LEFT);
					break;
					case '↓':
					editor.moveSelection(SelectionMovement.DOWN);
					break;
					case '↑':
					editor.moveSelection(SelectionMovement.UP);
					break;
					case '⬿':
					if(editor.canUndo())
						editor.undo();
					break;
					case '⤳':
					if(editor.canRedo())
						editor.redo();
					break;
					default :
						editor.insertText(""+c,1);
				}
			});
			symbolsLinear.addView(text);
		}
		
		try {
		File file = new File(path);
		if(FileUtil.readFile(path).equals("")){
			if(getIntent().getBooleanExtra("body",false)){
				String sceneName = Editor.getCurrentEditor().getScene();
				writeSceneRefs(sceneName);
				FileUtil.writeFile(path,String.format(Utils.readAssetFile("java/script.java",this),getIntent().getStringExtra("name"),sceneName,sceneName.toLowerCase()));
			}
			if(!getIntent().hasExtra("body") && !getIntent().hasExtra("scene")){
				String lowerPath = path == null ? "" : path.toLowerCase();
				if(lowerPath.endsWith(".cpp")) FileUtil.writeFile(path, "#include \"lumina_game.h\"\n\nnamespace lumina {\nvoid update(float deltaSeconds) {\n    (void)deltaSeconds;\n    // Escribe aquí la lógica de tu juego\n}\n}\n");
				else if(lowerPath.endsWith(".h") || lowerPath.endsWith(".hpp")) FileUtil.writeFile(path, "#pragma once\n\n// Declaraciones de tu juego\n");
				else if(lowerPath.endsWith(".cs")) FileUtil.writeFile(path, "using System;\nusing Nebulon;\n\npublic class Player\n{\n    void Start()\n    {\n        Engine.Log(\"Hola desde C# \" + Engine.Version);\n        if (Engine.IsGameRunning)\n        {\n            Entity player = Engine.Find(\"Player\");\n            if (player != null) player.Y += 10;\n        }\n    }\n\n    void Update()\n    {\n        if (Engine.Input.IsKeyDown(\"A\")) Engine.Log(\"izquierda\");\n    }\n}\n");
				else if(lowerPath.endsWith(".json")) FileUtil.writeFile(path, "{\n  \"name\": \"Nebulon Project\",\n  \"version\": 1\n}\n");
			}
			if(getIntent().hasExtra("scene") && !getIntent().getStringExtra("scene").equals("")){
				String sceneName = getIntent().getStringExtra("scene");
				writeSceneRefs(sceneName);
				FileUtil.writeFile(path,String.format(Utils.readAssetFile("java/SceneScript.java",this),sceneName,sceneName.toLowerCase()));
			}
		}
		if(file.exists()){
			FileInputStream fis=new FileInputStream(file);
			Content content=ContentIO.createFrom(fis);
			editor.setText(content);
		}// else editor.setText("Hello To Nebulon Engine..");
		} catch(Error | Exception ex){
			
		}
		setupTeam();
		findViewById(R.id.rotate).setOnClickListener(new View.OnClickListener(){
			@Override
			public void onClick(View arg0) {
				setRequestedOrientation(getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE?ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE); 
				
			}
		});
		
		try {
		loadTMThemes(this);
		TextMateColorScheme scheme = TextMateColorScheme.create(ThemeRegistry.getInstance());
		editor.setColorScheme(scheme);
		smart = new SmartEditor(this, editor, path, (TextView) findViewById(R.id.hint_bar), (TextView) findViewById(R.id.error_badge));
		EngineLanguage eng= new EngineLanguage(editor, smart, path);
		eng.setAutoCompletionEnabled(TestApp.getCurrentApp().preferences.getBoolean("Auto Completion",true));
		editor.setEditorLanguage(eng);
		smart.setBusyView(findViewById(R.id.init_progress));
		smart.start();
		if(getIntent().hasExtra("goto_line")){
			final int gl = getIntent().getIntExtra("goto_line", 1), gc = getIntent().getIntExtra("goto_col", 1), ge = getIntent().getIntExtra("goto_end", -1);
			final String gm = getIntent().getStringExtra("goto_msg");
			editor.post(() -> {
				smart.showExternalAt(gl, gc, ge, gm == null ? "" : gm);
				smart.goTo(gl, gc, ge);
			});
		}
		} catch(Exception ex){
			//Utils.showMessage(this,"Error : \n"+Log.getStackTraceString(ex));
			//editor.setEditorLanguage();
		}
		
		save.setOnClickListener(view->{
			FileUtil.writeFile(path,editor.getText().toString());
			save_info.animate().setStartDelay(0).scaleY(1).setDuration(300).withEndAction(new Runnable(){
				@Override
				public void run() {
					save_info.animate().setStartDelay(300).setDuration(300).scaleY(0).withEndAction(null).start();
				}
			}).start();
		});
	}
	
	@Override
	protected void onStop() {
		super.onStop();
		// leaving the editor: variables declared in a Body / Scene script show up in Properties (background scan, never blocks)
		try {
			com.lumina.engine.ui.behaviors.ScriptVarWatcher.onEditorClosed(path);
		} catch(Throwable ignored){}
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		TeamSession.get().removeListener(teamListener);
		String scene = com.lumina.engine.ui.Bridge.editor() == null ? "" : com.lumina.engine.ui.Bridge.editor().getScene();
		TeamSession.get().here(scene == null || scene.isEmpty() ? "" : "scene", scene == null ? "" : scene, "");
		if(smart != null) smart.destroy();
	}

	private void setupTeam() {
		if (path == null || editor == null) return;
		String root = com.lumina.engine.CodeEditor.SmartProject.rootOf(path);
		if (root == null) return;
		TeamSession.get().init(this);
		TeamSession.get().addListener(teamListener);
		TeamSession.get().here("code", "", path);
		editor.setEditable(false);
		TeamSession.get().load(this, root, () -> {
			if (TeamSession.get().membership() == null) {
				editor.setEditable(true);
				return;
			}
			final boolean canEdit = TeamSession.get().canEdit();
			if (!canEdit) {
				android.widget.Toast.makeText(this, Tr.t("team_read_only", "Read only: your permission in this team is viewer"), android.widget.Toast.LENGTH_SHORT).show();
			}
			String local = editor.getText().toString();
			TeamSession.get().openFile(path, local, text -> {
				if (text != null && !text.equals(editor.getText().toString())) applyRemote(text);
				teamReady = true;
				editor.setEditable(canEdit);
			});
		});
		editor.subscribeEvent(ContentChangeEvent.class, (event, unsubscribe) -> {
			if (!teamReady || applyingRemote) return;
			int action = event.getAction();
			if (action == ContentChangeEvent.ACTION_INSERT) {
				TeamSession.get().localInsert(path, event.getChangeStart().index, event.getChangedText().toString());
			} else if (action == ContentChangeEvent.ACTION_DELETE) {
				TeamSession.get().localDelete(path, event.getChangeStart().index, event.getChangeEnd().index);
			} else if (action == ContentChangeEvent.ACTION_SET_NEW_TEXT) {
				TeamSession.get().localReplace(path, editor.getText().toString());
			}
		});
	}

	private void applyRemote(String text) {
		if (text == null || editor == null) return;
		if (text.equals(editor.getText().toString())) return;
		int left = editor.getCursor().getLeft();
		int right = editor.getCursor().getRight();
		applyingRemote = true;
		try {
			editor.getText().replace(0, editor.getText().length(), text);
			int len = editor.getText().length();
			editor.setSelection(Math.min(left, len), Math.min(right, len));
		} catch (Throwable ignored) {
		}
		editor.post(() -> applyingRemote = false);
	}
	
	/*@Override
	public void onBackPressed() {
		super.onBackPressed();
		if(Build.VERSION.SDK_INT<31) back();
	}*/
	
	private void back(){
		if(!FileUtil.readFile(path).equals(editor.getText().toString())){
			AlertDialog.Builder dialog = new AlertDialog.Builder(this);
			dialog.setPositiveButton("Save",new DialogInterface.OnClickListener(){
				@Override
				public void onClick(DialogInterface arg0, int arg1) {
					FileUtil.writeFile(path,editor.getText().toString());
					finish();
				}
			});
			dialog.setMessage("Do you want to save edits ?");
			dialog.setNegativeButton("Cancel",(dl,i)->{
				
			});
			dialog.setNeutralButton("Exit",(dl,i)->{
				finish();
			});
			dialog.create().show();
		} else finish();
	}
	
	private static boolean languagesLoaded;

	//by abodi Nagdat... :) 
	public static void loadTMThemes(Context context) {
		FileProviderRegistry.getInstance()
		.addFileProvider(new AssetsFileResolver(context.getAssets()));
		if (!languagesLoaded) {
			try {
				GrammarRegistry.getInstance().loadGrammars("editor/languages.json");
				languagesLoaded = true;
			} catch (Throwable e) {
				e.printStackTrace();
			}
		}
		ThemeRegistry scheme = ThemeRegistry.getInstance();
		String light = "editor/codestudio.json";
		for (String theme : new String[] { "editor/darcula.json", light }) {
			String path =  theme;
			try {
				scheme.loadTheme(
				new ThemeModel(
				IThemeSource.fromInputStream(
				FileProviderRegistry.getInstance().tryGetInputStream(path),
				path,
				null),
				theme));
				} catch(Error | Exception e) {
				e.printStackTrace();
			}
		}
		
		scheme.setTheme(light);
	}
	
	public boolean hideKeyboard() {
		InputMethodManager _inputMethodManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
		if(_inputMethodManager.isActive()) return false;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S){
			_inputMethodManager.hideSoftInputFromWindow(editor.getWindowToken(),InputMethodManager.HIDE_IMPLICIT_ONLY);
		} else
			_inputMethodManager.toggleSoftInput(InputMethodManager.HIDE_IMPLICIT_ONLY, 0);
		return true;
	}
	
	public boolean showKeyboard() {
		InputMethodManager _inputMethodManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
		if(!_inputMethodManager.isActive()) return false;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.S){
			_inputMethodManager.showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT);
		} else
			_inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
		return true;
	}
}