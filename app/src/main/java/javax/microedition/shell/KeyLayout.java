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

import android.util.Log;
import android.util.SparseIntArray;
import android.view.KeyEvent;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.keyboard.KeyMapper;

/**
 * 游典: which phone key each of a handheld's buttons presses. The built-in layout, over it the member's for
 * every Java game (a file), over it the game's own (its profile) — each holding only what was changed.
 */
public final class KeyLayout {
	private static final String TAG = "YoudianJ2me";

	/** The value of {@link #DPAD}: the arrows, or the number keys 2 4 6 8. */
	public static final int ARROWS = 1, NUMBERS = 2;
	/** A button that presses nothing. */
	public static final int NONE = 0;
	public static final String DPAD = "dpad";

	/** A handheld's buttons, by the name kept in the files, with the name shown. */
	public static final String[][] BUTTONS = {
			{DPAD, "方向键 · 左摇杆"}, {"a", "A"}, {"b", "B"}, {"x", "X"}, {"y", "Y"}, {"l1", "L1"}, {"r1", "R1"},
			{"l2", "L2"}, {"r2", "R2"}, {"select", "Select"}, {"start", "Start"}, {"l3", "按下左摇杆"},
			{"r3", "按下右摇杆"}, {"rup", "右摇杆 上"}, {"rdown", "右摇杆 下"}, {"rleft", "右摇杆 左"}, {"rright", "右摇杆 右"}};

	/** The phone's keys a button can press, as the menu lists them. */
	public static final int[] PHONE_KEYS = {
			Canvas.KEY_FIRE, Canvas.KEY_SOFT_LEFT, Canvas.KEY_SOFT_RIGHT,
			Canvas.KEY_NUM1, Canvas.KEY_NUM2, Canvas.KEY_NUM3, Canvas.KEY_NUM4, Canvas.KEY_NUM5, Canvas.KEY_NUM6,
			Canvas.KEY_NUM7, Canvas.KEY_NUM8, Canvas.KEY_NUM9, Canvas.KEY_STAR, Canvas.KEY_NUM0, Canvas.KEY_POUND,
			Canvas.KEY_UP, Canvas.KEY_DOWN, Canvas.KEY_LEFT, Canvas.KEY_RIGHT,
			Canvas.KEY_CLEAR, Canvas.KEY_SEND, Canvas.KEY_END, NONE};

	private KeyLayout() {
	}

	/** Every phone key a Java game may ask for can be pressed: 0–9, * and #, 确定, both soft keys, the arrows. */
	public static Map<String, Integer> builtIn() {
		Map<String, Integer> m = new LinkedHashMap<>();
		m.put(DPAD, ARROWS);
		m.put("a", Canvas.KEY_FIRE);
		m.put("b", Canvas.KEY_SOFT_RIGHT);
		m.put("x", Canvas.KEY_NUM1);
		m.put("y", Canvas.KEY_NUM3);
		m.put("l1", Canvas.KEY_NUM7);
		m.put("r1", Canvas.KEY_NUM9);
		m.put("l2", Canvas.KEY_STAR);
		m.put("r2", Canvas.KEY_POUND);
		m.put("select", Canvas.KEY_NUM0);
		m.put("start", Canvas.KEY_SOFT_LEFT);
		m.put("l3", NONE);
		m.put("r3", Canvas.KEY_NUM5);
		m.put("rup", Canvas.KEY_NUM2);
		m.put("rdown", Canvas.KEY_NUM8);
		m.put("rleft", Canvas.KEY_NUM4);
		m.put("rright", Canvas.KEY_NUM6);
		return m;
	}

	/** What each button presses in a game whose own changes are [own], the member's for every game in [all]. */
	public static Map<String, Integer> effective(File all, Map<String, Integer> own) {
		Map<String, Integer> m = builtIn();
		over(m, load(all));
		over(m, own);
		return m;
	}

	private static void over(Map<String, Integer> m, Map<String, Integer> changes) {
		if (changes == null) return;
		for (Map.Entry<String, Integer> e : changes.entrySet()) {
			if (m.containsKey(e.getKey()) && e.getValue() != null) m.put(e.getKey(), e.getValue());
		}
	}

