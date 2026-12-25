package com.lumina.engine.runtime.Utils;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
import com.lumina.engine.Helpers.rtl.RtlFreeTypeFontGenerator;
import com.lumina.engine.Helpers.rtl.RtlController;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import java.io.FileReader;
import java.lang.reflect.Field;
import java.text.ParseException;
import java.text.NumberFormat;
import java.util.Locale;

public class Utils {
		public static String error_tag="lumina_error",seperator=".lumina.Seperator.";
		/** Line height of the old default.fnt at Font Scale 1 (kept so existing layouts do not change). */
		public static final float LEGACY_LINE_HEIGHT = 20f;
		private static final int DEFAULT_FONT_SIZE = 80;
		private static volatile BitmapFont defaultFont;
		private static volatile Object defaultFontOwner;

		private static String defaultFontChars() {
			StringBuilder sb = new StringBuilder(192);
			for (int c = 32; c <= 126; c++) sb.append((char) c);
			for (int c = 160; c <= 255; c++) sb.append((char) c);
			return sb.toString();
		}

		/**
		 * Shared crisp default font: DroidSans rendered by FreeType at high resolution with mipmaps, covering ASCII and
		 * Latin-1 accents (Spanish and Western European letters). Falls back to the old bitmap default.fnt with linear
		 * filtering when the TTF is missing (stale template assets). GL thread only; never dispose it directly.
		 */
		public static synchronized BitmapFont defaultFont() {
			Object g = Gdx.graphics;
			if (defaultFont != null && defaultFontOwner != g) disposeDefaultFontLocked();
			if (defaultFont == null) {
				BitmapFont built = null;
				try {
					FileHandle ttf = Gdx.files.internal("files/DroidSans.ttf");
					if (ttf.exists() && !ttf.isDirectory()) {
						FreeTypeFontGenerator generator = new FreeTypeFontGenerator(ttf);
						try {
							FreeTypeFontGenerator.FreeTypeFontParameter parameter = new FreeTypeFontGenerator.FreeTypeFontParameter();
							parameter.size = DEFAULT_FONT_SIZE;
							parameter.characters = defaultFontChars();
							parameter.genMipMaps = true;
							parameter.minFilter = Texture.TextureFilter.MipMapLinearLinear;
							parameter.magFilter = Texture.TextureFilter.Linear;
							parameter.hinting = FreeTypeFontGenerator.Hinting.Slight;
							built = generator.generateFont(parameter);
						} finally {
							generator.dispose();
						}
					}
				} catch (Throwable ignored) {
					if (built != null) {
						try { built.dispose(); } catch (Throwable ignored2) {}
					}
					built = null;
				}
				if (built == null) {
					try {
						built = new BitmapFont(Gdx.files.internal("files/default.fnt"));
						for (TextureRegion region : built.getRegions()) region.getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
					} catch (Throwable ignored) {
						built = null;
					}
				}
				defaultFont = built;
				defaultFontOwner = g;
			}
			return defaultFont;
		}

		/** True when {@code font} is the shared default font returned by {@link #defaultFont()}. */
		public static synchronized boolean isDefaultFont(BitmapFont font) {
			return font != null && font == defaultFont;
		}

		/** Line height of {@code font} at scale 1, regardless of the scale currently applied to its data. */
		public static float naturalLineHeight(BitmapFont font) {
			if (font == null) return 0f;
			BitmapFont.BitmapFontData d = font.getData();
			if (d == null) return 0f;
			float sy = d.scaleY != 0f ? d.scaleY : font.getScaleY();
			return sy != 0f ? d.lineHeight / sy : d.lineHeight;
		}

		/**
		 * Maps the old Font Scale (20 px line height on default.fnt) to the shared high-res default font, so existing text
		 * keeps its visual size. Custom .lmf fonts are returned unchanged.
		 */
		public static float legacyFontScale(BitmapFont font, float scale) {
			if (font == null || !isDefaultFont(font)) return scale;
			float lh = naturalLineHeight(font);
			return lh > 0.0001f ? scale * LEGACY_LINE_HEIGHT / lh : scale;
		}

		private static void disposeDefaultFontLocked() {
			if (defaultFont != null) {
				try { defaultFont.dispose(); } catch (Throwable ignored) {}
				defaultFont = null;
			}
			defaultFontOwner = null;
		}

		/** Disposes the shared default font (GL context change / view cleanup). */
		public static synchronized void disposeDefaultFont() {
			disposeDefaultFontLocked();
		}

		/** Disposes the shared default font only if it belongs to a previous graphics context. */
		public static synchronized void disposeDefaultFontIfStale() {
			if (defaultFont != null && defaultFontOwner != Gdx.graphics) disposeDefaultFontLocked();
		}

