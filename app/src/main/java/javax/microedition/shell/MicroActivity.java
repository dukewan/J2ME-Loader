/*
 * Copyright 2015-2016 Nickolay Savchenko
 * Copyright 2017-2020 Nikita Shakarun
 * Copyright 2026 游典 (youdian.games): rewritten as the runtime's side of 游典's own player.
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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseIntArray;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.ViewHandler;
import javax.microedition.lcdui.event.SimpleEvent;
import javax.microedition.lcdui.keyboard.KeyMapper;
import javax.microedition.lcdui.overlay.OverlayView;
import javax.microedition.location.LocationProviderImpl;
import javax.microedition.util.ContextHolder;

import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.ProfileModel;
import ru.playsoftware.j2meloader.config.ProfilesManager;
import ru.woesss.j2me.installer.YoudianInstaller;

/**
 * 游典: J2ME Loader's game screen without J2ME Loader's activity, layouts or menus. 游典's host
 * activity (in the App, its own :j2me process) makes one, hands it every lifecycle call and key, and
 * this builds the screen in code (the runtime carries no Android resources), installs the game from
 * its .jar the first time, and runs it.
 *
 * Every Context-taking J2ME Loader class gets this (a wrapper of the host activity, so dialogs and
 * views work as on the activity itself).
 */
public class MicroActivity extends ContextThemeWrapper {
	private static final String TAG = "YoudianJ2me";

	/** The screen J2ME Loader's activity_micro.xml had, built in code. */
	public static final class Binding {
		public FrameLayout midletFrame;
		public FrameLayout displayableContainer;
		public OverlayView overlayView;
		public TextView titleView;
		public TextView statusView;
	}

	/** Screen sizes offered in the pause dialog (per game, kept in its config). */
	private static final int[][] SIZES = {
			{240, 320}, {320, 240}, {176, 208}, {176, 220}, {128, 160}, {128, 128},
			{208, 208}, {240, 400}, {360, 640}, {640, 360}, {480, 800}, {800, 480}};

	/** Phones' screens (and their games' usual drawing areas) a first run may switch to. */
	private static final int[][] PHONE_SIZES = {
			{96, 65}, {101, 80}, {128, 128}, {128, 149}, {128, 160}, {130, 130}, {132, 176}, {176, 144},
			{176, 182}, {176, 204}, {176, 208}, {176, 220}, {208, 208}, {220, 176}, {208, 176}, {240, 240},
			{240, 260}, {240, 266}, {240, 297}, {240, 298}, {240, 320}, {240, 400}, {240, 432}, {320, 240},
			{320, 320}, {320, 480}, {352, 416}, {360, 640}, {400, 240}, {480, 320}, {480, 640}, {480, 800},
			{640, 360}, {640, 480}, {800, 480}};

	/** 画面 and 两边, as the pause dialog names them. */
	private static final String[] LOOKS = {"高清（边缘平滑）", "像素（清晰锐利）", "整数倍（像素绝对整齐，四周留边）"};
	private static final String[] BACKDROPS = {"模糊的游戏画面", "黑色"};

	public final Binding binding = new Binding();
	private final Activity host;
	private final Handler ui = new Handler(Looper.getMainLooper());
	private Displayable current;
	private boolean visible;
	private boolean pauseSuppressed;
	private boolean pauseDisabled;
	private MicroLoader microLoader;
	private String appName;
	private String appPath;
	private File rom;
	private String key;
	/** Where 手机壳 mask packs are: the store's folder and youdian/masks. */
	private java.util.ArrayList<String> maskDirs;
	private InputMethodManager inputMethodManager;
	private boolean started;
	private AlertDialog pauseDialog;
	/** Held: Select and Start together open the pause dialog. */
	private boolean selectDown, startDown;
	/** The left stick's last direction, sent as the D-pad. */
	private int stickMask;

	public MicroActivity(Activity host) {
		super(host, android.R.style.Theme_DeviceDefault_NoActionBar);
		this.host = host;
	}

	public Activity getHost() {
		return host;
	}

	// ---- Called by 游典's host activity -------------------------------------------------------

