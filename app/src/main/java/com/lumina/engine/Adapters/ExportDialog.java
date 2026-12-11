package com.lumina.engine.Adapters;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import android.app.Activity;
import com.lumina.engine.Helpers.ExportPresets;
import com.lumina.engine.Helpers.ExportThread;
import com.lumina.engine.Helpers.FileUtil;
import com.lumina.engine.R;
import com.lumina.engine.ui.FilePickerDialog;
import com.lumina.engine.ui.ProjectIconCropDialog;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;

/** Export dialog: game icon, identity fields, orientation and options. Built in code, portrait and landscape. */
public class ExportDialog {
	public static ImageView icon;
	public static int RECIEVE_ICON=109;
	public static String imgPath="";
	/** Format chosen before the save picker: false = APK (install), true = AAB (Google Play). */
	public static boolean pendingAab=false;
	/** Preset chosen before the save picker (empty = start from a blank configuration). */
	public static String pendingPreset="";
	private static String iconProject="";
	private static ActivityResultLauncher<String> galleryLauncher;
	private static Runnable iconDone;

	/** Registered by the activity so the icon card can open the system gallery. */
	public static void setGalleryLauncher(ActivityResultLauncher<String> launcher){ galleryLauncher = launcher; }

	/** Opens the system gallery and copies the chosen picture into {@code project}/icon. */
	public static void pickIconFromGallery(Context context,String project,Runnable done){
		Tr.init(context);
		iconProject = project;
		iconDone = done;
		if(galleryLauncher != null) galleryLauncher.launch("image/*");
		else Ui.toast(context,t("export_icon_pick","Choose the icon"));
	}

	/** Copies the image returned by the gallery into project/icon and refreshes the preview. */
	public static void onGalleryResult(Context context,Uri uri){
		if(uri == null || iconProject == null || iconProject.isEmpty()) return;
		if(!(context instanceof Activity)){
			copyIconDirect(context,uri);
			return;
		}
		final Activity activity = (Activity) context;
		final String project = iconProject;
		new Thread(() -> {
			Bitmap bitmap = null;
			File temp = null;
			try{
				temp = new File(activity.getCacheDir(),"project_icon_pick.img");
				try(InputStream in = activity.getContentResolver().openInputStream(uri);
					FileOutputStream out = new FileOutputStream(temp)){
					if(in == null) return;
					byte[] buf = new byte[8192];
					int n;
					while((n = in.read(buf)) > 0) out.write(buf,0,n);
				}
				BitmapFactory.Options bounds = new BitmapFactory.Options();
				bounds.inJustDecodeBounds = true;
				BitmapFactory.decodeFile(temp.getAbsolutePath(),bounds);
				int sample = 1;
				while(Math.max(bounds.outWidth,bounds.outHeight) / (sample * 2) >= 1600) sample *= 2;
				BitmapFactory.Options options = new BitmapFactory.Options();
				options.inSampleSize = sample;
				bitmap = BitmapFactory.decodeFile(temp.getAbsolutePath(),options);
				if(bitmap != null) bitmap = applyExif(bitmap,temp.getAbsolutePath());
			}catch(Throwable ignored){
				bitmap = null;
			}
			final Bitmap decoded = bitmap;
			final File picked = temp;
			activity.runOnUiThread(() -> {
				if(decoded == null){
					Ui.toast(activity,"No se pudo leer la imagen");
					if(picked != null) picked.delete();
					return;
				}
				ProjectIconCropDialog.show(activity,decoded,new File(project),() -> {
					imgPath = new File(new File(project,"icon"),"icon.png").getAbsolutePath();
					showIcon(project);
					if(iconDone != null){ Runnable done = iconDone; iconDone = null; done.run(); }
				});
				if(picked != null) picked.delete();
			});
		},"project-icon-decode").start();
	}