		public static Drawable getDrawable(FileHandle fileHandle){
			// name.9.png (Android 9-patch): stretches to the size of the element it is set on
			if(NinePatchLoader.is9(fileHandle) && fileHandle.exists()){
				try {
					return NinePatchLoader.drawable(fileHandle);
				} catch(Throwable ignored){}
			}
			if(!fileHandle.exists() && !AtlasIndex.isEmpty()){
				// merged into a tileset page at export
				Drawable merged = AtlasIndex.drawable(fileHandle.path());
				if(merged != null) return merged;
			}
			com.badlogic.gdx.graphics.Texture texture = com.lumina.engine.runtime.d3.TgaReader.texture(fileHandle);
			if (texture == null) texture = com.lumina.engine.runtime.d3.DdsReader.texture(fileHandle);
			if (texture == null) texture = com.lumina.engine.runtime.d3.PsdReader.texture(fileHandle);
			return new TextureRegionDrawable(new TextureRegion(texture != null ? texture : new Texture(fileHandle)));
		}
		
		public static Drawable getDrawable(Texture texture){
			return new TextureRegionDrawable(new TextureRegion(texture));
		}
		
		public static FileHandle absolute(String file){
			FileHandle fileHandle = Gdx.files.absolute(file);
			return (fileHandle.exists()?fileHandle:Gdx.files.internal("images/logo.png"));
		}
		
		public static FileHandle internal(String file){
			return Gdx.files.internal(file);
		}
		
		public static double getDouble(String s) throws Exception {
			String str = replaceNonstandardDigits(s);
			try {
			return Double.parseDouble(str);
			} catch(Exception ex){
				String err1=getStackTraceString(ex);
				try {
				NumberFormat nf = NumberFormat.getInstance(Locale.ENGLISH);
				return nf.parse(str).doubleValue();
				} catch(ParseException e){
					throw new Exception(err1+"\n"+getStackTraceString(e));
					//return 0;
				}
			}
		}
		
		public static float getFloat(String s) throws Exception {
			String str = replaceNonstandardDigits(s);
			try {
				return Float.parseFloat(str);
				} catch(Exception ex){
					String err1=getStackTraceString(ex);
					try {
					NumberFormat nf = NumberFormat.getInstance(Locale.ENGLISH);
					return nf.parse(str).floatValue();
					} catch(ParseException e){
						throw new Exception(err1+"\n"+getStackTraceString(e));
					}
			}
		}
		
		public static int getInt(String s) throws Exception {
			String str = replaceNonstandardDigits(s);
			try {
				return Integer.parseInt(str);
				} catch(Exception ex){
					String err1=getStackTraceString(ex);
					try {
					NumberFormat nf = NumberFormat.getInstance(Locale.ENGLISH);
					return nf.parse(str).intValue();
					} catch (ParseException e){
						throw new Exception(err1+"\n"+getStackTraceString(e));
					}
			}
		}
		
		public static String replaceNonstandardDigits(String input) {
			if (input == null || input.isEmpty()) {
				//Log(error_tag,"empty string");
				return "0";
			}
			
			StringBuilder builder = new StringBuilder();
			for (int i = 0; i < input.length(); i++) {
				char ch = input.charAt(i);
				if (isNonstandardDigit(ch)) {
					int numericValue = Character.getNumericValue(ch);
					if (numericValue >= 0) {
						builder.append(numericValue);
					}
					} else {
					builder.append(ch);
				}
			}
			return builder.toString().replace(",",".").replace("٫",".");
		}
		
		private static boolean isNonstandardDigit(char ch) {
			return Character.isDigit(ch) && !(ch >= '0' && ch <= '9');
		}
		
		public static FileHandle external(String file){
			FileHandle fileHandle = Gdx.files.external(file);
			return fileHandle.exists()?fileHandle:Gdx.files.internal("images/logo.png");
		}
		
		public static void Log(String str){
			Gdx.app.log("message",str);
		}
		
		public static void extractAssetFile(String file,String to) throws Exception {
			FileHandle fileHandle = Gdx.files.absolute(file);
			if(!fileHandle.exists()) fileHandle.writeString("",false);
			int count;
			java.io.InputStream input= fileHandle.read();
			java.io.OutputStream output = new  java.io.FileOutputStream(to);
			byte data[] = new byte[1024];
			while ((count = input.read(data))>0) {
				output.write(data, 0, count);
			}
			output.flush();
			output.close();
			input.close();
		}
		
		public static boolean isExists(String file){
			return new java.io.File(file).exists();
		}
		
		public static void Log(String error,String string){
		/*
			Gdx.app.log(error,string);
			int n=1;
			while(Gdx.files.external("Logs"+n+".txt").exists()) n++;
			Gdx.files.external("Logs"+n+".txt").writeString(error+"\n"+string,false);
			*/
			//com.lumina.engine.Utils.log(error+"\n"+string,NebulonApp.getContext());
		}
		
