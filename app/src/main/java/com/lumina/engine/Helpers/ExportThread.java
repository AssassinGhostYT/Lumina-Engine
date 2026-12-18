package com.lumina.engine.Helpers;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.appcompat.app.AlertDialog;
import axml.xml.AxmlUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.lumina.engine.Utils;
import com.lumina.engine.R;
import java.util.ArrayList;
import java.util.Random;
import net.lingala.zip4j.ZipFile;
import com.lumina.engine.BuildConfig;

public class ExportThread extends Thread {
	Context context;
	String apk_path ="/apk/template.apk";
	Uri export_path;
	String project;
	String dataDir;
	String export_temp;
	String[] manifest_values;
	AlertDialog dialog;
	String img;
	String state_prefix="";
	String scenesDexInfo="missing";
	boolean aab;
	/** Export option: pack the small images into a few tileset pages (see TilesetPacker). */
	public static boolean mergeTilesets=false;
	/** Leave out the x86 / x86_64 libraries (phones are ARM): a smaller APK. */
	public static boolean armOnly=false;
	public static String TEMPLATE_NOT_FOUND="Template apk not found!";
	public ExportThread(Context ctx,String p,Uri savePath,String imgPath,String[] manifestV){
		this(ctx,p,savePath,imgPath,manifestV,false);
	}
	public ExportThread(Context ctx,String p,Uri savePath,String imgPath,String[] manifestV,boolean aabExport){
		context = ctx;
		aab = aabExport;
		dialog = new AlertDialog.Builder(context).create();
		//temp2 = FileUtil.getPackageDataDir(context)+export_path;
		apk_path = FileUtil.getPackageDataDir(context)+apk_path;
		project = p;
		export_path = savePath;
		dataDir = FileUtil.getPackageDataDir(context);
		export_temp = dataDir+"/exportTemp/";
		manifest_values = manifestV;
		try {
			java.io.File[] files = new java.io.File(project+"/icon/").listFiles();
			if(files != null && files.length > 0)
				for(java.io.File file:files){
					String name = file.getName().toLowerCase();
					if(name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")){
						img = file.getAbsolutePath();
						break;
					}
				}
		} catch(Exception ex){}
		//img = imgPath;
	}
	