	/**
	 * [m] as the runtime's table of Android key codes. [turn]: the picture turned (旋转画面) — the phone was held
	 * on its side for such a game, so up on the pad is the key that was on top then.
	 */
	public static SparseIntArray table(Map<String, Integer> m, int turn) {
		SparseIntArray t = new SparseIntArray();
		if (turn != 0) {
			m = new HashMap<>(m);
			m.put("rup", turned(m.get("rup"), turn));
			m.put("rdown", turned(m.get("rdown"), turn));
			m.put("rleft", turned(m.get("rleft"), turn));
			m.put("rright", turned(m.get("rright"), turn));
		}
		boolean numbers = m.get(DPAD) == NUMBERS;
		t.put(KeyEvent.KEYCODE_DPAD_UP, turned(numbers ? Canvas.KEY_NUM2 : Canvas.KEY_UP, turn));
		t.put(KeyEvent.KEYCODE_DPAD_DOWN, turned(numbers ? Canvas.KEY_NUM8 : Canvas.KEY_DOWN, turn));
		t.put(KeyEvent.KEYCODE_DPAD_LEFT, turned(numbers ? Canvas.KEY_NUM4 : Canvas.KEY_LEFT, turn));
		t.put(KeyEvent.KEYCODE_DPAD_RIGHT, turned(numbers ? Canvas.KEY_NUM6 : Canvas.KEY_RIGHT, turn));
		put(t, m, "a", KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER);
		// Some gamepads' B is BACK: never J2ME Loader's options menu.
		put(t, m, "b", KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK);
		put(t, m, "x", KeyEvent.KEYCODE_BUTTON_X);
		put(t, m, "y", KeyEvent.KEYCODE_BUTTON_Y);
		put(t, m, "l1", KeyEvent.KEYCODE_BUTTON_L1);
		put(t, m, "r1", KeyEvent.KEYCODE_BUTTON_R1);
		put(t, m, "l2", KeyEvent.KEYCODE_BUTTON_L2, KeyMapper.AXIS_LEFT_TRIGGER);
		put(t, m, "r2", KeyEvent.KEYCODE_BUTTON_R2, KeyMapper.AXIS_RIGHT_TRIGGER);
		put(t, m, "select", KeyEvent.KEYCODE_BUTTON_SELECT);
		put(t, m, "start", KeyEvent.KEYCODE_BUTTON_START);
		put(t, m, "l3", KeyEvent.KEYCODE_BUTTON_THUMBL);
		put(t, m, "r3", KeyEvent.KEYCODE_BUTTON_THUMBR);
		put(t, m, "rup", KeyMapper.AXIS_RIGHT_STICK_UP);
		put(t, m, "rdown", KeyMapper.AXIS_RIGHT_STICK_DOWN);
		put(t, m, "rleft", KeyMapper.AXIS_RIGHT_STICK_LEFT);
		put(t, m, "rright", KeyMapper.AXIS_RIGHT_STICK_RIGHT);
		return t;
	}

	/**
	 * In 游典's player: its buttons by their libretro number (0 B … 15 R3), then the right stick's eight ways as
	 * the phone's keypad lies — up-left 1, up 2 … down-right 9 (pressed in, 5) — so it needs no learning.
	 * The face buttons are the phone's keys that do things (确定, the soft keys, 清除), the numbers the stick's and the
	 * shoulders' (the owner's own layout, 12-13: 1 and 3 on X and Y were what had to be remembered). Which
	 * of the handheld's buttons is which of these is the player's own 按键映射.
	 */
	private static final int[] PLAYER = {Canvas.KEY_SOFT_RIGHT, Canvas.KEY_SOFT_LEFT, Canvas.KEY_NUM0, Canvas.KEY_SOFT_LEFT,
			Canvas.KEY_UP, Canvas.KEY_DOWN, Canvas.KEY_LEFT, Canvas.KEY_RIGHT, Canvas.KEY_FIRE, Canvas.KEY_CLEAR,
			Canvas.KEY_NUM1, Canvas.KEY_NUM3, Canvas.KEY_STAR, Canvas.KEY_POUND, Canvas.KEY_CLEAR, Canvas.KEY_NUM5,
			Canvas.KEY_NUM1, Canvas.KEY_NUM2, Canvas.KEY_NUM3, Canvas.KEY_NUM4, Canvas.KEY_NUM6, Canvas.KEY_NUM7,
			Canvas.KEY_NUM8, Canvas.KEY_NUM9};