	/** Fallback when there is no Activity to host the cropper (keeps the old direct copy). */
	private static void copyIconDirect(Context context,Uri uri){
		InputStream in = null;
		FileOutputStream out = null;
		try {
			String mime = context.getContentResolver().getType(uri);
			String ext = ".png";
			if(mime != null){
				if(mime.contains("jpeg")) ext = ".jpg";
				else if(mime.contains("webp")) ext = ".webp";
			}
			File dir = new File(iconProject+"/icon");
			dir.mkdirs();
			File[] old = dir.listFiles();
			if(old != null) for(File f : old) f.delete();
			File target = new File(dir,"icon"+ext);
			in = context.getContentResolver().openInputStream(uri);
			if(in == null) return;
			out = new FileOutputStream(target);
			byte[] buf = new byte[8192];
			int n;
			while((n = in.read(buf)) > 0) out.write(buf,0,n);
			out.flush();
			imgPath = target.getAbsolutePath();
			showIcon(iconProject);
			if(iconDone != null){ Runnable done = iconDone; iconDone = null; done.run(); }
		} catch(Throwable t){
			Ui.toast(context,"No se pudo leer la imagen: "+t.getMessage());
		} finally {
			try { if(in != null) in.close(); } catch(Throwable ignored){}
			try { if(out != null) out.close(); } catch(Throwable ignored){}
		}
	}

	/** Applies the EXIF rotation of a gallery picture before it goes to the cropper. */
	private static Bitmap applyExif(Bitmap bitmap,String path){
		try{
			ExifInterface exif = new ExifInterface(path);
			int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
			Matrix matrix = new Matrix();
			switch(orientation){
				case ExifInterface.ORIENTATION_ROTATE_90: matrix.postRotate(90); break;
				case ExifInterface.ORIENTATION_ROTATE_180: matrix.postRotate(180); break;
				case ExifInterface.ORIENTATION_ROTATE_270: matrix.postRotate(270); break;
				case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.postScale(-1,1); break;
				case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.postScale(1,-1); break;
				case ExifInterface.ORIENTATION_TRANSPOSE: matrix.postRotate(90); matrix.postScale(-1,1); break;
				case ExifInterface.ORIENTATION_TRANSVERSE: matrix.postRotate(270); matrix.postScale(-1,1); break;
				default: return bitmap;
			}
			Bitmap rotated = Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
			if(rotated != bitmap) bitmap.recycle();
			return rotated;
		}catch(Throwable ignored){
			return bitmap;
		}
	}

	private static String t(String k, String d){ return Tr.t(k, d); }

	/** Ask APK/AAB or one of the project's export presets, then let the caller open the save picker. */
	public static void chooseFormat(Context context, String project, Runnable afterChoice){
		Tr.init(context);
		final ArrayList<ExportPresets.Preset> presets = new ArrayList<>(ExportPresets.load(project));
		final String[] items = new String[2 + presets.size()];
		items[0] = t("export_format_apk","APK · install on a phone");
		items[1] = t("export_format_aab","AAB · publish on Google Play");
		for(int i=0;i<presets.size();i++) items[2+i] = presets.get(i).label();
		new AlertDialog.Builder(context)
			.setTitle(t("export_format","Export format"))
			.setItems(items,(d,w)->{
				pendingPreset = "";
				if(w == 0) pendingAab = false;
				else if(w == 1) pendingAab = true;
				else {
					ExportPresets.Preset p = presets.get(w - 2);
					pendingAab = p.aab();
					pendingPreset = p.name;
				}
				if(afterChoice != null) afterChoice.run();
			})
			.setNegativeButton(t("export_cancel","Cancel"),null)
			.show();
	}

	/** Kept for callers that do not have a project path (no saved presets are shown). */
	public static void chooseFormat(Context context, Runnable afterChoice){
		chooseFormat(context, null, afterChoice);
	}