	@Override
	public void run(){
		Looper.prepare();
		state_prefix="";
		try {
			/*
            if(!FileUtil.isExistFile(apk_path)){
				post(new Runnable(){
					@Override
					public void run(){
						onError(TEMPLATE_NOT_FOUND);
					}
				});
				return;
			}
            */
			onProgress(com.lumina.engine.ui.Tr.t("export_p_prepare","Preparing the project..."));
			// never reuse files from a previous export: an old manifest/icon/dex would silently win
			FileUtil.deleteFile(export_temp);
			new java.io.File(export_temp).mkdirs();
			if(!ensureScenesDex()) return;
			FileUtil.deleteFile(export_temp+"/assets");
			onProgress(com.lumina.engine.ui.Tr.t("export_p_extract","Extracting the template files..."));
			//if(!FileUtil.isExistFile(dataDir+"/export.apk")) {
				FileUtil.writeFile(dataDir+"/export.apk","");
				Utils.extractAssetFile(context,"files/template.zip",dataDir+"/export.apk");
                //Utils.unzipf(dataDir+"/export.apk",export_temp,"");
			//}
			
			onProgress(com.lumina.engine.ui.Tr.t("export_p_prepare","Preparing the project..."));
			
			Utils.extractAssetFile(context,"files/empty.zip",export_temp+"/assets/project.zip");
			String source = project;
			boolean hasCppSources = CppProjectSupport.hasSources(new java.io.File(project));
			if(mergeTilesets || hasCppSources){
				// work on a copy: the project itself is never changed
				if (mergeTilesets) onProgress(com.lumina.engine.ui.Tr.t("export_p_merge","Merging images into tilesets..."));
				// the copy keeps the project's folder name: it is the root folder of the zip and the game looks for it
				String copyRoot = dataDir+"/exportProject";
				FileUtil.deleteFile(copyRoot);
				String copy = copyRoot+"/"+new java.io.File(project).getName();
				FileUtil.copyDir(project,copy);
				try {
					if (mergeTilesets) TilesetPacker.pack(new java.io.File(copy),null);
					if (hasCppSources) {
						onProgress("Preparing C++ sources for the native export...");
						CppProjectSupport.prepare(new java.io.File(copy));
					}
					source = copy;
				} catch(Throwable t){
					onProgress("C++ export preparation skipped: "+t.getMessage());
					source = copy;
				}
			}
			// Raw models (FBX / OBJ / BLEND / DAE / 3DS / ...) are converted to a sibling GLB before packing,
			// and heavy GLB / GLTF files are pre-optimized, so the exported game can load them through the
			// generated files without Assimp or full-size mobile decoding.
			try {
				int prepared = com.lumina.engine.runtime.d3.ModelImporter.prepareAll(new java.io.File(source, "models"));
				if (prepared > 0) onProgress(com.lumina.engine.ui.Tr.t("export_p_models", "Converting 3D models...") + " (" + prepared + ")");
			} catch (Throwable t) {
				onProgress("3D model conversion skipped: " + t.getMessage());
			}
			Utils.zipf(source,export_temp+"/assets/project.zip","tulsgskdiensl626__Xxmoishs");
			if(!source.equals(project)) FileUtil.deleteFile(dataDir+"/exportProject");
			try {
				ZipFile zipFile=new ZipFile(export_temp+"/assets/project.zip","tulsgskdiensl626__Xxmoishs".toCharArray());
				zipFile.removeFile("Events");
				zipFile.removeFile("java");
				zipFile.removeFile("scripts");
                zipFile.removeFile("log");
			} catch(Exception exception){}
			String manifest = String.format(Utils.readAssetFile("java/manifest.xml",context),(Object[])manifest_values);
			FileUtil.writeFile(export_temp+"/manifest",manifest);
			if (img != null && !img.isEmpty() && FileUtil.isExistFile(img)) {
            // The template's resources.arsc points at res/drawable/icon.jpg, so the custom icon must be stored under
            // exactly that name whatever its real format (Android decodes images by content, not by extension).
            String destinationPath = export_temp + "/res/drawable/icon.jpg";
        
            // Delete the placeholder file
            FileUtil.deleteFile(export_temp + "/res/drawable/icon.jpg");
        
            // Copy the file to the new destination with the correct extension
            FileUtil.copyFile(img, destinationPath);
        }

			FileUtil.writeFile(export_temp+"/assets/version",""+new Random().nextInt(9999999));
			addScenesDex();
			onProgress(com.lumina.engine.ui.Tr.t("export_p_manifest","Writing the manifest..."));
			AxmlUtil.encodeFile(export_temp+"/manifest",export_temp+"/AndroidManifest.xml");
			FileUtil.moveFile(export_temp+"/manifest",dataDir+"/manifest.debug.xml");
			onProgress(com.lumina.engine.ui.Tr.t("export_p_build","Building the APK..."));
			//FileUtil.copyFile(apk_path,dataDir+"/export.apk");
			
			Utils.zipFolderContents(export_temp,dataDir+"/export.apk","");
			if(!aab) stripNatives(dataDir+"/export.apk");
			onProgress(aab?com.lumina.engine.ui.Tr.t("export_p_aab","Building the AAB for Google Play...")
				:com.lumina.engine.ui.Tr.t("export_p_sign","Signing..."));
			String signed;
			if(aab){
				java.io.File out = new java.io.File(dataDir+"/export.sign.aab");
				try {
					AabExporter.build(context,new java.io.File(dataDir+"/export.apk"),out,img,
						manifest_values.length>2?manifest_values[2]:"com.lumina.engine.game",
						Integer.parseInt(manifest_values[0]),
						manifest_values.length>1?manifest_values[1]:"1.0",
						manifest_values.length>3?manifest_values[3]:"My Game",
						"1".equals(manifest_values.length>4?manifest_values[4]:"0"));
				} catch(Throwable t){
					onError("No se pudo crear el AAB firmado:\n"+Log.getStackTraceString(t));
					return;
				}
				signed = out.getAbsolutePath();
			} else {
				FileUtil.writeFile(dataDir+"/export.sign.apk","");
				try {
					SigningManager.signApk(context,dataDir+"/export.apk",dataDir+"/export.sign.apk");
				} catch(Throwable t){
					onProgress("Release key unavailable, using the template key: "+t.getMessage());
					SignUtil.sign(context,dataDir+"/export.apk",dataDir+"/export.sign.apk");
				}
				signed = dataDir+"/export.sign.apk";
			}
			onProgress(com.lumina.engine.ui.Tr.t("export_p_move","Saving to the chosen place..."));
			// an existing file chosen to overwrite is emptied first and cut to the new size (no broken APK)
			UriUtils.copyUriToUriChecked(context,Uri.fromFile(new java.io.File(signed)),export_path);
			FileUtil.deleteFile(signed);
			onSuccess(com.lumina.engine.ui.Tr.t("export_p_done","Done")
				+"\n"+com.lumina.engine.ui.Tr.t("export_p_path","Path")+" : "+FileUtil.convertUriToFilePath(context,export_path)
				+"\n"+(aab?"AAB (Google Play)":"APK")+" · Package : "+(manifest_values.length>2?manifest_values[2]:"?")
				+"\nName : "+(manifest_values.length>3?manifest_values[3]:"?")
				+"\nScenes dex : "+scenesDexInfo);
		} catch(Exception ex){
			onError(Log.getStackTraceString(ex));
		}
	}
	