		public static String getStackTraceString(Throwable throwable){
			String full=throwable.toString()+"\n";
			String space="_".repeat(12);
			for(StackTraceElement element:throwable.getStackTrace()){
				full+="class name : "+element.getClassName()+"\n file : "+element.getFileName()+
				"\n line number : "+element.getLineNumber()+"\n method : "+element.getMethodName()+"\n"+space+"\n";
			}
			return full;
		}
		
		public static String readFile(String path) {
		if(!isExists(path)) return "";
		
		StringBuilder sb = new StringBuilder();
		FileReader fr = null;
		try {
			fr = new FileReader(new java.io.File(path));
			
			char[] buff = new char[1024];
			int length = 0;
			
			while ((length = fr.read(buff)) > 0) {
				sb.append(new String(buff, 0, length));
			}
			} catch (java.io.IOException e) {
			e.printStackTrace();
			} finally {
			if (fr != null) {
				try {
					fr.close();
					} catch (Exception e) {
					e.printStackTrace();
				}
			}
		}
		
		return sb.toString();
	}
	
	public static BitmapFont generateFontFrom(FileHandle jsonFileHandle){
		try {
			if (jsonFileHandle == null) return defaultFont();
			boolean available = jsonFileHandle.exists() && !jsonFileHandle.isDirectory();
			return generateFontFrom(available ? jsonFileHandle.parent() : null, available ? jsonFileHandle.readString() : "");
		} catch (Throwable t) {
			return defaultFont();
		}
	}
	
	public static BitmapFont generateFontFrom(FileHandle dir,String json){
		//Gdx.files.external("logs/font.txt").writeString("start : "+dir+",json : \n"+json+"\n\n",false);
		FreeTypeFontGenerator generator = null;
		try {
			PropertySet<String,Object> propertySet = json != null && !json.isEmpty() ? PropertySet.getFrom(json) : null;
			if (dir == null || propertySet == null) return defaultFont();
			String fontPath = propertySet.getString("font");
			if (fontPath == null || fontPath.isEmpty()) return defaultFont();
			FileHandle fontHandle = dir.child(fontPath);
			if (fontHandle == null || fontHandle.isDirectory() || !fontHandle.exists()){
				//Gdx.files.external("logs/font.txt").writeString("not procced : "+fontHandle.path()+"\n",true);
				return defaultFont();
			}
			boolean isRtl = "true".equals(propertySet.getString("rtl"));
			generator = isRtl ? new RtlFreeTypeFontGenerator(fontHandle) : new FreeTypeFontGenerator(fontHandle);
			FreeTypeFontGenerator.FreeTypeFontParameter parameter = isRtl ? new RtlFreeTypeFontGenerator.FreeTypeFontParameter() : new FreeTypeFontGenerator.FreeTypeFontParameter();
			// smooth by default: fonts saved without explicit filter fields must not look pixelated
			parameter.minFilter = Texture.TextureFilter.Linear;
			parameter.magFilter = Texture.TextureFilter.Linear;
			if(isRtl)
			    parameter.characters += RtlController.getInstance().getAllRtlChars();
			for(Field field:parameter.getClass().getFields()){
				if(propertySet.containsKey(field.getName()))
					try {
						String type = field.getType().getName().toLowerCase();
						if(type.contains("float")){
							field.set(parameter,propertySet.getFloat(field.getName()));
						} else if(type.equals("int") || type.contains("integer")){
							field.set(parameter,propertySet.getInt(field.getName()));
						} else if(field.get(parameter).getClass().isEnum()){
							Field enm = field.get(parameter).getClass().getField(propertySet.getString(field.getName()));
							field.set(parameter,enm.get(null));
						} else if(type.contains("color")){
							field.set(parameter,propertySet.getColor(field.getName()));
						} else if(type.equals("boolean")){
							// was field.getBoolean(<the field name>), which always threw (caught below): boolean options of a font (mono, kerning...) were never applied
							field.setBoolean(parameter,"true".equalsIgnoreCase(propertySet.getString(field.getName())));
						}
						//Gdx.files.external("logs/font.txt").writeString("set field: "+field.getName()+", value : "+propertySet.get(field.getName())+"\n",true);
					} catch(Exception ex){
						//Gdx.files.external("logs/font.txt").writeString("error on field: "+field.getName()+", value : "+propertySet.get(field.getName())+"\n",true);
					}
			}
			if(parameter.minFilter.isMipMap()) parameter.genMipMaps = true;
			if(parameter.magFilter.isMipMap()) parameter.magFilter = Texture.TextureFilter.Linear;
			BitmapFont font = isRtl ? ((RtlFreeTypeFontGenerator)generator).generateRtlFont(parameter): generator.generateFont(parameter);
			return font;
		} catch (Throwable t) {
			return defaultFont();
		} finally {
			if (generator != null) try { generator.dispose(); } catch (Throwable ignored) {}
		}
	}
}