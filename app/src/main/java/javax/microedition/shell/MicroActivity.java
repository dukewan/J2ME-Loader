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

import javax.microedition.shell.freeze.Freeze;
import javax.microedition.shell.freeze.State;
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
	private File saves;
	/** 重新开始: opened from the start, its 上次退出 not gone back to. */
	private boolean fresh;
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

	// ---- Inside 游典's own player (PlayerActivity, through the libretro core in youdian/libretro) ----------

	private boolean inPlayer;
	private volatile Canvas shown;
	private volatile int[] phoneKeys = new int[24];
	private int heldBits;
	private final long[] heldSince = new long[24], repeatedAt = new long[24];
	private volatile long lastRun;
	private volatile boolean resting;
	private volatile byte[] atRest;
	private volatile boolean loading; // a state: no frames meanwhile, and that no pause
	private final java.util.concurrent.ExecutorService turns = java.util.concurrent.Executors.newSingleThreadExecutor();
	private volatile boolean gone;

	public boolean isInPlayer() {
		return inPlayer;
	}

	/** As {@link #create}, the game's lists and forms over [parent] (the player's screen), its picture by {@link #frame}. */
	public void createInPlayer(android.view.ViewGroup parent, Bundle extras) {
		inPlayer = true;
		Canvas.setInPlayer(true);
		lastRun = SystemClock.uptimeMillis() + 5000;
		create(extras);
		parent.addView(binding.midletFrame, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		ui.postDelayed(this::watchRuns, 1000);
	}

	/** The player stopped asking for frames (its menu, another app in front): the game told, as by a phone call. */
	private void watchRuns() {
		if (gone) return;
		boolean rest = SystemClock.uptimeMillis() - lastRun > 400;
		if (rest != resting && started && !loading) {
			resting = rest;
			visible = !rest;
			javax.microedition.media.MasterVolume.set(rest ? 0 : volume);
			turns.execute(() -> {
				Canvas c = shown;
				if (rest) {
					// 即时存档: as it plays, before it is told of a pause (many put up a 「暂停」 of their own then).
					atRest = capture(400);
					if (c != null) c.postHide();
					MidletThread.pauseApp();
				} else {
					atRest = null;
					MidletThread.resumeApp();
					if (c != null) c.postShow();
				}
			});
		}
		ui.postDelayed(this::watchRuns, 150);
	}

	private volatile float volume = 1;

	/** The player's 游戏音量 (0–1). */
	public void setVolume(float v) {
		volume = v;
		if (!resting) javax.microedition.media.MasterVolume.set(v);
	}

	/** What the player's menu shows of the game's own settings: "turn" 0–2, "size" w×h, "auto" 1/0, "dpad" 1 numbers, "soft" 0–2, "arrows" 0–3. */
	public String setting(String name) {
		ProfileModel p = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
		if (p == null) return "";
		switch (name) {
			case "turn": return String.valueOf(p.youdianTurn);
			case "size": return p.screenWidth + "×" + p.screenHeight;
			case "dpad": return p.youdianNumbers ? "1" : "0";
			case "soft": return String.valueOf(p.youdianSoft);
			case "arrows": return String.valueOf(p.youdianArrows);
			default: return "";
		}
	}

	/** One of them changed in the player's menu: kept for this game, and taken at once ("size" the next time; "": the game's own, found again). */
	public void setSetting(String name, String value) {
		changeConfig(p -> {
			switch (name) {
				case "turn":
					p.youdianTurn = Integer.parseInt(value);
					p.youdianTurnKnown = true;
					SizeProbe.stopTurn();
					break;
				case "dpad": p.youdianNumbers = value.equals("1"); break;
				case "soft": p.youdianSoft = Integer.parseInt(value); break;
				case "arrows": p.youdianArrows = Integer.parseInt(value); break;
				case "size":
					if (value.isEmpty()) {
						knownSize(p);
					} else {
						String[] wh = value.split("×");
						p.screenWidth = Integer.parseInt(wh[0]);
						p.screenHeight = Integer.parseInt(wh[1]);
						p.youdianSizeAuto = false;
						p.youdianSizeLooked = true;
					}
					break; // from the next time it's opened: one changed under a running game left many of them black
				default:
			}
			Canvas.setYoudianTurn(p.youdianTurn);
		});
		Canvas c = shown;
		if (c != null && !name.equals("size")) c.refreshLook();
	}

	private void startProbe() {
		SizeProbe.start();
		probeStart = SystemClock.uptimeMillis();
		ui.postDelayed(this::checkProbe, 1000);
	}

	/** Phone keys held on the lower screen's keypad (the key as the game gets it → since when, last repeated). */
	private final java.util.concurrent.ConcurrentHashMap<Integer, long[]> onPhone = new java.util.concurrent.ConcurrentHashMap<>();

	/** A key of the phone keypad on a second screen (Canvas.KEY_*); the arrows turned with the picture. */
	public void phoneKey(int key, boolean down) {
		int k = KeyLayout.turned(key, turnNow);
		Canvas c = shown;
		if (down) {
			if (c == null) return;
			long now = SystemClock.uptimeMillis();
			onPhone.put(k, new long[]{now, now});
			c.postKeyPressed(k);
		} else if (onPhone.remove(k) != null && c != null) {
			c.postKeyReleased(k);
		}
	}

	private volatile int turnNow;
	private boolean touching;
	/** For the player, once: "turned" (the picture was stood up), "resized" (a new size kept: open the game again), "wide" (a
	 *  320 × 240 game kept at 240 × 320 for its 上次退出) and "wide, saves" (for its 即时存档). */
	private String note;

	/** Something to say to the member, once: "turned" — the picture was found lying down and stood up. */
	public String takeNote() {
		String n = note;
		note = null;
		return n;
	}

	/**
	 * A game seen to draw lying down: stood up, the D-pad with it, and said. Looked at a stretch at a time; two in
	 * a row that say the same way settle it, and a minute and a half with none that it stands.
	 */
	private void checkTurn(int before) {
		if (gone) return;
		ProfileModel now = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
		if (now == null || now.youdianTurnKnown) return; // the member's own choice meanwhile
		int turn = SizeProbe.turn();
		String said = SizeProbe.turnSaid();
		boolean sure = turn > 0 && turn == before;
		if (!sure && ++turnLooks < 60) {
			if (turn >= 0) SizeProbe.startTurn(); // the next stretch
			ui.postDelayed(() -> checkTurn(turn >= 0 ? turn : before), 1500);
			return;
		}
		SizeProbe.stopTurn();
		Log.e(TAG, "turn: " + (sure ? turn : 0) + " (" + said + ", look " + turnLooks + ")");
		changeConfig(p -> {
			p.youdianTurnKnown = true;
			if (sure) p.youdianTurn = turn;
			Canvas.setYoudianTurn(p.youdianTurn);
		});
		if (sure) {
			if (shown != null) shown.refreshLook();
			note = "turned";
		}
	}

	private int turnLooks;

	/**
	 * One frame of the player: [bits] its buttons (KeyLayout.forPlayer), a finger at [px], [py] (thousandths of
	 * the picture as it is shown) when [down]; true when [out] has a new picture.
	 */
	public boolean frame(int bits, int px, int py, boolean down, java.nio.ByteBuffer out, int[] size, boolean any) {
		long now = SystemClock.uptimeMillis();
		lastRun = now;
		Canvas c = shown;
		if (c == null) {
			heldBits = 0;
			touching = false;
			return false;
		}
		if (down || touching) c.playerTouch(px, py, down, touching);
		touching = down;
		int[] keys = phoneKeys;
		for (int i = 0; i < keys.length; i++) {
			int bit = 1 << i;
			boolean on = (bits & bit) != 0, was = (heldBits & bit) != 0;
			if (keys[i] == 0) continue;
			if (on && !was) {
				c.postKeyPressed(keys[i]);
				heldSince[i] = repeatedAt[i] = now;
			} else if (!on && was) {
				c.postKeyReleased(keys[i]);
			} else if (on && now - heldSince[i] > 400 && now - repeatedAt[i] > 50) {
				c.postKeyRepeated(keys[i]);
				repeatedAt[i] = now;
			}
		}
		heldBits = bits;
		for (Map.Entry<Integer, long[]> e : onPhone.entrySet()) {
			long[] t = e.getValue();
			if (now - t[0] > 400 && now - t[1] > 50) {
				c.postKeyRepeated(e.getKey());
				t[1] = now;
			}
		}
		return c.takeFrame(out, size, any);
	}

	/** A list, a form or a text box of the game's is up (Android's own views): the pad is theirs. */
	public boolean formUp() {
		return inPlayer && current != null && !(current instanceof Canvas);
	}

	/** B (right) or Start (left) on a list or a form: its commands. */
	public void formSoft(boolean left) {
		if (current != null) current.pressSoft(left);
	}

	// ---- 即时存档 -----------------------------------------------------------------------------------------

	private volatile String stateWhy;

	/** Why the last {@link #saveState} or {@link #loadState} didn't work; null when it did. */
	public String stateWhy() {
		return stateWhy;
	}

	/** Which game a state is of: the same .jar only. */
	private String gameStamp() throws java.io.IOException {
		File jar = YoudianInstaller.jarOf(rom);
		return jar.length() + " " + Config.RUNTIME_STAMP;
	}

	/** The game as it stands, or null ({@link #stateWhy}). On the player's thread. */
	public byte[] saveState() {
		byte[] kept = resting ? atRest : null;
		return kept != null ? kept : capture(2000);
	}

	private synchronized byte[] capture(int ms) {
		long t0 = SystemClock.uptimeMillis();
		try {
			if (gone || MidletThread.midlet() == null) throw new java.io.IOException("not started");
			if (!canFreeze()) throw new java.io.IOException("not converted for it");
			if (current instanceof Alert) throw new java.io.IOException("an alert is up");
			State.Kept b;
			long t1;
			if (!Freeze.stop(ms)) throw new java.io.IOException("can't be stopped: " + Freeze.why());
			try {
				State.Head h = new State.Head();
				h.midlet = MidletThread.midlet();
				h.midletState = MidletThread.state();
				h.current = current;
				h.serially.addAll(javax.microedition.lcdui.Display.serially());
				h.timers.addAll(javax.microedition.shell.custom.Timer.running());
				h.width = Displayable.getVirtualWidth();
				h.height = Displayable.getVirtualHeight();
				t1 = SystemClock.uptimeMillis();
				b = State.save(h, gameStamp());
			} finally {
				Freeze.go();
			}
			long t2 = SystemClock.uptimeMillis();
			byte[] packed = b.pack(); // the game going on already
			Log.e(TAG, "state saved: stopped in " + (t1 - t0) + " ms, taken in " + (t2 - t1) + ", packed in " + (SystemClock.uptimeMillis() - t2));
			stateWhy = null;
			return packed;
		} catch (Throwable e) {
			stateWhy = e.getMessage();
			Log.e(TAG, "state not saved: " + e, e instanceof java.io.IOException ? null : e);
			return null;
		}
	}

	private boolean canFreeze() {
		try {
			return new String(ru.playsoftware.j2meloader.util.FileUtils.getBytes(new File(appPath + YoudianInstaller.FREEZE_FILE))).equals("ok");
		} catch (java.io.IOException e) {
			return false;
		}
	}

	/** The game gone on from [state], the one running thrown away. False: as it was, or ({@link #isGone}) nothing left. */
	public boolean loadState(byte[] state) {
		loading = true;
		try {
			turns.submit(() -> {}).get(); // (a pause or a return on its way: told first)
			return load(state);
		} catch (Exception e) {
			return false;
		} finally {
			lastRun = SystemClock.uptimeMillis();
			loading = false;
		}
	}

	private synchronized boolean load(byte[] state) {
		long t0 = SystemClock.uptimeMillis();
		try {
			// A game just opened is still starting: waited for.
			for (int i = 0; i < 100 && MidletThread.midlet() == null; i++) SystemClock.sleep(50);
			if (gone || MidletThread.midlet() == null) throw new java.io.IOException("not started");
			if (!Freeze.stop(6000)) throw new java.io.IOException("can't be stopped: " + Freeze.why());
			AppClassLoader was = AppClassLoader.getInstance();
			State.Head h;
			java.util.List<javax.microedition.media.BasePlayer> sounds = javax.microedition.media.BasePlayer.every();
			java.util.List<Object> timers = javax.microedition.shell.custom.Timer.running();
			try {
				h = State.load(state, gameStamp(), Displayable.getVirtualWidth(), Displayable.getVirtualHeight(), microLoader.freshLoader(), () -> {
					// Read and understood: the old game's sounds and timers go now.
					javax.microedition.media.BasePlayer.close(sounds);
					javax.microedition.shell.custom.Timer.stop(timers);
				});
			} catch (Throwable e) {
				AppClassLoader.back(was);
				Freeze.go();
				throw e;
			}
			Displayable old = current;
			MidletThread.restore(h.midlet, h.midletState);
			javax.microedition.lcdui.Display.restore(h.current, h.serially);
			current = h.current;
			shown = null;
			heldBits = 0;
			onPhone.clear();
			State.forget();
			Freeze.go();
			runOnUiThread(() -> {
				if (old instanceof Canvas) ((Canvas) old).detachRestored();
				else if (old != null) old.clearDisplayableView();
				if (h.current instanceof Canvas) {
					binding.displayableContainer.removeAllViews();
					binding.midletFrame.setBackgroundColor(Color.TRANSPARENT);
					binding.titleView.setVisibility(View.GONE);
					shown = (Canvas) h.current;
					shown.attachRestored();
				} else if (h.current != null) {
					new SetCurrentEvent(null, h.current).process();
				}
				// It plays at once (the menu goes away with it; staying, the game rests again in a moment).
				resting = false;
				visible = true;
				atRest = null;
				lastRun = SystemClock.uptimeMillis();
				javax.microedition.media.MasterVolume.set(volume);
				MidletThread.resumeApp(); // (nothing to one that wasn't paused)
				if (shown != null && !shown.isShown()) shown.postShow();
			});
			Log.e(TAG, "state loaded in " + (SystemClock.uptimeMillis() - t0) + " ms");
			stateWhy = null;
			return true;
		} catch (Throwable e) {
			stateWhy = e.getMessage();
			Log.e(TAG, "state not loaded: " + e, e);
			return false;
		}
	}

	public boolean isGone() {
		return gone;
	}

	void midletGone() {
		gone = true;
		runOnUiThread(host::finish);
	}

	/** The player closes: the game's destroyApp, given a moment to save. The process is the player's to end. */
	public void closeInPlayer() {
		if (gone || !started) return;
		MidletThread.destroyApp();
		for (int i = 0; i < 40 && !gone; i++) SystemClock.sleep(25);
	}

	// ---- Called by 游典's host activity -------------------------------------------------------

	/**
	 * Starts the game. extras: "rom" (the .jar / .jad), "title", "key" (the folder name for this game),
	 * "work" (converted games and configs), "saves" (the games' RMS folders).
	 */
	public void create(Bundle extras) {
		ContextHolder.setAppContext(host);
		ContextHolder.setCurrentActivity(this);
		Freeze.painter = c -> ((Canvas) c).serviceRepaints();
		rom = new File(extras.getString("rom"));
		key = extras.getString("key");
		maskDirs = extras.getStringArrayList("maskDirs");
		appName = extras.getString("title", rom.getName());
		Config.init(extras.getString("work"), extras.getString("saves"));
		fresh = extras.getBoolean("fresh");
		saves = extras.getString("saves") == null ? null : new File(extras.getString("saves"));
		appPath = Config.getAppDir() + key;

		host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		buildViews();
		if (!inPlayer) {
			host.setContentView(binding.midletFrame);
			hideSystemUI();
		}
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
		if (!inPlayer) frame.setBackgroundColor(Color.BLACK);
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
		FrameLayout.LayoutParams whole = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT);
		if (inPlayer) {
			// A list or a form in the middle half of a wide screen, not spread over all of it.
			android.util.DisplayMetrics m = getResources().getDisplayMetrics();
			if (m.widthPixels > m.heightPixels) whole.leftMargin = whole.rightMargin = m.widthPixels / 4;
		}
		frame.addView(column, whole);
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
		} else if (!params.youdianSizeLooked) {
			// Opened before the look into its code was there: at 240 × 320, a lying game cut off or black.
			int lying = params.screenWidth == 240 && params.screenHeight == 320 && params.youdianTurn == 0
					? SizeGuess.landscape(rom) : SizeGuess.NO;
			int kept = lying != SizeGuess.NO ? states() : 0;
			if (kept > 0) {
				// Its 即时存档 are of this size and can't be read at another: kept, and said once. Looked at again
				// each time, for 重新开始 (its 上次退出 left behind) or the states gone.
				if (!params.youdianWideSaid) {
					params.youdianWideSaid = true;
					changed = true;
					note = kept == 2 ? "wide, saves" : "wide";
				}
			} else {
				params.youdianSizeLooked = true;
				changed = true;
				if (lying != SizeGuess.NO) {
					params.screenWidth = 320;
					params.screenHeight = 240;
					params.youdianSizeAuto = lying == SizeGuess.PERHAPS;
					Log.e(TAG, "size: 320x240 (its code), was 240x320");
				}
			}
		}
		if (params.youdianSoftFound == 0) {
			try {
				params.youdianSoftFound = KeyLayout.motorolaSoftKeys(YoudianInstaller.jarOf(rom)) ? 2 : 1;
				Log.e(TAG, "soft keys: " + (params.youdianSoftFound == 2 ? "-21 / -22" : "-6 / -7"));
			} catch (Throwable e) {
				params.youdianSoftFound = 1;
			}
			changed = true;
		}
		if (params.youdianArrowsFound == 0) {
			int found = 0;
			try {
				found = KeyLayout.arrowsFound(YoudianInstaller.jarOf(rom), params.screenWidth > params.screenHeight);
			} catch (Throwable ignored) {
			}
			params.youdianArrowsFound = found + 1;
			changed = true;
		}
		params.keyMappings = KeyLayout.table(KeyLayout.effective(allGamesKeys(), params.youdianKeys), params.arrowTurn());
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
		params.youdianSizeLooked = true;
		if (size == null && !landscapeManifest()) {
			int lying = SizeGuess.landscape(rom);
			if (lying != SizeGuess.NO) {
				params.screenWidth = 320;
				params.screenHeight = 240;
				params.youdianSizeAuto = lying == SizeGuess.PERHAPS;
				Log.e(TAG, "size: 320x240 (its code)" + (params.youdianSizeAuto ? ", probe on first run" : ""));
				return;
			}
		}
		params.youdianSizeAuto = size == null;
		// A landscape game: by its manifest (a 640 × 360 touch phone's, whose file name may still say
		// 360×640: 异世邪君), or by its name.
		boolean wide = landscapeManifest();
		if (size == null) size = wide ? new int[]{640, 360} : rom.getName().contains("横屏") ? new int[]{320, 240} : new int[]{240, 320};
		if (size[0] < size[1] && (wide || rom.getName().contains("横屏"))) size = new int[]{size[1], size[0]};
		params.screenWidth = size[0];
		params.screenHeight = size[1];
		// In 分享日志 (the App keeps YoudianJ2me lines): a game shown in part says here what size it was given and why.
		Log.e(TAG, "size: " + size[0] + "x" + size[1] + (params.youdianSizeAuto ? " (not said: probe on first run)" : " (manifest / name)")
				+ (wide ? ", landscape manifest" : ""));
	}

	/** What is kept of this game beside its RMS folder: 2 a 即时存档 ("<key>.state0"), 1 a 上次退出 only
	 *  ("<key>.auto.state"; not counted when it's opened from the start), 0 nothing. */
	private int states() {
		File[] all = saves == null ? null : saves.listFiles();
		if (all == null) return 0;
		int kept = 0;
		for (File f : all) {
			String n = f.getName();
			if (n.matches(java.util.regex.Pattern.quote(key) + "\\.state[0-9]*")) return 2;
			if (!fresh && n.equals(key + ".auto.state")) kept = 1;
		}
		return kept;
	}

	private boolean landscapeManifest() {
		try {
			String v = YoudianInstaller.loadManifest(YoudianInstaller.jarOf(rom)).getAttrs().get("Nokia-MIDlet-App-Orientation");
			return v != null && v.trim().equalsIgnoreCase("landscape");
		} catch (Throwable e) {
			return false;
		}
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

	/** The member's buttons for every Java game ("用到所有 Java 游戏"). */
	private static File allGamesKeys() {
		return new File(Config.getConfigsDir(), "youdian-keys.json");
	}

	/** The buttons and the soft keys' codes as [p] and the member's own layout have them, from now on. */
	private void applyKeys(ProfileModel p) {
		p.keyMappings = KeyLayout.table(KeyLayout.effective(allGamesKeys(), p.youdianKeys), p.arrowTurn());
		KeyMapper.setKeyMapping(p);
		turnNow = p.arrowTurn();
		phoneKeys = KeyLayout.forPlayer(p.youdianNumbers, p.arrowTurn());
		KeyMapper.setMotorolaSoft((p.youdianSoft == 0 ? p.youdianSoftFound : p.youdianSoft) == 2);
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
			applyKeys(ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key)));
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
		if (p != null) Log.e(TAG, "launch " + rom.getName() + ": canvas " + p.screenWidth + "x" + p.screenHeight
				+ (p.youdianSizeAuto ? " (probe)" : "") + ", turn " + p.youdianTurn);
		if (p != null && p.youdianSizeAuto) startProbe();
		if (inPlayer && p != null && !p.youdianTurnKnown && p.youdianTurn == 0 && p.screenWidth < p.screenHeight) {
			SizeProbe.startTurn();
			ui.postDelayed(() -> checkTurn(0), 2000);
		}
		if (!inPlayer && p != null && !p.youdianKeysShown && hasGamepad()) showKeysHint(p);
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
		Log.e(TAG, "size probe: " + total + " draws, " + (d == null ? "no size" : d[0] + "x" + d[1])
				+ ", canvas " + p.screenWidth + "x" + p.screenHeight);
		p.youdianSizeAuto = false;
		boolean change = d != null && (d[0] != p.screenWidth || d[1] != p.screenHeight) && isPhoneSize(d);
		if (change) {
			p.screenWidth = d[0];
			p.screenHeight = d[1];
		}
		ProfilesManager.saveConfig(p);
		if (change && inPlayer) {
			// Kept, and the player opens the game again at it ("resized"): the canvas changed under a running
			// game left it black (铁甲战魂4 keeps the screen's Graphics it was first given, and drew on the old one).
			note = "resized";
			return;
		}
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
		// A trigger that is an axis too (the game's view reads it): once, not twice.
		if ((code == KeyEvent.KEYCODE_BUTTON_L2 && axis(event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE))
				|| (code == KeyEvent.KEYCODE_BUTTON_R2 && axis(event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS))) {
			return true;
		}
		// A button set to press nothing: taken, or Android sends 确定 or 返回 for it.
		if (current instanceof Canvas && KeyEvent.isGamepadButton(code) && KeyMapper.convertAndroidKeyCode(code) == 0) {
			return true;
		}
		// Forms and lists (Android's own views): the gamepad's A presses what has the focus.
		if (!(current instanceof Canvas) && code == KeyEvent.KEYCODE_BUTTON_A) {
			return dispatchAs(event, KeyEvent.KEYCODE_DPAD_CENTER);
		}
		return false;
	}

	private static boolean axis(KeyEvent event, int... axes) {
		InputDevice d = event.getDevice();
		if (d == null) return false;
		for (int a : axes) {
			InputDevice.MotionRange r = d.getMotionRange(a);
			if (r != null && r.getMax() > r.getMin()) return true;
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
		// The right stick and the triggers: the game's. Taken here: a joystick's event nobody takes has
		// Android press the arrows itself as well, and the left stick would press twice.
		if (current instanceof Canvas) ((Canvas) current).handleGamepadMotionEvent(event);
		return true;
	}

	/** Releases the phone keys a handheld's buttons hold (the pause dialog takes the focus). */
	private void releaseKeys() {
		if (current instanceof Canvas) {
			Canvas c = (Canvas) current;
			for (int k : new int[]{Canvas.KEY_UP, Canvas.KEY_DOWN, Canvas.KEY_LEFT, Canvas.KEY_RIGHT, Canvas.KEY_FIRE,
					Canvas.KEY_SOFT_LEFT, Canvas.KEY_SOFT_RIGHT, Canvas.KEY_NUM0, Canvas.KEY_NUM1, Canvas.KEY_NUM2,
					Canvas.KEY_NUM3, Canvas.KEY_NUM4, Canvas.KEY_NUM5, Canvas.KEY_NUM6, Canvas.KEY_NUM7,
					Canvas.KEY_NUM8, Canvas.KEY_NUM9, Canvas.KEY_STAR, Canvas.KEY_POUND}) {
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
		String[] items = {"继续游戏", "按键", size, "旋转画面", "画面", "两边", "退出游戏"};
		pauseDialog = new AlertDialog.Builder(this)
				.setTitle(appName)
				.setItems(items, (d, which) -> {
					if (which == 1) showKeysDialog(0);
					else if (which == 2) showSizeDialog();
					else if (which == 3) showTurnDialog();
					else if (which == 4) showLookDialog(false);
					else if (which == 5) showLookDialog(true);
					else if (which == 6) exit();
				})
				.create();
		pauseDialog.show();
		focusRow(pauseDialog, 0);
	}

	/** 按键: each button with the phone key it presses; one picked takes another. Opened at row [at]. */
	private void showKeysDialog(int at) {
		File dir = new File(Config.getConfigsDir(), key);
		ProfileModel p = ProfilesManager.loadConfig(dir);
		if (p == null) return;
		Map<String, Integer> now = KeyLayout.effective(allGamesKeys(), p.youdianKeys);
		int n = KeyLayout.BUTTONS.length;
		String[] rows = new String[n + 3];
		for (int i = 0; i < n; i++) {
			String id = KeyLayout.BUTTONS[i][0];
			rows[i] = KeyLayout.BUTTONS[i][1] + "　→　" + KeyLayout.valueName(id, now.get(id));
		}
		rows[n] = "软键没反应？　" + SOFT_CODES[p.youdianSoft];
		rows[n + 1] = "这套按键用到所有 Java 游戏";
		rows[n + 2] = "恢复默认";
		AlertDialog d = new AlertDialog.Builder(this)
				.setTitle("按键（这个游戏会记住）")
				.setItems(rows, (x, which) -> {
					if (which < n) {
						showPhoneKeyDialog(which, now);
					} else if (which == n) {
						showSoftDialog(which);
					} else if (which == n + 1) {
						toast(KeyLayout.save(allGamesKeys(), now) ? "所有 Java 游戏都用这套按键了，单独改过的游戏不变" : "没能保存");
					} else {
						new AlertDialog.Builder(this)
								.setTitle("恢复默认按键")
								.setItems(new String[]{"只恢复这个游戏", "所有 Java 游戏的也恢复"}, (y, w) -> {
									if (w == 1) {
										//noinspection ResultOfMethodCallIgnored
										allGamesKeys().delete();
									}
									changeConfig(c -> {
										c.youdianKeys = null;
										c.youdianSoft = 0;
									});
									showKeysDialog(0);
								})
								.show();
					}
				})
				.create();
		d.show();
		focusRow(d, at);
	}

	/** A list or a form just shown: its first row or field held, so the pad's first press isn't spent on waking it. */
	private void holdFocus(View view, int tries) {
		if (tries > 12 || view.getParent() == null) return;
		android.widget.ListView l = listIn(view);
		if (l != null ? l.getSelectedItemPosition() >= 0 && l.hasFocus() : view.findFocus() != null && !view.isInTouchMode()) return;
		if (l != null) {
			l.requestFocusFromTouch();
			l.setSelection(Math.max(0, l.getSelectedItemPosition()));
		} else {
			view.requestFocusFromTouch();
		}
		ui.postDelayed(() -> holdFocus(view, tries + 1), 60);
	}

	private static android.widget.ListView listIn(View v) {
		if (v instanceof android.widget.ListView) return (android.widget.ListView) v;
		if (v instanceof ViewGroup) {
			for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
				android.widget.ListView l = listIn(((ViewGroup) v).getChildAt(i));
				if (l != null) return l;
			}
		}
		return null;
	}

	/** A list opened with its row [at] held: the pad's first press moves or picks, not only wakes the list. */
	private static void focusRow(AlertDialog d, int at) {
		android.widget.ListView l = d.getListView();
		if (l == null) return;
		int row = Math.max(0, at);
		l.setSelection(row);
		// The dialog's window has no focus yet (and leaving touch mode takes a moment): tried till it's held.
		Runnable[] hold = new Runnable[1];
		int[] tries = {0};
		hold[0] = () -> {
			if (!d.isShowing() || l.getSelectedItemPosition() >= 0 || tries[0]++ > 12) return;
			l.requestFocusFromTouch();
			l.setSelection(row);
			l.postDelayed(hold[0], 60);
		};
		l.postDelayed(hold[0], 60);
		// A press before that: from the row it opened at.
		d.setOnKeyListener((x, code, e) -> {
			if (l.getSelectedItemPosition() >= 0 || e.getAction() != KeyEvent.ACTION_DOWN) return false;
			int step = code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0;
			if (step == 0) return false;
			l.requestFocusFromTouch();
			l.setSelection(Math.max(0, Math.min(l.getCount() - 1, row + step)));
			return true;
		});
	}

	private void showPhoneKeyDialog(int row, Map<String, Integer> now) {
		String id = KeyLayout.BUTTONS[row][0];
		int[] values = KeyLayout.DPAD.equals(id) ? new int[]{KeyLayout.ARROWS, KeyLayout.NUMBERS} : KeyLayout.PHONE_KEYS;
		String[] names = new String[values.length];
		int at = -1;
		for (int i = 0; i < values.length; i++) {
			names[i] = KeyLayout.valueName(id, values[i]);
			if (values[i] == now.get(id)) at = i;
		}
		AlertDialog d = new AlertDialog.Builder(this)
				.setTitle(KeyLayout.BUTTONS[row][1] + " 按手机的哪个键")
				.setSingleChoiceItems(names, at, (x, which) -> {
					changeConfig(c -> {
						if (c.youdianKeys == null) c.youdianKeys = new java.util.HashMap<>();
						c.youdianKeys.put(id, values[which]);
					});
					x.dismiss();
					showKeysDialog(row);
				})
				.setOnCancelListener(x -> showKeysDialog(row))
				.create();
		d.show();
		focusRow(d, d.getListView().getCheckedItemPosition());
	}

	/** The codes the soft keys are sent as: games of different phones expect different ones. */
	private static final String[] SOFT_CODES = {"自动", "诺基亚（-6 / -7）", "摩托罗拉（-21 / -22）"};

	private void showSoftDialog(int row) {
		ProfileModel p = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
		if (p == null) return;
		AlertDialog list = new AlertDialog.Builder(this)
				.setTitle("软键没反应，换一种试试")
				.setSingleChoiceItems(SOFT_CODES, p.youdianSoft, (x, which) -> {
					changeConfig(c -> c.youdianSoft = which);
					x.dismiss();
					showKeysDialog(row);
				})
				.setOnCancelListener(x -> showKeysDialog(row))
				.show();
		focusRow(list, list.getListView().getCheckedItemPosition());
	}

	private interface Change {
		void on(ProfileModel p);
	}

	/** The game's profile with [change] made, kept, its buttons taken at once. */
	private void changeConfig(Change change) {
		ProfileModel p = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
		if (p == null) return;
		change.on(p);
		p.keyMappings = KeyLayout.table(KeyLayout.effective(allGamesKeys(), p.youdianKeys), p.arrowTurn());
		ProfilesManager.saveConfig(p);
		releaseKeys();
		applyKeys(p);
	}

	private static boolean hasGamepad() {
		for (int id : InputDevice.getDeviceIds()) {
			InputDevice d = InputDevice.getDevice(id);
			if (d != null && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return true;
		}
		return false;
	}

	/** A game's first run: what the buttons press, at the top for a while (a game's soft keys are named at the bottom); it takes no key and no touch. */
	private void showKeysHint(ProfileModel p) {
		TextView t = new TextView(this);
		t.setText(KeyLayout.hint(KeyLayout.effective(allGamesKeys(), p.youdianKeys)));
		t.setTextColor(Color.WHITE);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
		t.setGravity(Gravity.CENTER);
		t.setLineSpacing(dp(3), 1);
		t.setPadding(dp(16), dp(8), dp(16), dp(8));
		t.setBackgroundColor(0xD9000000);
		FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
		binding.midletFrame.addView(t, at);
		ui.postDelayed(() -> {
			binding.midletFrame.removeView(t);
			// Kept only now: a first run that reopens at another size shows it again there.
			ProfileModel c = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
			if (c == null) return;
			c.youdianKeysShown = true;
			ProfilesManager.saveConfig(c);
		}, 9000);
	}

	/** 旋转画面: a landscape game of a portrait phone draws lying on its side: stood up, and as large as the screen. */
	private void showTurnDialog() {
		ProfileModel p = ProfilesManager.loadConfig(new File(Config.getConfigsDir(), key));
		if (p == null) return;
		AlertDialog list = new AlertDialog.Builder(this)
				.setTitle("旋转画面（画面躺着的横屏游戏，方向键跟着转）")
				.setSingleChoiceItems(new String[]{"不旋转", "向左转", "向右转"}, p.youdianTurn, (d, which) -> {
					Canvas.setYoudianTurn(which);
					changeConfig(c -> c.youdianTurn = which);
					if (current instanceof Canvas) ((Canvas) current).refreshLook();
					d.dismiss();
				})
				.show();
		focusRow(list, p.youdianTurn);
	}

	private void showSizeDialog() {
		String[] labels = new String[SIZES.length + 1];
		labels[0] = "自动（按游戏判断）";
		for (int i = 0; i < SIZES.length; i++) labels[i + 1] = SIZES[i][0] + " × " + SIZES[i][1];
		AlertDialog list = new AlertDialog.Builder(this)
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
		focusRow(list, list.getListView().getCheckedItemPosition());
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
		AlertDialog list = new AlertDialog.Builder(this)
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
		focusRow(list, list.getListView().getCheckedItemPosition());
	}

	private void showSidesDialog(ProfileModel p) {
		java.util.List<PhoneMask> masks = PhoneMask.list(maskDirs);
		String[] labels = new String[BACKDROPS.length + masks.size()];
		System.arraycopy(BACKDROPS, 0, labels, 0, BACKDROPS.length);
		int now = Math.min(p.youdianBackdrop, BACKDROPS.length - 1);
		for (int i = 0; i < masks.size(); i++) {
			labels[BACKDROPS.length + i] = masks.get(i).label();
			if (p.youdianBackdrop == 2 && masks.get(i).dir.equals(p.youdianMask)) now = BACKDROPS.length + i;
		}
		AlertDialog list = new AlertDialog.Builder(this)
				.setTitle("两边（这个游戏会记住）")
				.setSingleChoiceItems(labels, now, (d, which) -> {
					PhoneMask mask = null;
					if (which < BACKDROPS.length) {
						p.youdianBackdrop = which;
					} else {
						mask = PhoneMask.load(masks.get(which - BACKDROPS.length).dir);
						if (mask == null) {
							toast("这个遮罩读不出来");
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
		focusRow(list, list.getListView().getCheckedItemPosition());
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
		if (inPlayer) return; // the player's own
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
			if (inPlayer && current instanceof Canvas) {
				shown = null;
				((Canvas) current).detachInPlayer();
			} else if (current != null) {
				current.clearDisplayableView();
			}
			if (next instanceof Alert) {
				return;
			}
			binding.displayableContainer.removeAllViews();
			if (inPlayer) {
				boolean picture = next == null || next instanceof Canvas;
				binding.midletFrame.setBackgroundColor(picture ? Color.TRANSPARENT : Color.BLACK);
				if (next instanceof Canvas) {
					binding.titleView.setVisibility(View.GONE);
					shown = (Canvas) next;
					shown.attachInPlayer();
					return;
				}
			}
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
				if (inPlayer) holdFocus(view, 0);
			}
		}
	}
}