	/** True when the project has Java scene code; those projects need a compiled dex/scenes.dex. */
	private boolean hasJavaSources(java.io.File dir){
		java.io.File[] files = dir.listFiles();
		if(files == null) return false;
		for(java.io.File f : files){
			if(f.isDirectory()){ if(hasJavaSources(f)) return true; }
			else if(f.getName().endsWith(".java")) return true;
		}
		return false;
	}

	/**
	 * Compiling in the editor moves java/classes.dex to dex/scenes.dex. If the user exported without a successful build,
	 * stop here instead of writing an APK that will crash with ClassNotFoundException.
	 */
	private boolean ensureScenesDex(){
		try {
			java.io.File dex = new java.io.File(project+"/dex/scenes.dex");
			if(dex.isFile() && dex.length() > 0) return true;
			java.io.File built = new java.io.File(project+"/java/classes.dex");
			if(built.isFile() && built.length() > 0){
				FileUtil.copyFile(built.getAbsolutePath(),dex.getAbsolutePath());
				if(dex.isFile() && dex.length() > 0) return true;
			}
			if(!hasJavaSources(new java.io.File(project+"/java"))) return true;
			onError("Falta el dex de las escenas (dex/scenes.dex).\nAbre el proyecto y pulsa Play/Compilar hasta que termine bien; luego exporta otra vez.");
			return false;
		} catch(Throwable t){
			onError("No se pudo preparar el dex de las escenas:\n"+t);
			return false;
		}
	}

	/**
	 * Puts the compiled scenes (dex/scenes.dex) in the APK as classes(N+1).dex, N = the last classes*.dex of the template, so the game
	 * loads its scene classes straight from the APK. Without a dex the game keeps using the one inside project.zip.
	 */
	private void addScenesDex(){
		try {
			java.io.File dex = new java.io.File(project+"/dex/scenes.dex");
			java.io.File[] old = new java.io.File(export_temp).listFiles();
			if(old != null) for(java.io.File f : old) if(f.getName().matches("classes\\d*\\.dex")) f.delete();
			if(!dex.isFile() || dex.length() == 0) return;
			scenesDexInfo = "OK ("+dex.length()+" bytes)";
			int last = 1;
			java.util.regex.Pattern pat = java.util.regex.Pattern.compile("classes(\\d*)\\.dex");
			for(Object h : new ZipFile(dataDir+"/export.apk").getFileHeaders()){
				java.util.regex.Matcher m = pat.matcher(((net.lingala.zip4j.model.FileHeader) h).getFileName());
				if(m.matches()) last = Math.max(last, m.group(1).isEmpty() ? 1 : Integer.parseInt(m.group(1)));
			}
			FileUtil.copyFile(dex.getAbsolutePath(), export_temp+"/classes"+(last+1)+".dex");
			onProgress("Scenes added as classes"+(last+1)+".dex");
		} catch(Throwable t){
			onProgress("Scenes dex not added to the APK : "+t);
		}
	}
	