	public static void showFor(final Context context,final String project,Uri savePath){
		Tr.init(context);
		final SharedPreferences sh = context.getSharedPreferences("export",Context.MODE_PRIVATE);
		final AlertDialog dialog = new AlertDialog.Builder(context).create();
		final boolean land = Ui.isLandscape(context);
		final boolean aab = pendingAab;
		iconProject = project;
		imgPath = currentIcon(project);
		final ExportPresets.Preset preset = ExportPresets.find(project,pendingPreset);
		if(preset != null && preset.icon != null && !preset.icon.isEmpty() && FileUtil.isExistFile(preset.icon)) imgPath = preset.icon;

		// ---- header
		LinearLayout header = Ui.row(context);
		header.setPadding(Ui.dp(context,18),Ui.dp(context,14),Ui.dp(context,14),Ui.dp(context,12));
		header.setBackgroundColor(Ui.SURFACE_2);
		ImageView hi = Ui.smallIcon(context, R.drawable.ic_lumina_export, Ui.ACCENT, 26);
		header.addView(hi);
		LinearLayout ht = Ui.column(context);
		ht.setPadding(Ui.dp(context,12),0,0,0);
		ht.addView(Ui.title(context,aab?t("export_title_aab","Export the game as AAB"):t("export_title","Export the game as APK")));
		TextView sub = Ui.text(context,new File(project).getName()+" · "+(aab?"AAB (Google Play)":"APK"),12.5f,Ui.TEXT_3);
		sub.setSingleLine(true);
		ht.addView(sub);
		header.addView(ht,Ui.weight(1));

		// ---- fields
		final EditText name = field(context,"My Game",InputType.TYPE_CLASS_TEXT);
		final EditText pkg = field(context,"com.project.MyGame",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		final EditText version = field(context,"1",InputType.TYPE_CLASS_NUMBER);
		final EditText versionName = field(context,"1.0",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		restoreField(sh,project,R.id.name,name,false);
		restoreField(sh,project,R.id.package_name,pkg,false);
		restoreField(sh,project,R.id.version,version,true);
		restoreField(sh,project,R.id.version_name,versionName,false);
		if(preset != null){
			name.setText(preset.appName);
			pkg.setText(preset.packageName);
			version.setText(preset.versionCode);
			versionName.setText(preset.versionName);
		}

		// ---- icon card
		LinearLayout iconCard = Ui.column(context);
		iconCard.setGravity(Gravity.CENTER_HORIZONTAL);
		iconCard.setPadding(Ui.dp(context,14),Ui.dp(context,14),Ui.dp(context,14),Ui.dp(context,14));
		iconCard.setBackground(Ui.rounded(Ui.SURFACE_2,Ui.dp(context,14),Ui.BORDER,Ui.dp(context,1)));
		FrameLayout iconFrame = new FrameLayout(context);
		icon = new ImageView(context);
		icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
		icon.setBackground(Ui.rounded(0xFF121417,Ui.dp(context,18)));
		icon.setClipToOutline(true);
		icon.setOutlineProvider(new android.view.ViewOutlineProvider(){
			@Override public void getOutline(View v, android.graphics.Outline o){ o.setRoundRect(0,0,v.getWidth(),v.getHeight(),Ui.dp(context,18)); }
		});
		iconFrame.addView(icon,new FrameLayout.LayoutParams(Ui.dp(context,84),Ui.dp(context,84)));
		ImageView badge = Ui.smallIcon(context,R.drawable.ic_lumina_edit,Color.WHITE,14);
		badge.setBackground(Ui.rounded(Ui.ACCENT,Ui.dp(context,12)));
		badge.setPadding(Ui.dp(context,5),Ui.dp(context,5),Ui.dp(context,5),Ui.dp(context,5));
		FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(Ui.dp(context,24),Ui.dp(context,24),Gravity.BOTTOM|Gravity.END);
		iconFrame.addView(badge,blp);
		iconCard.addView(iconFrame,new LinearLayout.LayoutParams(Ui.dp(context,84),Ui.dp(context,84)));
		TextView iconLabel = Ui.text(context,t("export_icon_change","Change the game icon"),13.5f,Ui.TEXT);
		iconLabel.setGravity(Gravity.CENTER);
		iconLabel.setPadding(0,Ui.dp(context,10),0,0);
		iconCard.addView(iconLabel);
		TextView iconHint = Ui.text(context,t("export_icon_hint","700 × 400 px (7:4), la proporción de la tarjeta"),11.5f,Ui.TEXT_3);
		iconHint.setGravity(Gravity.CENTER);
		iconCard.addView(iconHint);
		showIcon(project);
		iconCard.setOnClickListener(v->new AlertDialog.Builder(context)
			.setTitle(t("export_icon_pick","Choose the icon"))
			.setItems(new String[]{t("export_icon_project","Project images"),t("export_icon_gallery","Gallery")},(dl,which)->{
				if(which == 1){
					if(galleryLauncher != null) galleryLauncher.launch("image/*");
					else Ui.toast(context,t("export_icon_gallery_missing","Gallery is not available"));
				} else pickProjectIcon(context,project);
			})
			.show());

		// ---- orientation (two choices)
		boolean portraitSaved = sh.getBoolean(project+"or",false);
		final boolean[] portrait = {portraitSaved};
		final LinearLayout seg = Ui.row(context);
		final TextView landBtn = segment(context,t("export_landscape","Landscape"));
		final TextView portBtn = segment(context,t("export_portrait","Portrait"));
		seg.addView(landBtn,Ui.weight(1));
		seg.addView(portBtn,Ui.weight(1));
		seg.setBackground(Ui.rounded(0xFF121417,Ui.dp(context,10),Ui.BORDER,Ui.dp(context,1)));
		seg.setPadding(Ui.dp(context,3),Ui.dp(context,3),Ui.dp(context,3),Ui.dp(context,3));
		final Runnable paintSeg = () -> { mark(context,landBtn,!portrait[0]); mark(context,portBtn,portrait[0]); };
		landBtn.setOnClickListener(v->{ portrait[0]=false; paintSeg.run(); });
		portBtn.setOnClickListener(v->{ portrait[0]=true; paintSeg.run(); });
		if(preset != null) portrait[0]=preset.portrait;
		paintSeg.run();

		// ---- options
		final SwitchCompat merge = new SwitchCompat(context);
		merge.setChecked(sh.getBoolean(project+"-merge",false));
		final SwitchCompat arm = new SwitchCompat(context);
		arm.setChecked(sh.getBoolean(project+"-arm",false));
		if(preset != null){ merge.setChecked(preset.merge); arm.setChecked(preset.arm); }
		View mergeRow = option(context,R.drawable.ic_lumina_grid,t("export_merge_tilesets","Merge images into tilesets (smaller, faster)"),t("export_merge_desc","Packs small pictures into a few pages: faster loading"),merge);
		View armRow = option(context,R.drawable.ic_lumina_gamepad,t("export_arm_only","Phones only (ARM): smaller APK, no emulator libraries"),t("export_arm_desc","Leaves out the PC / emulator libraries"),arm);

		// ---- preset save/delete (presets also appear in the format chooser)
		final String[] currentPreset = {preset == null ? "" : preset.name};
		final EditText presetName = field(context,currentPreset[0].isEmpty()
			? (aab?t("export_preset_aab_default","Google Play"):t("export_preset_apk_default","Android APK"))
			: currentPreset[0],InputType.TYPE_CLASS_TEXT);
		final LinearLayout deletePreset = Ui.button(context,R.drawable.ic_lumina_delete,t("export_preset_delete","Delete preset"),false,null);
		deletePreset.setVisibility(preset == null ? View.GONE : View.VISIBLE);
		LinearLayout savePreset = Ui.button(context,R.drawable.ic_lumina_save,t("export_preset_save","Save preset"),false,v->{
			String pn = presetName.getText().toString().trim();
			if(pn.isEmpty()){
				presetName.setError(t("export_preset_name","Preset name"));
				return;
			}
			if(!pn.equals(currentPreset[0]) && ExportPresets.exists(project,pn)){
				presetName.setError(t("export_preset_exists","That preset name already exists"));
				return;
			}
			String[] data = collect(context,project,portrait[0],version,versionName,pkg,name);
			if(data == null) return;
			ExportPresets.Preset p = new ExportPresets.Preset();
			p.name = pn;
			p.format = aab ? ExportPresets.FORMAT_AAB : ExportPresets.FORMAT_APK;
			p.appName = data[3];
			p.packageName = data[2];
			p.versionCode = data[0];
			p.versionName = data[1];
			p.portrait = portrait[0];
			p.merge = merge.isChecked();
			p.arm = arm.isChecked();
			p.icon = FileUtil.isExistFile(imgPath) ? imgPath : "";
			String err = ExportPresets.save(project,p);
			if(err != null) Ui.toast(context,err);
			else {
				currentPreset[0] = pn;
				deletePreset.setVisibility(View.VISIBLE);
				Ui.toast(context,t("export_preset_saved","Preset saved"));
			}
		});
		deletePreset.setOnClickListener(v->{
			if(currentPreset[0].isEmpty()) return;
			new AlertDialog.Builder(context)
				.setTitle(t("export_preset_delete","Delete preset"))
				.setMessage(currentPreset[0])
				.setPositiveButton(t("delete","Delete"),(d,w)->{
					String err = ExportPresets.delete(project,currentPreset[0]);
					if(err != null) Ui.toast(context,err);
					else {
						currentPreset[0] = "";
						deletePreset.setVisibility(View.GONE);
						Ui.toast(context,t("export_preset_deleted","Preset deleted"));
					}
				})
				.setNegativeButton(t("cancel","Cancel"),null)
				.show();
		});
		LinearLayout presetActions = Ui.row(context);
		presetActions.addView(savePreset,Ui.weight(1));
		LinearLayout.LayoutParams dpLp = Ui.weight(1);
		dpLp.setMarginStart(Ui.dp(context,6));
		presetActions.addView(deletePreset,dpLp);

		LinearLayout form = Ui.column(context);
		form.addView(label(context,t("export_preset","Export preset")));
		form.addView(presetName,Ui.matchWrap());
		form.addView(presetActions,Ui.matchWrap());
		TextView presetHint = Ui.text(context,t("export_preset_hint","Saved in this project and shown when you export again."),11.5f,Ui.TEXT_3);
		presetHint.setPadding(Ui.dp(context,2),0,Ui.dp(context,2),Ui.dp(context,4));
		form.addView(presetHint,Ui.matchWrap());
		form.addView(label(context,t("export_game_name","Game name")));
		form.addView(name,Ui.matchWrap());
		form.addView(label(context,t("export_package","Package name")));
		form.addView(pkg,Ui.matchWrap());
		LinearLayout vr = Ui.row(context);
		LinearLayout v1 = Ui.column(context), v2 = Ui.column(context);
		v1.addView(label(context,t("export_version_code","Version code")));
		v1.addView(version,Ui.matchWrap());
		v2.addView(label(context,t("export_version_name","Version name")));
		v2.addView(versionName,Ui.matchWrap());
		LinearLayout.LayoutParams l1 = Ui.weight(1), l2 = Ui.weight(1);
		l1.setMarginEnd(Ui.dp(context,6)); l2.setMarginStart(Ui.dp(context,6));
		vr.addView(v1,l1); vr.addView(v2,l2);
		form.addView(vr,Ui.matchWrap());
		form.addView(label(context,t("export_orientation","Screen orientation")));
		form.addView(seg,Ui.matchWrap());
		form.addView(label(context,t("export_options","Options")));
		form.addView(mergeRow,Ui.matchWrap());
		form.addView(armRow,Ui.matchWrap());
		try {
			com.lumina.engine.Helpers.SigningManager.Info si = com.lumina.engine.Helpers.SigningManager.ensure(context);
			TextView sign = Ui.text(context,t("export_signature","Signature")+" · SHA-256 "+si.sha256,10.5f,Ui.TEXT_3);
			sign.setPadding(Ui.dp(context,4),Ui.dp(context,8),Ui.dp(context,4),0);
			sign.setContentDescription(t("export_signature_manage","Tap to manage the upload key"));
			sign.setOnClickListener(v -> com.lumina.engine.ui.SigningDialog.show(context));
			form.addView(sign,Ui.matchWrap());
		} catch(Throwable ignored){}

		LinearLayout body = new LinearLayout(context);
		body.setPadding(Ui.dp(context,16),Ui.dp(context,8),Ui.dp(context,16),Ui.dp(context,12));
		if(land){
			body.setOrientation(LinearLayout.HORIZONTAL);
			LinearLayout left = Ui.column(context);
			left.addView(iconCard,Ui.matchWrap());
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(context,190),ViewGroup.LayoutParams.WRAP_CONTENT);
			lp.topMargin = Ui.dp(context,14); lp.setMarginEnd(Ui.dp(context,16));
			body.addView(left,lp);
			body.addView(form,Ui.weight(1));
		} else {
			body.setOrientation(LinearLayout.VERTICAL);
			LinearLayout.LayoutParams lp = Ui.matchWrap();
			lp.topMargin = Ui.dp(context,8);
			body.addView(iconCard,lp);
			body.addView(form,Ui.matchWrap());
		}
		ScrollView scroll = new ScrollView(context);
		scroll.addView(body);

		// ---- footer
		LinearLayout footer = Ui.row(context);
		footer.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
		footer.setPadding(Ui.dp(context,14),Ui.dp(context,10),Ui.dp(context,14),Ui.dp(context,12));
		footer.setBackgroundColor(Ui.SURFACE_2);
		LinearLayout cancel = Ui.button(context,0,t("export_cancel","Cancel"),false,v->dialog.dismiss());
		LinearLayout go = Ui.button(context,R.drawable.ic_lumina_export,t("export_start","Export"),true,v->{
			String[] data = collect(context,project,portrait[0],version,versionName,pkg,name);
			if(data==null) return;
			sh.edit().putBoolean(project+"-arm",arm.isChecked()).putBoolean(project+"-merge",merge.isChecked()).apply();
			ExportThread.mergeTilesets = merge.isChecked();
			ExportThread.armOnly = arm.isChecked() && !aab;
			new ExportThread(context,project,savePath,imgPath,data,aab).start();
			dialog.dismiss();
		});
		LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,Ui.dp(context,42));
		gp.setMarginStart(Ui.dp(context,10));
		footer.addView(cancel,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,Ui.dp(context,42)));
		footer.addView(go,gp);