	/** The phone key each presses: the D-pad the arrows or ([numbers]) 2 4 6 8, turned with the picture ([turn]). */
	public static int[] forPlayer(boolean numbers, int turn) {
		int[] out = PLAYER.clone();
		int[] digits = {Canvas.KEY_NUM2, Canvas.KEY_NUM8, Canvas.KEY_NUM4, Canvas.KEY_NUM6};
		for (int i = 4; i < 8; i++) out[i] = turned(numbers ? digits[i - 4] : out[i], turn);
		return out;
	}

	/** The direction key that lies where [key] was once the phone is on its side ([turn] as Canvas.youdianTurn). */
	static int turned(int key, int turn) {
		if (turn == 0) return key;
		int[][] rounds = {{Canvas.KEY_UP, Canvas.KEY_RIGHT, Canvas.KEY_DOWN, Canvas.KEY_LEFT},
				{Canvas.KEY_NUM2, Canvas.KEY_NUM6, Canvas.KEY_NUM8, Canvas.KEY_NUM4}};
		for (int[] r : rounds) for (int i = 0; i < 4; i++) if (r[i] == key) return r[(i + (turn == 1 ? 1 : 3)) % 4];
		return key;
	}

	private static void put(SparseIntArray t, Map<String, Integer> m, String button, int... codes) {
		for (int c : codes) t.put(c, m.get(button));
	}

	public static String phoneName(int key) {
		switch (key) {
			case NONE: return "不用";
			case Canvas.KEY_FIRE: return "确定";
			case Canvas.KEY_SOFT_LEFT: return "左软键";
			case Canvas.KEY_SOFT_RIGHT: return "右软键";
			case Canvas.KEY_UP: return "上";
			case Canvas.KEY_DOWN: return "下";
			case Canvas.KEY_LEFT: return "左";
			case Canvas.KEY_RIGHT: return "右";
			case Canvas.KEY_CLEAR: return "清除";
			case Canvas.KEY_SEND: return "接听";
			case Canvas.KEY_END: return "挂机";
			default: return String.valueOf((char) key);
		}
	}

	public static String valueName(String button, int value) {
		if (DPAD.equals(button)) return value == NUMBERS ? "2 4 6 8" : "上下左右";
		return phoneName(value);
	}

	/** One line of what the buttons press, for a game's first run. */
	public static String hint(Map<String, Integer> m) {
		StringBuilder s = new StringBuilder();
		for (String[] b : BUTTONS) {
			String id = b[0];
			int v = m.get(id);
			if (DPAD.equals(id) || v == NONE || id.startsWith("rup") || id.startsWith("rdown") || id.startsWith("rleft")
					|| id.startsWith("rright")) continue;
			if (s.length() > 0) s.append("　");
			s.append(id.equals("r3") ? "R3" : id.equals("l3") ? "L3" : b[1]).append(' ').append(phoneName(v));
		}
		s.append("\n右摇杆 ").append(phoneName(m.get("rup"))).append(' ').append(phoneName(m.get("rleft"))).append(' ')
				.append(phoneName(m.get("rright"))).append(' ').append(phoneName(m.get("rdown")))
				.append("　　菜单、改按键：Select + Start");
		return s.toString();
	}

	public static Map<String, Integer> load(File f) {
		if (f == null || !f.isFile()) return null;
		try (InputStream in = new FileInputStream(f)) {
			return new Gson().fromJson(new String(read(in), "UTF-8"), new TypeToken<HashMap<String, Integer>>() {
			}.getType());
		} catch (Throwable e) {
			Log.w(TAG, "keys " + f + ": " + e);
			return null;
		}
	}

	public static boolean save(File f, Map<String, Integer> m) {
		try (FileOutputStream out = new FileOutputStream(f)) {
			out.write(new Gson().toJson(m).getBytes("UTF-8"));
			return true;
		} catch (Throwable e) {
			Log.w(TAG, "keys " + f + ": " + e);
			return false;
		}
	}