	/**
	 * Starts the game. extras: "rom" (the .jar / .jad), "title", "key" (the folder name for this game),
	 * "work" (converted games and configs), "saves" (the games' RMS folders).
	 */
	public void create(Bundle extras) {
		ContextHolder.setAppContext(host);
		ContextHolder.setCurrentActivity(this);
		rom = new File(extras.getString("rom"));
		key = extras.getString("key");
		maskDirs = extras.getStringArrayList("maskDirs");
		appName = extras.getString("title", rom.getName());
		Config.init(extras.getString("work"), extras.getString("saves"));
		appPath = Config.getAppDir() + key;

		host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		buildViews();
		host.setContentView(binding.midletFrame);
		hideSystemUI();
		ContextHolder.setVibration(true);
		inputMethodManager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);

		if (YoudianInstaller.isInstalled(rom, key)) {
			start();
		} else {
			status("正在准备游戏…");
			new Thread(() -> {
				try {
					long t0 = System.currentTimeMillis();
					YoudianInstaller.install(rom, key, ContextHolder.getCacheDir());
					Log.i(TAG, "installed " + rom + " in " + (System.currentTimeMillis() - t0) + " ms");
					ui.post(this::start);
				} catch (Throwable e) {
					Log.e(TAG, "install failed: " + rom, e);
					ui.post(() -> showErrorDialog("这个 Java 游戏没能装上：" + e.getMessage()));
				}
			}, "J2meInstall").start();
		}
	}

	private void buildViews() {
		FrameLayout frame = new FrameLayout(this);
		frame.setBackgroundColor(Color.BLACK);
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		TextView title = new TextView(this);
		title.setTextColor(Color.WHITE);
		title.setBackgroundColor(0xFF262E37);
		title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
		int pad = dp(10);
		title.setPadding(pad * 2, pad, pad * 2, pad);
		title.setVisibility(View.GONE);
		column.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT));
		FrameLayout container = new FrameLayout(this);
		column.addView(container, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
		frame.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		OverlayView overlay = new OverlayView(this, null);
		frame.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		TextView status = new TextView(this);
		status.setTextColor(0xFFDDDDDD);
		status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
		status.setGravity(Gravity.CENTER);
		status.setVisibility(View.GONE);
		frame.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		binding.midletFrame = frame;
		binding.displayableContainer = container;
		binding.overlayView = overlay;
		binding.titleView = title;
		binding.statusView = status;
	}

	private void status(String text) {
		binding.statusView.setText(text);
		binding.statusView.setVisibility(text == null ? View.GONE : View.VISIBLE);
	}

	private int dp(float v) {
		return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
	}

	/** The game's config: J2ME Loader's defaults with 游典's keys, its size from the .jar's manifest. */
	private void ensureConfig() {
		File dir = new File(Config.getConfigsDir(), key);
		ProfileModel params = ProfilesManager.loadConfig(dir);
		boolean changed = false;
		if (params == null || params.isNew) {
			params = new ProfileModel(dir);
			params.showKeyboard = false;
			params.touchInput = true;
			params.screenBackgroundColor = 0x000000;
			params.screenFilter = false;
			params.screenScaleType = 1; // fit the screen, aspect kept
			params.screenScaleToFit = true;
			params.screenKeepAspectRatio = true;
			params.screenGravity = 2; // in the middle
			params.fpsLimit = 0;
			knownSize(params);
			changed = true;
		}
		if (params.keyMappings == null) {
			params.keyMappings = youdianKeys();
			changed = true;
		}
		if (changed) {
			//noinspection ResultOfMethodCallIgnored
			dir.mkdirs();
			ProfilesManager.saveConfig(params);
		}
	}

	/**
	 * The game's size when its manifest or its file name says it ("…176×208.jar"); else 240 × 320 (most
	 * games') and found out on its first run ({@link SizeProbe}).
	 */
	private void knownSize(ProfileModel params) {
		int[] size = sizeFromManifest();
		if (size == null) size = sizeFromName(rom.getName());
		if (size == null && rom.getParentFile() != null) size = sizeFromName(rom.getParentFile().getName());
		params.youdianSizeAuto = size == null;
		if (size == null) size = new int[]{240, 320};
		params.screenWidth = size[0];
		params.screenHeight = size[1];
	}

	private static final java.util.regex.Pattern NAME_SIZE =
			java.util.regex.Pattern.compile("(?<![0-9])([1-9][0-9]{1,2})\\s*[x×X*＊]\\s*([1-9][0-9]{1,2})(?![0-9])");

	static int[] sizeFromName(String name) {
		java.util.regex.Matcher m = NAME_SIZE.matcher(name);
		while (m.find()) {
			int w = Integer.parseInt(m.group(1)), h = Integer.parseInt(m.group(2));
			if (w >= 96 && h >= 64) return new int[]{w, h};
		}
		return null;
	}

	/** Nokia-MIDlet-Original-Display-Size and the like, when the .jar's manifest says it. */
	private int[] sizeFromManifest() {
		try {
			Map<String, String> attrs = YoudianInstaller.loadManifest(YoudianInstaller.jarOf(rom)).getAttrs();
			for (String k : new String[]{"Nokia-MIDlet-Original-Display-Size", "Nokia-MIDlet-Target-Display-Size",
					"MIDlet-Screen-Size", "SEMC-Screen-Size"}) {
				String v = attrs.get(k);
				if (v == null) continue;
				String[] wh = v.trim().split("[,xX* ]+");
				if (wh.length >= 2) {
					int w = Integer.parseInt(wh[0].trim()), h = Integer.parseInt(wh[1].trim());
					if (w >= 96 && h >= 64 && w <= 1280 && h <= 1280) return new int[]{w, h};
				}
			}
		} catch (Throwable ignored) {
		}
		return null;
	}

	/**
	 * A handheld's buttons as a phone's keys: the D-pad and left stick the arrows, A 确定 (fire), B and R1
	 * the right soft key, L1 and Start the left soft key, X / Y / Select the 1 / 3 / 0 keys, L2 / R2 * and #,
	 * the right stick 2 4 6 8.
	 */
	private static SparseIntArray youdianKeys() {
		SparseIntArray m = new SparseIntArray();
		m.put(KeyEvent.KEYCODE_BUTTON_A, Canvas.KEY_FIRE);
		m.put(KeyEvent.KEYCODE_DPAD_CENTER, Canvas.KEY_FIRE);
		m.put(KeyEvent.KEYCODE_ENTER, Canvas.KEY_FIRE);
		m.put(KeyEvent.KEYCODE_BUTTON_B, Canvas.KEY_SOFT_RIGHT);
		m.put(KeyEvent.KEYCODE_BUTTON_R1, Canvas.KEY_SOFT_RIGHT);
		m.put(KeyEvent.KEYCODE_BUTTON_L1, Canvas.KEY_SOFT_LEFT);
		m.put(KeyEvent.KEYCODE_BUTTON_START, Canvas.KEY_SOFT_LEFT);
		m.put(KeyEvent.KEYCODE_BUTTON_X, Canvas.KEY_NUM1);
		m.put(KeyEvent.KEYCODE_BUTTON_Y, Canvas.KEY_NUM3);
		m.put(KeyEvent.KEYCODE_BUTTON_SELECT, Canvas.KEY_NUM0);
		m.put(KeyEvent.KEYCODE_BUTTON_L2, Canvas.KEY_STAR);
		m.put(KeyEvent.KEYCODE_BUTTON_R2, Canvas.KEY_POUND);
		m.put(KeyMapper.AXIS_LEFT_TRIGGER, Canvas.KEY_STAR);
		m.put(KeyMapper.AXIS_RIGHT_TRIGGER, Canvas.KEY_POUND);
		m.put(KeyMapper.AXIS_RIGHT_STICK_UP, Canvas.KEY_NUM2);
		m.put(KeyMapper.AXIS_RIGHT_STICK_DOWN, Canvas.KEY_NUM8);
		m.put(KeyMapper.AXIS_RIGHT_STICK_LEFT, Canvas.KEY_NUM4);
		m.put(KeyMapper.AXIS_RIGHT_STICK_RIGHT, Canvas.KEY_NUM6);
		// A gamepad's BACK (B on some handhelds): the right soft key, never J2ME Loader's options menu.
		m.put(KeyEvent.KEYCODE_BACK, Canvas.KEY_SOFT_RIGHT);
		return m;
	}

	private void start() {
		status(null);
		try {
			ensureConfig();
			microLoader = new MicroLoader(this, appPath);
			if (!microLoader.init()) {
				showErrorDialog("这个 Java 游戏的设置读不出来");
				return;
			}
			microLoader.applyConfiguration();
			pauseDisabled = microLoader.isPauseDisabled();
			LinkedHashMap<String, String> midlets = microLoader.loadMIDletList();
			if (midlets.isEmpty()) throw new Exception("这个 .jar 里没有游戏（MIDlet）");
			String[] names = midlets.values().toArray(new String[0]);
			String[] classes = midlets.keySet().toArray(new String[0]);
			if (classes.length == 1) {
				launch(classes[0]);
			} else {
				new AlertDialog.Builder(this)
						.setTitle("选一个启动")
						.setItems(names, (d, n) -> launch(classes[n]))
						.setOnCancelListener(d -> exit())
						.show();
			}
		} catch (Throwable e) {
			Log.e(TAG, "start failed: " + rom, e);
			showErrorDialog("这个 Java 游戏没能打开：" + e);
		}
	}

	private void launch(String clazz) {
		ProfileModel p = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
		if (p != null && p.youdianSizeAuto) {
			SizeProbe.start();
			probeStart = SystemClock.uptimeMillis();
			ui.postDelayed(this::checkProbe, 1000);
		}
		MidletThread.create(microLoader, clazz);
		started = true;
		visible = true;
		MidletThread.resumeApp();
	}

	private long probeStart;

	/**
	 * A game's first run: once it has drawn enough, the size it draws at. Another than the canvas's: kept
	 * and the game opened again at it (a few seconds in, on its title screens); the same, or nothing
	 * told after 20 s: kept as it is.
	 */
	private void checkProbe() {
		if (!SizeProbe.isActive() || host.isFinishing()) return;
		long t = SystemClock.uptimeMillis() - probeStart;
		int total = SizeProbe.total();
		if (!(total >= 40 && t >= 4000) && t < 20000) {
			ui.postDelayed(this::checkProbe, 1000);
			return;
		}
		SizeProbe.stop();
		File dir = new File(Config.getConfigsDir(), key);
		ProfileModel p = ProfilesManager.loadConfig(dir);
		if (p == null) return;
		int[] d = SizeProbe.dominant();
		Log.i(TAG, "size probe: " + total + " draws, " + (d == null ? "no size" : d[0] + "x" + d[1])
				+ ", canvas " + p.screenWidth + "x" + p.screenHeight);
		p.youdianSizeAuto = false;
		boolean change = d != null && (d[0] != p.screenWidth || d[1] != p.screenHeight) && isPhoneSize(d);
		if (change) {
			p.screenWidth = d[0];
			p.screenHeight = d[1];
		}
		ProfilesManager.saveConfig(p);
		if (change) {
			status("按这个游戏原本的屏幕（" + d[0] + "×" + d[1] + "）重新打开…");
			binding.statusView.setBackgroundColor(Color.BLACK);
			restart();
		}
	}

	private static boolean isPhoneSize(int[] d) {
		for (int[] s : PHONE_SIZES) if (s[0] == d[0] && s[1] == d[1]) return true;
		return false;
	}

	public void onResume() {
		visible = true;
		hideSystemUI();
		if (!pauseSuppressed && started) {
			MidletThread.resumeApp();
		}
	}

	public void onPause() {
		hideSoftInput();
		if (!pauseSuppressed && !pauseDisabled && started) {
			visible = false;
			MidletThread.pauseApp();
		}
		saveResumePicture();
	}

	public void onDestroy() {
		// Stop the MIDlet thread explicitly (fixes stuck audio)
		if (started) MidletThread.destroyApp();
	}

	public void onWindowFocusChanged(boolean hasFocus) {
		if (hasFocus) hideSystemUI();
	}

	public void onActivityResult(int requestCode, int resultCode, Intent data) {
		ContextHolder.notifyOnActivityResult(requestCode, resultCode, data);
	}

	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		if (requestCode == 1) {
			synchronized (LocationProviderImpl.permissionLock) {
				LocationProviderImpl.permissionLock.notify();
			}
			LocationProviderImpl.permissionResult = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
		}
	}

	/** The host's back press (a gesture, the system's back): the pause dialog. */
	public void onBackPressed() {
		showPauseDialog();
	}

	/** Every key the host gets, before its views: true when handled here. */
	public boolean dispatchKeyEvent(KeyEvent event) {
		int code = event.getKeyCode();
		boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
		if (code == KeyEvent.KEYCODE_BUTTON_SELECT) selectDown = down;
		if (code == KeyEvent.KEYCODE_BUTTON_START) startDown = down;
		if (selectDown && startDown && down) {
			selectDown = startDown = false;
			releaseKeys();
			showPauseDialog();
			return true;
		}
		// A handheld's home / mode / menu key: the pause dialog.
		if (code == KeyEvent.KEYCODE_BUTTON_MODE || code == KeyEvent.KEYCODE_MENU) {
			if (!down && event.getRepeatCount() == 0) {
				releaseKeys();
				showPauseDialog();
			}
			return true;
		}
		// BACK from the system (a gesture, a back key that isn't a gamepad's): the pause dialog.
		if (code == KeyEvent.KEYCODE_BACK && !event.isFromSource(InputDevice.SOURCE_GAMEPAD)) {
			if (!down) showPauseDialog();
			return true;
		}
		// Forms and lists (Android's own views): the gamepad's A presses what has the focus.
		if (!(current instanceof Canvas) && code == KeyEvent.KEYCODE_BUTTON_A) {
			return dispatchAs(event, KeyEvent.KEYCODE_DPAD_CENTER);
		}
		return false;
	}

	private boolean dispatchAs(KeyEvent event, int code) {
		KeyEvent copy = new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(), code,
				event.getRepeatCount(), event.getMetaState(), event.getDeviceId(), event.getScanCode(),
				event.getFlags(), InputDevice.SOURCE_KEYBOARD);
		return host.getWindow().getDecorView().dispatchKeyEvent(copy);
	}

	/** The left stick and the hat as the D-pad (the right stick and triggers: J2ME Loader's, by the key map). */
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.getAction() != MotionEvent.ACTION_MOVE) return false;
		float x = event.getAxisValue(MotionEvent.AXIS_X), y = event.getAxisValue(MotionEvent.AXIS_Y);
		float hx = event.getAxisValue(MotionEvent.AXIS_HAT_X), hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
		int mask = 0;
		if (y < -0.5f || hy < -0.5f) mask |= 1;
		if (y > 0.5f || hy > 0.5f) mask |= 2;
		if (x < -0.5f || hx < -0.5f) mask |= 4;
		if (x > 0.5f || hx > 0.5f) mask |= 8;
		if (mask != stickMask) {
			int[] codes = {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT};
			for (int i = 0; i < 4; i++) {
				int bit = 1 << i;
				if ((mask & bit) != (stickMask & bit)) {
					int action = (mask & bit) != 0 ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP;
					long now = SystemClock.uptimeMillis();
					host.getWindow().getDecorView().dispatchKeyEvent(new KeyEvent(now, now, action, codes[i], 0, 0,
							event.getDeviceId(), 0, 0, InputDevice.SOURCE_DPAD));
				}
			}
			stickMask = mask;
		}
		// The right stick and the triggers go on to the game's view.
		return false;
	}

	/** Releases the phone keys a handheld's buttons hold (the pause dialog takes the focus). */
	private void releaseKeys() {
		if (current instanceof Canvas) {
			Canvas c = (Canvas) current;
			for (int k : new int[]{Canvas.KEY_UP, Canvas.KEY_DOWN, Canvas.KEY_LEFT, Canvas.KEY_RIGHT, Canvas.KEY_FIRE,
					Canvas.KEY_SOFT_LEFT, Canvas.KEY_SOFT_RIGHT, Canvas.KEY_NUM0, Canvas.KEY_NUM1, Canvas.KEY_NUM3}) {
				c.postKeyReleased(k);
			}
		}
	}

	// ---- 游典's pause dialog (the game menu proper comes later) --------------------------------

	private void showPauseDialog() {
		if (pauseDialog != null && pauseDialog.isShowing()) return;
		String size = "屏幕尺寸";
		try {
			ProfileModel p = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
			if (p != null) size = "屏幕尺寸（现在 " + p.screenWidth + "×" + p.screenHeight + "）";
		} catch (Throwable ignored) {
		}
		String[] items = {"继续游戏", size, "画面", "两边", "退出游戏"};
		pauseDialog = new AlertDialog.Builder(this)
				.setTitle(appName)
				.setItems(items, (d, which) -> {
					if (which == 1) showSizeDialog();
					else if (which == 2) showLookDialog(false);
					else if (which == 3) showLookDialog(true);
					else if (which == 4) exit();
				})
				.create();
		pauseDialog.show();
	}

	private void showSizeDialog() {
		String[] labels = new String[SIZES.length + 1];
		labels[0] = "自动（按游戏判断）";
		for (int i = 0; i < SIZES.length; i++) labels[i + 1] = SIZES[i][0] + " × " + SIZES[i][1];
		new AlertDialog.Builder(this)
				.setTitle("屏幕尺寸（这个游戏会记住）")
				.setItems(labels, (d, which) -> {
					File dir = new File(Config.getConfigsDir(), key);
					ProfileModel p = ProfilesManager.loadConfig(dir);
					if (p == null) return;
					if (which == 0) {
						knownSize(p);
					} else {
						p.screenWidth = SIZES[which - 1][0];
						p.screenHeight = SIZES[which - 1][1];
						p.youdianSizeAuto = false;
					}
					ProfilesManager.saveConfig(p);
					restart();
				})
				.show();
	}

	/**
	 * 画面 (how the game's pixels are drawn) or 两边 (what fills the sides: the blurred picture, black, or
	 * one of the 手机壳 masks installed): changed as it plays.
	 */
	private void showLookDialog(boolean sides) {
		File dir = new File(Config.getConfigsDir(), key);
		ProfileModel p = ProfilesManager.loadConfig(dir);
		if (p == null) return;
		if (sides) {
			showSidesDialog(p);
			return;
		}
		String[] labels = LOOKS;
		int now = p.youdianLook;
		new AlertDialog.Builder(this)
				.setTitle(sides ? "两边（这个游戏会记住）" : "画面（这个游戏会记住）")
				.setSingleChoiceItems(labels, Math.max(0, Math.min(labels.length - 1, now)), (d, which) -> {
					if (sides) p.youdianBackdrop = which;
					else p.youdianLook = which;
					ProfilesManager.saveConfig(p);
					Canvas.setYoudianLook(p.youdianLook, p.youdianBackdrop);
					if (current instanceof Canvas) ((Canvas) current).refreshLook();
					d.dismiss();
				})
				.show();
	}

	private void showSidesDialog(ProfileModel p) {
		java.util.List<PhoneMask> masks = PhoneMask.list(maskDirs);
		String[] labels = new String[BACKDROPS.length + masks.size()];
		System.arraycopy(BACKDROPS, 0, labels, 0, BACKDROPS.length);
		int now = Math.min(p.youdianBackdrop, BACKDROPS.length - 1);
		for (int i = 0; i < masks.size(); i++) {
			labels[BACKDROPS.length + i] = "手机壳 · " + masks.get(i).name;
			if (p.youdianBackdrop == 2 && masks.get(i).dir.equals(p.youdianMask)) now = BACKDROPS.length + i;
		}
		new AlertDialog.Builder(this)
				.setTitle("两边（这个游戏会记住）")
				.setSingleChoiceItems(labels, now, (d, which) -> {
					PhoneMask mask = null;
					if (which < BACKDROPS.length) {
						p.youdianBackdrop = which;
					} else {
						mask = PhoneMask.load(masks.get(which - BACKDROPS.length).dir);
						if (mask == null) {
							toast("这个手机壳读不出来");
							return;
						}
						p.youdianBackdrop = 2;
						p.youdianMask = mask.dir;
					}
					ProfilesManager.saveConfig(p);
					Canvas.setPhoneMask(mask);
					Canvas.setYoudianLook(p.youdianLook, p.youdianBackdrop);
					if (current instanceof Canvas) ((Canvas) current).refreshLook();
					d.dismiss();
				})
				.show();
	}

	/** The game opened again (a new size takes a new process: J2ME Loader's statics are set once). */
	private void restart() {
		// The host opens it again from 游典's own process once this one has gone.
		host.getIntent().putExtra("restart", true);
		exit();
	}

	private void exit() {
		saveResumePicture();
		// The host first (it asks for the relaunch of a restart): closing the game ends this process.
		host.finish();
		if (started) MidletThread.destroyApp();
	}

	/** The game's picture for 游典's 继续 card: <key>.png beside its RMS folder. */
	private void saveResumePicture() {
		if (!(current instanceof Canvas)) return;
		try {
			Bitmap b = ((Canvas) current).getScreenShot();
			File out = new File(Config.getDataDir(), key + ".png");
			try (FileOutputStream os = new FileOutputStream(out)) {
				b.compress(Bitmap.CompressFormat.PNG, 100, os);
			}
		} catch (Throwable e) {
			Log.w(TAG, "no resume picture: " + e);
		}
	}

	// ---- What J2ME Loader's runtime asks of its activity ----------------------------------------

	void showErrorDialog(String message) {
		status(null);
		new AlertDialog.Builder(this)
				.setIcon(android.R.drawable.ic_dialog_alert)
				.setTitle("出错了")
				.setMessage(message)
				.setPositiveButton(android.R.string.ok, (d, w) -> exit())
				.setOnCancelListener(d -> exit())
				.show();
	}

	private void hideSoftInput() {
		if (inputMethodManager != null && binding.displayableContainer != null) {
			inputMethodManager.hideSoftInputFromWindow(binding.displayableContainer.getWindowToken(), 0);
		}
	}

	@SuppressWarnings("deprecation")
	private void hideSystemUI() {
		Window window = host.getWindow();
		if (android.os.Build.VERSION.SDK_INT >= 30) {
			window.setDecorFitsSystemWindows(false);
			WindowInsetsController c = window.getInsetsController();
			if (c != null) {
				c.hide(WindowInsets.Type.systemBars());
				c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
			}
		} else {
			window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
					| View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
					| View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
					| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
		}
	}

	public void runOnUiThread(Runnable action) {
		host.runOnUiThread(action);
	}

	public Window getWindow() {
		return host.getWindow();
	}

	public void setTitle(CharSequence title) {
		host.setTitle(title);
	}

	public void finish() {
		host.finish();
	}

	public boolean isFinishing() {
		return host.isFinishing();
	}

	public void setRequestedOrientation(int orientation) {
		host.setRequestedOrientation(orientation);
	}

	public void openOptionsMenu() {
		showPauseDialog();
	}

	public void closeOptionsMenu() {
	}

	public void showExitConfirmation() {
		showPauseDialog();
	}

	public void setCurrent(Displayable displayable) {
		ViewHandler.postEvent(new SetCurrentEvent(current, displayable));
		current = displayable;
	}

	public Displayable getCurrent() {
		return current;
	}

	public boolean isVisible() {
		return visible;
	}

	public void setPauseSuppressed(boolean pauseSuppressed) {
		this.pauseSuppressed = pauseSuppressed;
	}

	public String getAppName() {
		return appName;
	}

	public void toast(CharSequence message) {
		runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
	}

	private class SetCurrentEvent extends SimpleEvent {
		private final Displayable current;
		private final Displayable next;

		private SetCurrentEvent(Displayable current, Displayable next) {
			this.current = current;
			this.next = next;
		}

		@Override
		public void process() {
			if (binding.displayableContainer == null) return;
			if (current != null) {
				current.clearDisplayableView();
			}
			if (next instanceof Alert) {
				return;
			}
			binding.displayableContainer.removeAllViews();
			if (next instanceof Canvas) {
				hideSystemUI();
				binding.titleView.setVisibility(View.GONE);
				binding.overlayView.setLocation(0, 0);
			} else {
				final String title = next != null ? next.getTitle() : null;
				binding.titleView.setText(title == null ? appName : title);
				binding.titleView.setVisibility(View.VISIBLE);
			}
			if (next != null) {
				View view = next.getDisplayableView();
				binding.displayableContainer.addView(view);
				view.requestFocus();
			}
		}
	}
}