	/** Smaller APK: no Bullet (3D physics) library when the project has no 3D scene, no x86 libraries when asked. */
	private void stripNatives(String apk){
		try {
			boolean has3D = false;
			java.io.File[] cfgs = new java.io.File(project+"/configs").listFiles();
			if(cfgs != null) for(java.io.File f : cfgs){
				String t = FileUtil.readFile(f.getAbsolutePath());
				if(t == null) continue;
				String flat = t.replace(" ","");
				if(flat.contains("\"sceneType\":\"3D\"") || flat.contains("\"sceneType\":\"2.5D\"")) { has3D = true; break; }
			}
			ZipFile z = new ZipFile(apk);
			java.util.ArrayList<String> rm = new java.util.ArrayList<>();
			for(Object o : z.getFileHeaders()){
				String n = ((net.lingala.zip4j.model.FileHeader) o).getFileName();
				if(!n.startsWith("lib/")) continue;
				if(!has3D && n.endsWith("libgdx-bullet.so")) rm.add(n);
				else if(armOnly && (n.startsWith("lib/x86/") || n.startsWith("lib/x86_64/"))) rm.add(n);
			}
			if(!rm.isEmpty()) z.removeFiles(rm);
			if(!rm.isEmpty()) onProgress("Left out "+rm.size()+" native libraries"+(has3D?"":" (no 3D scene: no Bullet)"));
		} catch(Throwable t){
			onProgress("Native libraries kept: "+t);
		}
	}

	public void onSuccess(final String message){
		post(()->{
			if(dialog!=null&&dialog.isShowing()) dialog.dismiss();
			MaterialAlertDialogBuilder alertD=new MaterialAlertDialogBuilder(context);
			alertD.setMessage(message);
			alertD.setCancelable(false);
			alertD.setNegativeButton(com.lumina.engine.ui.Tr.t("export_cancel","Cancel"),(dl,which)->{
				
			});
			if(aab){
				alertD.setPositiveButton(com.lumina.engine.ui.Tr.t("ok","OK"),(dl,which)->{});
				alertD.create().show();
				return;
			}
			alertD.setPositiveButton(com.lumina.engine.ui.Tr.t("export_install","Install"),(dl,which)->{
			    android.os.StrictMode.setVmPolicy(new
			android.os.StrictMode.VmPolicy.Builder().build());
			if(android.os.Build.VERSION.SDK_INT>=24){
							try{
											java.lang.reflect.Method
											m=android.os.StrictMode.class.getMethod(
											"disableDeathOnFileUriExposure");
											m.invoke(null);
							}
							catch(Exception e) {
											//showMessage(e.toString());
							}
			}
				com.lumina.engine.ui.EditorShell shell = com.lumina.engine.ui.EditorShell.current;
				if(shell != null) shell.openProjectLogcat();
				String packageName = manifest_values != null && manifest_values.length > 2 ? manifest_values[2] : null;
				ApkInstaller.installAndLaunch(context,export_path,packageName);
			});
			alertD.create().show();
		});
	}
	
	public void onError(final String message){
		post(()->{
			dialog = Utils.updateMessage(dialog,message,true);
		});
	}
	
	public void onProgress(final String status){
		state_prefix+=">";
		post(()->{
			dialog = Utils.updateMessage(dialog,state_prefix+" "+status,false);
		});
	}
	
	public String getApkPath(){
		return apk_path;
	}
	
	public void post(Runnable runnable){
		new Handler(Looper.getMainLooper()).post(runnable);
	}
}