	private static byte[] read(InputStream in) throws java.io.IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buf = new byte[16384];
		for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
		return out.toByteArray();
	}

	/**
	 * Games that draw upright on a [wide] canvas but take the arrows of a phone held on its side: the way to turn
	 * them (as Canvas.youdianTurn), 0 none known. The picture can't tell, so they're listed by their manifest's
	 * vendor and name; any other is the member's 方向键转向.
	 */
	public static int arrowsFound(File jar, boolean wide) throws java.io.IOException {
		if (!wide) return 0;
		try (java.util.jar.JarFile z = new java.util.jar.JarFile(jar, false)) {
			java.util.jar.Manifest m = z.getManifest();
			if (m == null) return 0;
			String who = m.getMainAttributes().getValue("MIDlet-Vendor") + "/" + m.getMainAttributes().getValue("MIDlet-Name");
			return who.equals("MIG/西游记") ? 1 : 0; // 西游记白金珍藏版 横屏: 下 walked right (the owner, 12-16)
		}
	}

	/**
	 * Whether [jar] takes the soft keys as Motorola's codes (-21 / -22) and not as Nokia's (-6 / -7), which
	 * the runtime sends: 命令与征服4 has Nokia's arrows with Motorola's soft keys, and stood at its first
	 * question. Told by the numbers the game compares with: both of the first in the classes that take
	 * keys, neither of the second anywhere, and no key is made positive first (Math.abs: 6 / 7 would be the soft keys).
	 */
	public static boolean motorolaSoftKeys(File jar) {
		Set<Integer> inKeys = new HashSet<>(), all = new HashSet<>();
		boolean[] abs = {false};
		try (ZipFile z = new ZipFile(jar)) {
			for (ZipEntry e : Collections.list(z.entries())) {
				if (!e.getName().endsWith(".class")) continue;
				byte[] b;
				try (InputStream in = z.getInputStream(e)) {
					b = read(in);
				}
				Set<Integer> ints = new HashSet<>();
				boolean[] keys = {false};
				try {
					new ClassReader(b).accept(new Constants(ints, keys, abs), ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
				} catch (Throwable bad) {
					continue; // a class made unreadable on purpose
				}
				all.addAll(ints);
				if (keys[0]) inKeys.addAll(ints);
			}
		} catch (Throwable e) {
			Log.w(TAG, "soft keys of " + jar + ": " + e);
			return false;
		}
		return inKeys.contains(-21) && inKeys.contains(-22) && !all.contains(-6) && !all.contains(-7) && !abs[0];
	}

	private static final class Constants extends ClassVisitor {
		private final Set<Integer> ints;
		private final boolean[] keys, abs;

		Constants(Set<Integer> ints, boolean[] keys, boolean[] abs) {
			super(Opcodes.ASM9);
			this.ints = ints;
			this.keys = keys;
			this.abs = abs;
		}

		@Override
		public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
			final boolean pressed = name.equals("keyPressed") && desc.equals("(I)V");
			if (pressed) keys[0] = true;
			return new MethodVisitor(Opcodes.ASM9) {
				private int last; // a number just pushed, for a comparison right after it

				@Override
				public void visitIntInsn(int opcode, int operand) {
					last = opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH ? operand : 0;
				}

				@Override
				public void visitJumpInsn(int opcode, Label label) {
					if (last != 0 && (opcode == Opcodes.IF_ICMPEQ || opcode == Opcodes.IF_ICMPNE)) ints.add(last);
					last = 0;
				}

				@Override
				public void visitInsn(int opcode) {
					last = 0;
				}

				@Override
				public void visitVarInsn(int opcode, int index) {
					last = 0;
				}

				@Override
				public void visitFieldInsn(int opcode, String owner, String field, String d) {
					last = 0;
				}

				@Override
				public void visitLookupSwitchInsn(Label dflt, int[] cases, Label[] labels) {
					for (int c : cases) ints.add(c);
				}

				@Override
				public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
					for (int i = 0; i < labels.length; i++) if (labels[i] != dflt) ints.add(min + i);
				}

				@Override
				public void visitMethodInsn(int opcode, String owner, String method, String d, boolean itf) {
					last = 0;
					if (pressed && owner.equals("java/lang/Math") && method.equals("abs")) abs[0] = true;
				}
			};
		}
	}
}
