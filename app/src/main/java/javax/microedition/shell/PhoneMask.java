/*
 * Copyright 2026 游典 (youdian.games)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package javax.microedition.shell;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 游典's 手机壳 遮罩 for Java games: a mask pack (a folder with a mask.json, as the App's other masks)
 * of kind "phone":
 * <pre>
 * {"kind": "phone", "name": "银色直板机", "surface": "surface.jpg", "left": "left.png", "right": "right.png",
 *  "bezel": "#2a2c31", "rim": "#ebebf0"}
 * </pre>
 * "style": "pattern" for one that isn't a phone (a Java pattern; its menu name says 图案, not 手机壳).
 * The surface covers the screen; a bezel of "bezel" with a thin "rim" line hugs the game's picture; the
 * two key groups (pictures with their own clear edges) sit in the middle of the bands left and right of
 * it, each scaled whole to fit — so one pack fits every screen and every game size. The App's player
 * leaves kind "phone" alone.
 */
public final class PhoneMask {
	private static final String TAG = "YoudianJ2me";

	public final String dir;
	public final String name;
	/** "phone" (手机壳) or "pattern" (图案): how the menu names it. */
	public String style = "phone";
	public Bitmap surface, left, right;
	public int bezel = 0xFF2A2C31, rim = 0xFFEBEBF0;

	private PhoneMask(String dir, String name) {
		this.dir = dir;
		this.name = name;
	}

	/** The pack in [dir] when it is one of kind "phone" (its pictures not read yet: see {@link #load}). */
	public static PhoneMask read(File dir) {
		try {
			File json = new File(dir, "mask.json");
			if (!json.isFile()) return null;
			JSONObject o = new JSONObject(text(json));
			if (!"phone".equals(o.optString("kind"))) return null;
			JSONArray platforms = o.optJSONArray("platforms");
			if (platforms != null && platforms.length() > 0) {
				boolean java = false;
				for (int i = 0; i < platforms.length(); i++) java |= "J2ME".equalsIgnoreCase(platforms.optString(i));
				if (!java) return null;
			}
			PhoneMask m = new PhoneMask(dir.getPath(), o.optString("name", dir.getName()));
			m.style = "pattern".equals(o.optString("style")) ? "pattern" : "phone";
			return m;
		} catch (Throwable e) {
			Log.w(TAG, "mask " + dir + ": " + e);
			return null;
		}
	}

	/** Every "phone" pack in [dirs] (the store's folder, youdian/masks), by name. */
	public static List<PhoneMask> list(List<String> dirs) {
		List<PhoneMask> out = new ArrayList<>();
		if (dirs == null) return out;
		for (String d : dirs) {
			File[] files = new File(d).listFiles();
			if (files == null) continue;
			for (File f : files) {
				if (!f.isDirectory() || f.getName().endsWith(".part")) continue;
				PhoneMask m = read(f);
				if (m != null) out.add(m);
			}
		}
		out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		return out;
	}

	/** Its pictures and colours read; null when any picture is missing. */
	public static PhoneMask load(String dir) {
		if (dir == null || dir.isEmpty()) return null;
		PhoneMask m = read(new File(dir));
		if (m == null) return null;
		try {
			JSONObject o = new JSONObject(text(new File(dir, "mask.json")));
			m.surface = picture(dir, o.optString("surface"));
			m.left = picture(dir, o.optString("left"));
			m.right = picture(dir, o.optString("right"));
			m.bezel = colour(o.optString("bezel"), m.bezel);
			m.rim = colour(o.optString("rim"), m.rim);
			if (m.surface == null || m.left == null || m.right == null) {
				Log.w(TAG, "mask " + dir + ": a picture is missing");
				return null;
			}
			return m;
		} catch (Throwable e) {
			Log.w(TAG, "mask " + dir + ": " + e);
			return null;
		}
	}

	/** The menu's name: 手机壳 · … or 图案 · …. */
	public String label() {
		return ("pattern".equals(style) ? "图案 · " : "手机壳 · ") + name;
	}

	private static String text(File f) throws java.io.IOException {
		try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
			java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
			byte[] buf = new byte[8192];
			for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
			return out.toString("UTF-8");
		}
	}

	private static Bitmap picture(String dir, String name) {
		if (name == null || name.isEmpty() || name.contains("..")) return null;
		File f = new File(dir, name);
		if (!f.isFile()) return null;
		BitmapFactory.Options opt = new BitmapFactory.Options();
		opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
		return BitmapFactory.decodeFile(f.getPath(), opt);
	}

	private static int colour(String s, int fallback) {
		try {
			return s == null || s.isEmpty() ? fallback : Color.parseColor(s);
		} catch (Throwable e) {
			return fallback;
		}
	}
}
