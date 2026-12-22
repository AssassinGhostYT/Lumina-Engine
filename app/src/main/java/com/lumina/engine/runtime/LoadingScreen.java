package com.lumina.engine.runtime;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import com.lumina.engine.runtime.Utils.Utils;
import java.io.File;
import net.lingala.zip4j.ZipFile;
import com.lumina.engine.R;

public class LoadingScreen extends Activity {
	volatile boolean extracted = false, crashDone = false, failed = false;
	String path = "", scene = "scene1";
	SharedPreferences sh;

	@Override
	protected void onCreate(Bundle bundle) {
		super.onCreate(bundle);
		setContentView(R.layout.loading_screen);
		final Intent launch = getIntent();
		boolean fromEditor = launch != null && launch.hasExtra("path") && launch.getStringExtra("path") != null && !launch.getStringExtra("path").equals("");
		if (fromEditor) {
			extracted = true;
			path = launch.getStringExtra("path");
			scene = launch.getStringExtra("scene");
			if (scene == null || scene.equals("")) scene = "scene1";
		}
		sh = getSharedPreferences("game", MODE_PRIVATE);
		if (!extracted) CrashLog.install(this);
		final String assetVersion = readAssetFile("version", this);
		final File gameDir = new File(getFilesDir(), "game");
		String[] existing = gameDir.list();
		if ((!extracted) && !assetVersion.isEmpty() && sh.getString("version", "").equals(assetVersion) && existing != null && existing.length > 0) {
			extracted = true; // same build as the extracted one
		} else if (!extracted) new Thread() {
			public void run() {
				try {
					// a new build: everything of the old one goes (images, atlas pages, scenes, scripts of another project with the same package)
					File tmp = new File(getFilesDir(), "game.tmp");
					deleteRec(tmp);
					File zip = new File(getFilesDir(), "temp.file.zip");
					zip.delete();
					extractAssetFile(LoadingScreen.this, "project.zip", zip.getPath());
					ZipFile zipFile = new ZipFile(zip.getPath());
					zipFile.setPassword("tulsgskdiensl626__Xxmoishs".toCharArray());
					zipFile.extractAll(tmp.getPath());
					zip.delete();
					deleteRec(gameDir);
					if (!tmp.renameTo(gameDir)) throw new java.io.IOException("Could not move the extracted game into place");
					sh.edit().putString("version", assetVersion).commit();
					extracted = true;
					openApp();
				} catch (final Exception e) {
					failed = true;
					sh.edit().remove("version").commit();
					runOnUiThread(new Runnable() {
						public void run() {
							showError(e);
						}
					});
				}
			}
		}.start();
		if (fromEditor) crashDone = true; // test run from the editor
		else CrashLog.showPrevious(this, new Runnable() {
			public void run() {
				crashDone = true;
				openApp();
			}
		});
		// No artificial splash delay: open the game as soon as extraction and the crash check are done.
		openApp();
	}

	private void showError(Throwable e) {
		try {
			TextView tv = (TextView) findViewById(R.id.text);
			if (tv != null) {
				tv.setText("error :\n" + Utils.getStackTraceString(e));
				tv.setVisibility(View.VISIBLE);
			}
		} catch (Throwable ignored) {
		}
	}

	static void deleteRec(File f) {
		if (f == null || !f.exists()) return;
		File[] l = f.listFiles();
		if (l != null) for (File c : l) deleteRec(c);
		f.delete();
	}

	private boolean opened;

	private void openApp() {
		runOnUiThread(new Runnable() {
			public void run() {
				openAppOnUi();
			}
		});
	}

	private synchronized void openAppOnUi() {
		if (opened || failed) return;
		if (!extracted || !crashDone) return;
		if (isFinishing() || isDestroyed()) return;
		opened = true;
		Intent intent = new Intent();
		intent.putExtra("path", path);
		intent.putExtra("scene", scene);
		intent.setClass(this, MainActivity.class);
		startActivity(intent);
		finish();
	}

	public static void extractAssetFile(Context context, String file, String to) throws Exception {
		if (!new File(to).exists()) new File(to).createNewFile();
		int count;
		java.io.InputStream input = context.getAssets().open(file);
		java.io.OutputStream output = new java.io.FileOutputStream(to);
		byte data[] = new byte[1024];
		while ((count = input.read(data)) > 0) {
			output.write(data, 0, count);
		}
		output.flush();
		output.close();
		input.close();
	}

	public static String readAssetFile(String file, Context ctx) {
		try {
			java.io.InputStream In = ctx.getAssets().open(file);
			int i = In.available();
			byte[] Bu = new byte[i];
			In.read(Bu);
			In.close();
			String s = new String(Bu, "UTF-8");
			return s;
		} catch (Exception e) {
			Log.e("lumina", Log.getStackTraceString(e));
			return "";
		}
	}
}