		LinearLayout root = Ui.column(context);
		root.setBackground(Ui.rounded(Ui.SURFACE,Ui.dp(context,16)));
		root.addView(header,Ui.matchWrap());
		root.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
		root.addView(footer,Ui.matchWrap());
		dialog.setView(root);
		dialog.show();
		Window w = dialog.getWindow();
		if(w!=null){
			w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
			android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
			int width = land ? Math.min(dm.widthPixels-Ui.dp(context,48),Ui.dp(context,640)) : dm.widthPixels-Ui.dp(context,24);
			w.setLayout(width,ViewGroup.LayoutParams.WRAP_CONTENT);
			w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			// body may need to scroll: cap the dialog height
			ViewGroup.LayoutParams rp = root.getLayoutParams();
			if(rp!=null){ rp.height = Math.min(dm.heightPixels-Ui.dp(context,40),Ui.dp(context,land?420:620)); root.setLayoutParams(rp); }
		}
	}

	private static void pickProjectIcon(Context context,String project){
		FilePickerDialog.show(context,t("export_icon_pick","Choose the icon"),project+"/images",new String[]{"jpg","png","jpeg"},true,(file,rel)->{
			try {
				File dir = new File(project+"/icon");
				dir.mkdirs();
				File[] old = dir.listFiles();
				if(old!=null) for(File o:old) o.delete();
				String n = file.getName().toLowerCase();
				String ext = n.endsWith(".jpg")||n.endsWith(".jpeg") ? ".jpg" : ".png";
				FileUtil.copyFile(file.getAbsolutePath(),dir.getAbsolutePath()+"/icon"+ext);
				imgPath = dir.getAbsolutePath()+"/icon"+ext;
				showIcon(project);
			} catch(Throwable ignored){}
		});
	}

	private static String currentIcon(String project){
		File[] files = new File(project+"/icon/").listFiles();
		if(files!=null) for(File f:files){
			String n = f.getName().toLowerCase();
			if(n.endsWith(".png")||n.endsWith(".jpg")||n.endsWith(".jpeg")) return f.getAbsolutePath();
		}
		return "";
	}

	private static void showIcon(String project){
		if(icon==null) return;
		String p = (imgPath != null && FileUtil.isExistFile(imgPath)) ? imgPath : currentIcon(project);
		if(!p.isEmpty()) FilePickerDialog.thumb(icon,new File(p),Ui.dp(icon.getContext(),84));
		else icon.setImageResource(R.drawable.icon);
	}

	private static EditText field(Context c,String def,int type){
		EditText e = Ui.input(c,def,"");
		e.setInputType(type);
		e.setTextSize(15);
		e.setPadding(Ui.dp(c,12),Ui.dp(c,10),Ui.dp(c,12),Ui.dp(c,10));
		return e;
	}

	private static TextView label(Context c,String s){
		TextView t = Ui.text(c,s,12.5f,Ui.TEXT_2);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setPadding(Ui.dp(c,2),Ui.dp(c,12),Ui.dp(c,2),Ui.dp(c,5));
		return t;
	}

	private static TextView segment(Context c,String s){
		TextView t = Ui.text(c,s,14,Ui.TEXT_2);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(Ui.dp(c,38));
		t.setClickable(true);
		return t;
	}

	private static void mark(Context c,TextView t,boolean on){
		t.setBackground(on?Ui.rounded(Ui.ACCENT,Ui.dp(c,8)):null);
		t.setTextColor(on?Color.WHITE:Ui.TEXT_2);
		t.setTypeface(on?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
	}

	private static View option(Context c,int ic,String title,String desc,final SwitchCompat sw){
		LinearLayout row = Ui.row(c);
		row.setPadding(Ui.dp(c,12),Ui.dp(c,10),Ui.dp(c,10),Ui.dp(c,10));
		row.setBackground(Ui.rounded(Ui.SURFACE_2,Ui.dp(c,12),Ui.BORDER,Ui.dp(c,1)));
		row.addView(Ui.smallIcon(c,ic,Ui.ACCENT,22));
		LinearLayout tx = Ui.column(c);
		tx.setPadding(Ui.dp(c,12),0,Ui.dp(c,8),0);
		TextView a = Ui.text(c,title,14,Ui.TEXT);
		TextView b = Ui.text(c,desc,12,Ui.TEXT_3);
		tx.addView(a); tx.addView(b);
		row.addView(tx,Ui.weight(1));
		row.addView(sw);
		row.setClickable(true);
		row.setOnClickListener(v->sw.toggle());
		LinearLayout.LayoutParams lp = Ui.matchWrap();
		lp.bottomMargin = Ui.dp(c,8);
		row.setLayoutParams(lp);
		return row;
	}

	private static void restoreField(SharedPreferences sh,String project,int id,EditText e,boolean number){
		String s = sh.getString(project+id,"");
		if(s.isEmpty()) return;
		try { e.setText(number?(com.lumina.engine.Utils.getInt(s)+""):s); } catch(Exception ex){}
	}

	private static boolean isValidPackage(String s){
		return s != null && s.matches("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$");
	}

	/** [version, versionName, package, name, orientation] or null (an empty field is marked). */
	private static String[] collect(Context context,String project,boolean portrait,EditText version,EditText versionName,EditText pkg,EditText name){
		EditText[] f = {version,versionName,pkg,name};
		int[] ids = {R.id.version,R.id.version_name,R.id.package_name,R.id.name};
		String[] out = new String[5];
		SharedPreferences.Editor ed = context.getSharedPreferences("export",Context.MODE_PRIVATE).edit();
		boolean ok = true;
		for(int i=0;i<4;i++){
			out[i] = f[i].getText().toString().trim();
			if(out[i].isEmpty()){
				f[i].setError(t("export_enter_value","Enter a value"));
				ok = false;
			} else ed.putString(project+ids[i],out[i]);
		}
		if(ok && !isValidPackage(out[2])){
			pkg.setError(t("export_bad_package","Use a unique package like com.yourname.mygame"));
			ok = false;
		}
		if(!ok) return null;
		ed.putBoolean(project+"or",portrait);
		if(FileUtil.isExistFile(imgPath)) ed.putString(project+"-image",imgPath);
		ed.commit();
		out[4] = portrait?"1":"0";
		return out;
	}
}
