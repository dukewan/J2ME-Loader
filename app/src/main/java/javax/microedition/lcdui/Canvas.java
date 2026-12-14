/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2017-2020 Nikita Shakarun
 * Copyright 2019-2023 Yury Kharchenko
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

package javax.microedition.lcdui;

import static android.opengl.GLES20.*;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLU;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import androidx.annotation.NonNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.concurrent.TimeUnit;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import javax.microedition.lcdui.commands.AbstractSoftKeysBar;
import javax.microedition.lcdui.event.CanvasEvent;
import javax.microedition.lcdui.event.Event;
import javax.microedition.lcdui.event.EventFilter;
import javax.microedition.lcdui.graphics.CanvasView;
import javax.microedition.lcdui.graphics.CanvasWrapper;
import javax.microedition.lcdui.graphics.GlesView;
import javax.microedition.lcdui.graphics.ShaderProgram;
import javax.microedition.lcdui.keyboard.KeyMapper;
import javax.microedition.lcdui.keyboard.VirtualKeyboard;
import javax.microedition.lcdui.overlay.FpsCounter;
import javax.microedition.lcdui.overlay.Layer;
import javax.microedition.lcdui.overlay.Overlay;
import javax.microedition.lcdui.overlay.OverlayView;
import javax.microedition.shell.MicroActivity;
import javax.microedition.util.ContextHolder;

import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.config.ShaderInfo;

@SuppressWarnings({"WeakerAccess", "unused"})
public abstract class Canvas extends Displayable {
	private static final String TAG = Canvas.class.getName();

	public static final int KEY_POUND = 35;
	public static final int KEY_STAR = 42;
	public static final int KEY_NUM0 = 48;
	public static final int KEY_NUM1 = 49;
	public static final int KEY_NUM2 = 50;
	public static final int KEY_NUM3 = 51;
	public static final int KEY_NUM4 = 52;
	public static final int KEY_NUM5 = 53;
	public static final int KEY_NUM6 = 54;
	public static final int KEY_NUM7 = 55;
	public static final int KEY_NUM8 = 56;
	public static final int KEY_NUM9 = 57;

	public static final int KEY_UP = -1;
	public static final int KEY_DOWN = -2;
	public static final int KEY_LEFT = -3;
	public static final int KEY_RIGHT = -4;
	public static final int KEY_FIRE = -5;
	public static final int KEY_SOFT_LEFT = -6;
	public static final int KEY_SOFT_RIGHT = -7;
	public static final int KEY_CLEAR = -8;
	public static final int KEY_SEND = -10;
	public static final int KEY_END = -11;

	public static final int UP = 1;
	public static final int LEFT = 2;
	public static final int RIGHT = 5;
	public static final int DOWN = 6;
	public static final int FIRE = 8;
	public static final int GAME_A = 9;
	public static final int GAME_B = 10;
	public static final int GAME_C = 11;
	public static final int GAME_D = 12;

	private static final float FULLSCREEN_HEIGHT_RATIO = 0.85f;

	private static boolean filter;
	private static boolean touchInput;
	private static int graphicsMode;
	private static ShaderInfo shaderFilter;
	private static boolean parallelRedraw;
	private static boolean forceFullscreen;
	private static boolean showFps;
	private static int backgroundColor;
	private static int scaleRatio;
	private static int fpsLimit;
	private static boolean screenshotRawMode;
	private static int scaleType;
	private static int screenGravity;
	/** 游典's 画面 (0 高清, 1 像素, 2 整数倍) and 两边 (0 blurred picture, 1 black). */
	private static int youdianLook;
	private static int youdianBackdrop;
	/**
	 * 游典's 旋转画面: 0 as it is; 1 a game that draws lying on its right side (held with the phone turned left,
	 * most of them), 2 on its left. Landscape games for portrait phones draw so.
	 */
	private static int youdianTurn;
	/** 游典's 手机壳 mask, when 两边 is 2. */
	private static volatile javax.microedition.shell.PhoneMask phoneMask;

	private final Object bufferLock = new Object();
	private final Object surfaceLock = new Object();
	private final PaintEvent paintEvent = new PaintEvent();
	private final SoftBar softBar = new SoftBar();
	private final CanvasWrapper canvasWrapper = new CanvasWrapper(filter);
	private final RectF virtualScreen = new RectF();

	protected int width, height;
	protected int maxHeight;
	private LinearLayout layout;
	private SurfaceView innerView;
	private Surface surface;
	private GLRenderer renderer;
	private int displayWidth;
	private int displayHeight;
	private boolean fullscreen;
	private boolean visible;
	private boolean sizeChangedCalled;
	private Image offscreen;
	private Image offscreenCopy;
	private int onX, onY, onWidth, onHeight;
	private long lastFrameTime = System.currentTimeMillis();
	private Handler uiHandler;
	private Overlay overlay;
	private FpsCounter fpsCounter;
	private boolean skipLeftSoft;
	private boolean skipRightSoft;
	private int gamepadAxisMask;
	private int[][] lastPointerPos = new int[20][2];

	protected Canvas() {
		this(forceFullscreen);
	}

	protected Canvas(boolean fullscreen) {
		this.fullscreen = fullscreen;
		super.softBar = softBar;
		if (graphicsMode == 1) {
			renderer = new GLRenderer();
		}
		if (parallelRedraw) {
			uiHandler = new Handler(Looper.getMainLooper(), msg -> repaintScreen());
		}
		displayWidth = ContextHolder.getDisplayWidth();
		displayHeight = ContextHolder.getDisplayHeight();
		updateSize();
	}

	public static void setShaderFilter(ShaderInfo shader) {
		Canvas.shaderFilter = shader;
	}

	public static void setScale(int screenGravity, int scaleType, int scaleRatio) {
		Canvas.screenGravity = screenGravity;
		Canvas.scaleType = scaleType;
		Canvas.scaleRatio = scaleRatio;
	}

	public static void setYoudianLook(int look, int backdrop) {
		youdianLook = look;
		youdianBackdrop = backdrop;
	}

	public static void setYoudianTurn(int turn) {
		youdianTurn = turn;
	}

	public static void setPhoneMask(javax.microedition.shell.PhoneMask mask) {
		phoneMask = mask;
	}

	/** 游典: 画面 or 两边 changed while it plays: laid out and drawn again. */
	public void refreshLook() {
		updateSize();
		if (renderer != null) renderer.reload();
	}

	public static void setBackgroundColor(int color) {
		backgroundColor = color | 0xFF000000;
	}

	public static void setFilterBitmap(boolean filter) {
		Canvas.filter = filter;
	}

	public static void setHasTouchInput(boolean touchInput) {
		Canvas.touchInput = touchInput;
	}

	public static void setGraphicsMode(int mode, boolean parallel) {
		Canvas.graphicsMode = mode;
		Canvas.parallelRedraw = (mode == 0 || mode == 3) && parallel;
	}

	public static void setForceFullscreen(boolean forceFullscreen) {
		Canvas.forceFullscreen = forceFullscreen;
	}

	public static void setShowFps(boolean showFps) {
		Canvas.showFps = showFps;
	}

	public static void setLimitFps(int fpsLimit) {
		if (fpsLimit == 0 && (graphicsMode == 1 || graphicsMode == 2)) {
			// hack for async redraw
			fpsLimit = 1000;
		}
		Canvas.fpsLimit = fpsLimit;
	}

	public static void setScreenshotRawMode(boolean enable) {
		screenshotRawMode = enable;
	}

	public int getKeyCode(int gameAction) {
		int res = KeyMapper.getKeyCode(gameAction);
		if (res != Integer.MAX_VALUE) {
			return res;
		} else {
			throw new IllegalArgumentException("unknown game action " + gameAction);
		}
	}

	public int getGameAction(int keyCode) {
		return KeyMapper.getGameAction(keyCode);
	}

	public String getKeyName(int keyCode) {
		String res = KeyMapper.getKeyName(keyCode);
		if (res != null) {
			return res;
		} else {
			throw new IllegalArgumentException("unknown keycode " + keyCode);
		}
	}

	public void postKeyPressed(int keyCode) {
		if (keyCode == KEY_SOFT_LEFT && softBar.fireLeftSoft()) {
			skipLeftSoft = true;
			return;
		} else if (keyCode == KEY_SOFT_RIGHT && softBar.fireRightSoft()) {
			skipRightSoft = true;
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this,
				CanvasEvent.KEY_PRESSED,
				KeyMapper.convertKeyCode(keyCode)));
	}

	public void postKeyReleased(int keyCode) {
		if (keyCode == KEY_SOFT_LEFT && skipLeftSoft) {
			skipLeftSoft = false;
			return;
		} else if (keyCode == KEY_SOFT_RIGHT && skipRightSoft) {
			skipRightSoft = false;
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this,
				CanvasEvent.KEY_RELEASED,
				KeyMapper.convertKeyCode(keyCode)));
	}

	public void postKeyRepeated(int keyCode) {
		if (keyCode == KEY_SOFT_LEFT && skipLeftSoft) {
			return;
		} else if (keyCode == KEY_SOFT_RIGHT && skipRightSoft) {
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this,
				CanvasEvent.KEY_REPEATED,
				KeyMapper.convertKeyCode(keyCode)));
	}

	public boolean handleGamepadMotionEvent(MotionEvent event) {
		if (!KeyMapper.isGamepadEvent(event)) {
			return false;
		}
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_CANCEL) {
			setGamepadAxisMask(0);
			return true;
		}
		if (action != MotionEvent.ACTION_MOVE) {
			return false;
		}
		return setGamepadAxisMask(KeyMapper.getRightStickMask(event) |
				KeyMapper.getTriggerMask(event));
	}

	private boolean setGamepadAxisMask(int mask) {
		int changed = gamepadAxisMask ^ mask;
		gamepadAxisMask = mask;
		if (changed == 0) {
			return false;
		}
		if ((changed & KeyMapper.STICK_UP) != 0) {
			postGamepadKey(KeyMapper.AXIS_RIGHT_STICK_UP, (mask & KeyMapper.STICK_UP) != 0);
		}
		if ((changed & KeyMapper.STICK_DOWN) != 0) {
			postGamepadKey(KeyMapper.AXIS_RIGHT_STICK_DOWN, (mask & KeyMapper.STICK_DOWN) != 0);
		}
		if ((changed & KeyMapper.STICK_LEFT) != 0) {
			postGamepadKey(KeyMapper.AXIS_RIGHT_STICK_LEFT, (mask & KeyMapper.STICK_LEFT) != 0);
		}
		if ((changed & KeyMapper.STICK_RIGHT) != 0) {
			postGamepadKey(KeyMapper.AXIS_RIGHT_STICK_RIGHT, (mask & KeyMapper.STICK_RIGHT) != 0);
		}
		if ((changed & KeyMapper.TRIGGER_LEFT) != 0) {
			postGamepadKey(KeyMapper.AXIS_LEFT_TRIGGER, (mask & KeyMapper.TRIGGER_LEFT) != 0);
		}
		if ((changed & KeyMapper.TRIGGER_RIGHT) != 0) {
			postGamepadKey(KeyMapper.AXIS_RIGHT_TRIGGER, (mask & KeyMapper.TRIGGER_RIGHT) != 0);
		}
		return true;
	}

	private void postGamepadKey(int androidKeyCode, boolean pressed) {
		int keyCode = KeyMapper.convertAndroidKeyCode(androidKeyCode);
		if (keyCode == 0) {
			return;
		}
		if (pressed) {
			if (overlay == null || !overlay.keyPressed(keyCode)) {
				postKeyPressed(keyCode);
			}
		} else {
			if (overlay == null || !overlay.keyReleased(keyCode)) {
				postKeyReleased(keyCode);
			}
		}
	}

	public void doShowNotify() {
		visible = true;
		showNotify();
	}

	public void doHideNotify() {
		hideNotify();
		visible = false;
	}

	public void onDraw(android.graphics.Canvas canvas) {
		if (graphicsMode != 2) return; // Fix for Android Pie
		CanvasWrapper g = canvasWrapper;
		g.bind(canvas);
		g.clear(backgroundColor);
		synchronized (bufferLock) {
			offscreenCopy.getBitmap().prepareToDraw();
			g.drawImage(offscreenCopy, virtualScreen);
		}
		if (fpsCounter != null) {
			fpsCounter.increment();
		}
	}

	/** 游典: the game's own picture at its own size (J2ME Loader's screenshot, without RxJava). */
	public Bitmap getScreenShot() {
		synchronized (bufferLock) {
			return Bitmap.createBitmap(offscreenCopy.getBitmap(), 0, 0,
					offscreenCopy.getWidth(), offscreenCopy.getHeight());
		}
	}

	private boolean checkSizeChanged() {
		int tmpWidth = width;
		int tmpHeight = height;
		updateSize();
		return width != tmpWidth || height != tmpHeight;
	}

	/**
	 * Update the size and position of the virtual screen relative to the real one.
	 */
	public void updateSize() {
		/*
		 * We turn the sizes of the virtual screen into the sizes of the visible canvas.
		 *
		 * At the same time, we take into account that one or both virtual sizes can be less
		 * than zero, which means auto-selection of this size so that the resulting canvas
		 * has the same aspect ratio as the actual screen of the device.
		 */
		int scaledDisplayHeight;
		VirtualKeyboard vk = ContextHolder.getVk();
		boolean isPhoneSkin = vk != null && vk.isPhone();

		// if phone keyboard layout is active, then scale down the virtual screen
		if (isPhoneSkin) {
			float vkHeight = vk.getPhoneKeyboardHeight(displayWidth, displayHeight);
			scaledDisplayHeight = (int) (displayHeight - vkHeight - 1);
		} else {
			scaledDisplayHeight = displayHeight;
		}
		if (virtualWidth > 0) {
			if (virtualHeight > 0) {
				/*
				 * the width and height of the canvas are strictly set
				 */
				width = virtualWidth;
				height = virtualHeight;
			} else {
				/*
				 * only the canvas width is set
				 * height is selected by the ratio of the real screen
				 */
				width = virtualWidth;
				height = scaledDisplayHeight * virtualWidth / displayWidth;
			}
		} else {
			if (virtualHeight > 0) {
				/*
				 * only the canvas height is set
				 * width is selected by the ratio of the real screen
				 */
				width = displayWidth * virtualHeight / scaledDisplayHeight;
				height = virtualHeight;
			} else {
				/*
				 * nothing is set - screen-sized canvas
				 */
				width = displayWidth;
				height = scaledDisplayHeight;
			}
		}

		/*
		 * We turn the size of the canvas into the size of the image
		 * that will be displayed on the screen of the device.
		 */
		// 游典's 旋转画面: the picture as it's shown, a quarter turned
		int w = youdianTurn == 0 ? width : height, h = youdianTurn == 0 ? height : width;
		int scaleRatio = Canvas.scaleRatio;
		switch (scaleType) {
			case 0:
				// without scaling
				onWidth = w;
				onHeight = h;
				break;
			case 1:
				// try to fit in width
				onWidth = displayWidth;
				onHeight = h * displayWidth / w;
				if (onHeight > scaledDisplayHeight) {
					// if height is too big, then fit in height
					onHeight = scaledDisplayHeight;
					onWidth = w * scaledDisplayHeight / h;
				}
				if (scaleRatio > 100) {
					scaleRatio = 100;
				}
				break;
			case 2:
				// scaling without preserving the aspect ratio:
				// just stretch the picture to full screen
				onWidth = displayWidth;
				onHeight = scaledDisplayHeight;
				if (scaleRatio > 100) {
					scaleRatio = 100;
				}
				break;
		}

		onWidth = onWidth * scaleRatio / 100;
		onHeight = onHeight * scaleRatio / 100;
		if (youdianLook == 2 && scaleType == 1) {
			// 整数倍: the largest whole multiple that fits
			int k = Math.max(1, Math.min(displayWidth / w, scaledDisplayHeight / h));
			onWidth = w * k;
			onHeight = h * k;
		}

		switch (Canvas.screenGravity) {
			case 0: // left
				onX = 0;
				onY = (scaledDisplayHeight - onHeight) / 2;
				break;
			case 1: // top
				onX = (displayWidth - onWidth) / 2;
				onY = 0;
				break;
			case 2: // center
				onX = (displayWidth - onWidth) / 2;
				onY = (scaledDisplayHeight - onHeight) / 2;
				break;
			case 3: // right
				onX = displayWidth - onWidth;
				onY = (scaledDisplayHeight - onHeight) / 2;
				break;
			case 4: // bottom
				onX = (displayWidth - onWidth) / 2;
				onY = scaledDisplayHeight - onHeight;
				break;
		}


		/*
		 * calculate the maximum height
		 */
		maxHeight = height;

		softBar.resize();
		/*
		 * calculate the current height
		 */
		float softBarHeight = softBar.bounds.height();
		if (softBarHeight > 0 && youdianTurn == 0) {
			float scaleY = (float) onHeight / height;
			height = (int) (height - softBarHeight / scaleY);
			onHeight -= softBarHeight;
		}

		RectF screen = new RectF(0, 0, displayWidth, displayHeight);
		virtualScreen.set(onX, onY, onX + onWidth, onY + onHeight);

		synchronized (bufferLock) {
			if (offscreen == null) {
				offscreen = Image.createImage(width, maxHeight, 0);
				offscreen.markScreen();
				offscreenCopy = Image.createImage(width, maxHeight, 0);
			}
			if (offscreen.getWidth() != width || offscreen.getHeight() != height) {
				offscreen.setSize(width, height);
				offscreenCopy.setSize(width, height);
			}
		}
		if (overlay != null) {
			overlay.resize(screen, onX, onY, onX + onWidth, onY + onHeight + softBarHeight);
		}

		if (graphicsMode == 1) {
			float gl = 2.0f * virtualScreen.left / displayWidth - 1.0f;
			float gt = 1.0f - 2.0f * virtualScreen.top / displayHeight;
			float gr = 2.0f * virtualScreen.right / displayWidth - 1.0f;
			float gb = 1.0f - 2.0f * virtualScreen.bottom / displayHeight;
			float th = (float) height / offscreen.getBitmap().getHeight();
			float tw = (float) width / offscreen.getBitmap().getWidth();
			renderer.setPicture(width, height, (float) onWidth / w, (float) onHeight / h,
					onWidth < displayWidth - 1 || onHeight < displayHeight - 1);
			renderer.setWindow(onX, onY, onWidth, onHeight);
			renderer.updateSize(gl, gt, gr, gb, th, tw);
		}
		repaintInternal();
	}

	/**
	 * Convert the screen coordinates of the pointer into the virtual ones.
	 *
	 * @param x the pointer coordinate on the real screen
	 * @return the corresponding pointer coordinate on the virtual screen
	 */
	private float convertPointerX(float x, float y) {
		if (youdianTurn == 1) return (1 - (y - onY) / onHeight) * width;
		if (youdianTurn == 2) return (y - onY) / onHeight * width;
		return (x - onX) * width / onWidth;
	}

	/**
	 * Convert the screen coordinates of the pointer into the virtual ones.
	 *
	 * @param y the pointer coordinate on the real screen
	 * @return the corresponding pointer coordinate on the virtual screen
	 */
	private float convertPointerY(float x, float y) {
		if (youdianTurn == 1) return (x - onX) / onWidth * height;
		if (youdianTurn == 2) return (1 - (x - onX) / onWidth) * height;
		return (y - onY) * height / onHeight;
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public View getDisplayableView() {
		if (layout == null) {
			layout = (LinearLayout) super.getDisplayableView();
			MicroActivity activity = ContextHolder.getActivity();
			if (graphicsMode == 1) {
				GlesView glesView = new GlesView(activity);
				glesView.setRenderer(renderer);
				glesView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
				renderer.setView(glesView);
				innerView = glesView;
			} else {
				CanvasView canvasView = new CanvasView(this, activity);
				if (graphicsMode == 2) {
					canvasView.setWillNotDraw(false);
				}
				canvasView.getHolder().setFormat(PixelFormat.RGBA_8888);
				innerView = canvasView;
			}
			ViewCallbacks callback = new ViewCallbacks(innerView);
			innerView.getHolder().addCallback(callback);
			innerView.setOnTouchListener(callback);
			innerView.setOnKeyListener(callback);
			innerView.setOnGenericMotionListener(callback);
			innerView.setFocusableInTouchMode(true);
			layout.addView(innerView);
			innerView.requestFocus();
		}
		return layout;
	}

	@Override
	public void clearDisplayableView() {
		super.clearDisplayableView();
		layout = null;
		innerView = null;
	}

	public void getVirtualScreenBounds(RectF out) {
		out.set(virtualScreen);
	}

	public void setFullScreenMode(boolean flag) {
		if (fullscreen == flag) {
			return;
		}
		fullscreen = flag;
		updateSize();
		softBar.notifyChanged();
		if (!visible) {
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SIZE_CHANGED, width, height));
		repaintInternal();
	}

	public boolean hasPointerEvents() {
		return touchInput;
	}

	public boolean hasPointerMotionEvents() {
		return touchInput;
	}

	public boolean hasRepeatEvents() {
		return true;
	}

	public boolean isDoubleBuffered() {
		return true;
	}

	@Override
	public int getWidth() {
		return width;
	}

	@Override
	public int getHeight() {
		return height;
	}

	protected abstract void paint(Graphics g);

	public final void repaint() {
		repaint(0, 0, width, height);
	}

	public final void repaint(int x, int y, int width, int height) {
		limitFps();
		boolean post;
		synchronized (paintEvent.clip) {
			post = paintEvent.invalidateClip(this, x, y, x + width, y + height) && !paintEvent.isPending;
			if (post) {
				paintEvent.isPending = true;
			}
		}
		if (post) {
			Display.postEvent(paintEvent);
		}
	}

	private void repaintInternal() {
		synchronized (paintEvent.clip) {
			paintEvent.invalidateClip(this, 0, 0, width, height);
		}
		Display.postEvent(paintEvent);
	}

	// GameCanvas
	protected void flushBuffer(Image image, int x, int y, int width, int height) {
		limitFps();
		if (width <= 0 || height <= 0 ||
				x + width < 0 || y + height < 0 ||
				x >= this.width || y >= this.height) {
			return;
		}
		synchronized (bufferLock) {
			if (Thread.holdsLock(paintEvent)) {
				offscreen.getSingleGraphics().flush(image, x, y, width, height);
				return;
			}
			offscreenCopy.getSingleGraphics().flush(image, x, y, width, height);
		}
		requestFlushToScreen();
	}

	// ExtendedImage
	public void flushBuffer(Image image, int x, int y) {
		limitFps();
		synchronized (bufferLock) {
			image.copyTo(offscreenCopy, x, y);
		}
		requestFlushToScreen();
	}

	private void limitFps() {
		if (fpsLimit <= 0) return;
		try {
			long millis = (1000 / fpsLimit) - (System.currentTimeMillis() - lastFrameTime);
			if (millis > 0) Thread.sleep(millis);
		} catch (InterruptedException e) {
			e.printStackTrace();
		}
		lastFrameTime = System.currentTimeMillis();
	}

	@SuppressLint("NewApi")
	private boolean repaintScreen() {
		Surface surface = this.surface;
		if (surface == null || !surface.isValid()) {
			return true;
		}
		try {
			synchronized (surfaceLock) {
				android.graphics.Canvas canvas = graphicsMode == 3 ?
						surface.lockHardwareCanvas() : surface.lockCanvas(null);
				if (canvas == null) {
					return true;
				}
				CanvasWrapper g = this.canvasWrapper;
				g.bind(canvas);
				g.clear(backgroundColor);
				synchronized (bufferLock) {
					g.drawImage(offscreenCopy, virtualScreen);
				}
				surface.unlockCanvasAndPost(canvas);
			}
			if (fpsCounter != null) {
				fpsCounter.increment();
			}
			if (parallelRedraw) uiHandler.removeMessages(0);
		} catch (Exception e) {
			Log.w(TAG, "repaintScreen: " + e);
		}
		return true;
	}

	/**
	 * After calling this method, an immediate redraw is guaranteed to occur,
	 * and the calling thread is blocked until it is completed.
	 */
	public final void serviceRepaints() {
		Display.getEventQueue().serviceRepaints(paintEvent);
	}

	@Override
	public boolean isShown() {
		return visible;
	}

	protected void showNotify() {
	}

	protected void hideNotify() {
	}

	protected void keyPressed(int keyCode) {
	}

	protected void keyRepeated(int keyCode) {
	}

	protected void keyReleased(int keyCode) {
	}

	public void pointerPressed(int pointer, float x, float y) {
		if (Display.isMultiTouchSupported()) {
			Display.setPointerNumber(pointer);
			pointerPressed(Math.round(x), Math.round(y));
			Display.resetPointerNumber();
		} else if (pointer == 0) {
			pointerPressed(Math.round(x), Math.round(y));
		}
	}

	public void pointerDragged(int pointer, float x, float y) {
		if (Display.isMultiTouchSupported()) {
			Display.setPointerNumber(pointer);
			pointerDragged(Math.round(x), Math.round(y));
			Display.resetPointerNumber();
		} else if (pointer == 0) {
			pointerDragged(Math.round(x), Math.round(y));
		}
	}

	public void pointerReleased(int pointer, float x, float y) {
		if (Display.isMultiTouchSupported()) {
			Display.setPointerNumber(pointer);
			pointerReleased(Math.round(x), Math.round(y));
			Display.resetPointerNumber();
		} else if (pointer == 0) {
			pointerReleased(Math.round(x), Math.round(y));
		}
	}

	protected void pointerPressed(int x, int y) {
	}

	protected void pointerDragged(int x, int y) {
	}

	protected void pointerReleased(int x, int y) {
	}

	void setInvisible() {
		this.visible = false;
	}

	public void doKeyPressed(int keyCode) {
		keyPressed(keyCode);
	}

	public void doKeyRepeated(int keyCode) {
		keyRepeated(keyCode);
	}

	public void doKeyReleased(int keyCode) {
		keyReleased(keyCode);
	}

	/**
	 * The picture on the screen, by OpenGL ES 2. 游典: the game's picture through 高清 (Scale3x) or the
	 * sharp-pixel shader, and on the sides (两边) the same picture blurred and dimmed: squeezed into a
	 * small texture (yd_blur), then spread over the screen (yd_backdrop).
	 */
	private class GLRenderer implements GLSurfaceView.Renderer {
		private final FloatBuffer vbo = ByteBuffer.allocateDirect(8 * 2 * 4)
				.order(ByteOrder.nativeOrder()).asFloatBuffer();
		/** The whole screen, the picture's middle part covering it (the backdrop's first pass). */
		private final FloatBuffer coverVbo = ByteBuffer.allocateDirect(8 * 2 * 4)
				.order(ByteOrder.nativeOrder()).asFloatBuffer();
		/** The whole screen, the small texture's whole (its second pass). */
		private final FloatBuffer fullVbo = ByteBuffer.allocateDirect(8 * 2 * 4)
				.order(ByteOrder.nativeOrder()).asFloatBuffer();
		private GLSurfaceView mView;
		private final int[] bgTextureId = new int[1];
		private final int[] smallTex = new int[1];
		private final int[] smallFbo = new int[1];
		private int smallW, smallH;
		private ShaderProgram program;
		private ShaderProgram blur, backdrop;
		/** 手机壳: flat colours and plain pictures, and the mask's three pictures (surface, left, right) uploaded. */
		private ShaderProgram colorProg, texProg;
		private final int[] maskTex = new int[3];
		private javax.microedition.shell.PhoneMask maskUp;
		private final FloatBuffer quadVbo = ByteBuffer.allocateDirect(8 * 2 * 4)
				.order(ByteOrder.nativeOrder()).asFloatBuffer();
		private volatile int winX, winY, winW = 1, winH = 1;
		private boolean isStarted;
		private int viewW = 1, viewH = 1;
		private volatile int picW = 1, picH = 1;
		private volatile float scaleX = 1, scaleY = 1;
		private volatile boolean sides;
		private float tw = 1, th = 1;

		{
			fullVbo.put(new float[]{-1, 1, 0, 1, -1, -1, 0, 0, 1, 1, 1, 1, 1, -1, 1, 0}).rewind();
		}

		@Override
		public void onSurfaceCreated(GL10 gl, EGLConfig config) {
			int c = Canvas.backgroundColor;
			glClearColor((c >> 16 & 0xff) / 255.0f, (c >> 8 & 0xff) / 255.0f, (c & 0xff) / 255.0f, 1.0f);
			glDisable(GL_BLEND);
			glDisable(GL_DEPTH_TEST);
			glDepthMask(false);
			smallTex[0] = smallFbo[0] = 0;
			maskTex[0] = maskTex[1] = maskTex[2] = 0; // a new context: the old ones are gone
			makePrograms();
			initTex();
			isStarted = true;
		}

		/** The game's program for 画面 (a shader the profile names wins), and the backdrop's two. */
		private void makePrograms() {
			for (ShaderProgram old : new ShaderProgram[]{program, blur, backdrop, colorProg, texProg}) {
				if (old != null && old.id > 0) glDeleteProgram(old.id);
			}
			if (shaderFilter != null) {
				program = new ShaderProgram(shaderFilter);
				if (shaderFilter.values != null && program.uSetting >= 0) {
					glUniform4fv(program.uSetting, 1, shaderFilter.values, 0);
				}
			} else {
				try {
					program = new ShaderProgram("shaders/simple.vsh",
							youdianLook == 0 ? "shaders/yd_hq.fsh" : "shaders/yd_sharp.fsh");
				} catch (RuntimeException e) {
					Log.w(TAG, "游典 shader: " + e);
					program = new ShaderProgram(null);
				}
			}
			blur = backdrop = null;
			try {
				blur = new ShaderProgram("shaders/simple.vsh", "shaders/yd_blur.fsh");
				backdrop = new ShaderProgram("shaders/simple.vsh", "shaders/yd_backdrop.fsh");
			} catch (RuntimeException e) {
				Log.w(TAG, "游典 backdrop: " + e);
				blur = backdrop = null;
			}
			colorProg = texProg = null;
			try {
				colorProg = new ShaderProgram("shaders/simple.vsh", "shaders/yd_color.fsh");
				texProg = new ShaderProgram("shaders/simple.vsh", "shaders/yd_tex.fsh");
			} catch (RuntimeException e) {
				Log.w(TAG, "游典 手机壳: " + e);
				colorProg = texProg = null;
			}
			uploadMask();
		}

		/** The 手机壳's pictures as textures (again when another mask was chosen). */
		private void uploadMask() {
			javax.microedition.shell.PhoneMask m = phoneMask;
			if (maskTex[0] != 0) {
				glDeleteTextures(3, maskTex, 0);
				maskTex[0] = maskTex[1] = maskTex[2] = 0;
			}
			maskUp = null;
			if (m == null) return;
			glGenTextures(3, maskTex, 0);
			Bitmap[] pics = {m.surface, m.left, m.right};
			for (int i = 0; i < 3; i++) {
				glBindTexture(GL_TEXTURE_2D, maskTex[i]);
				glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
				glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
				glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
				glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
				GLUtils.texImage2D(GL_TEXTURE_2D, 0, pics[i], 0);
			}
			glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			maskUp = m;
		}

		/** 画面 or 两边 changed: the programs made again. */
		void reload() {
			if (mView == null || !isStarted) return;
			mView.queueEvent(() -> {
				makePrograms();
				program.use();
				glUniform1i(program.uTextureUnit, 0);
			});
			requestRender();
		}

		@Override
		public void onSurfaceChanged(GL10 gl, int width, int height) {
			viewW = Math.max(1, width);
			viewH = Math.max(1, height);
			glViewport(0, 0, width, height);
			// The small texture: 64 pixels across, the screen's shape.
			if (smallFbo[0] != 0) {
				glDeleteFramebuffers(1, smallFbo, 0);
				glDeleteTextures(1, smallTex, 0);
				smallFbo[0] = smallTex[0] = 0;
			}
			smallW = 64;
			smallH = Math.max(8, Math.round(64f * viewH / viewW));
			glGenTextures(1, smallTex, 0);
			glBindTexture(GL_TEXTURE_2D, smallTex[0]);
			glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, smallW, smallH, 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			glGenFramebuffers(1, smallFbo, 0);
			glBindFramebuffer(GL_FRAMEBUFFER, smallFbo[0]);
			glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, smallTex[0], 0);
			if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
				Log.w(TAG, "游典 backdrop: no framebuffer");
				glDeleteFramebuffers(1, smallFbo, 0);
				smallFbo[0] = 0;
			}
			glBindFramebuffer(GL_FRAMEBUFFER, 0);
			glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			if (program.uPixelDelta >= 0) {
				program.use();
				glUniform2f(program.uPixelDelta, 1.0f / width, 1.0f / height);
			}
		}

		@Override
		public void onDrawFrame(GL10 gl) {
			glClear(GL_COLOR_BUFFER_BIT);
			Bitmap bitmap;
			glActiveTexture(GL_TEXTURE0);
			glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			synchronized (bufferLock) {
				bitmap = offscreenCopy.getBitmap();
				GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
			}
			float bw = bitmap.getWidth(), bh = bitmap.getHeight();
			if (sides && youdianBackdrop == 2 && maskUp != null && texProg != null) {
				drawPhone();
				glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			} else if (sides && youdianBackdrop == 0 && blur != null && smallFbo[0] != 0) {
				drawBackdrop(bw, bh);
				glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			}
			program.use();
			synchronized (vbo) {
				program.loadVbo(vbo, bw, bh);
			}
			if (program.uContent >= 0) glUniform2f(program.uContent, picW, picH);
			if (program.uOutScale >= 0) glUniform2f(program.uOutScale, scaleX, scaleY);
			glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
			if (fpsCounter != null) {
				fpsCounter.increment();
			}
		}

		/** The four corners l t r b of the screen, the picture's part u0 v0 – u1 v1 on them, turned as 旋转画面 says. */
		private void corners(FloatBuffer q, float l, float t, float r, float b, float u0, float v0, float u1, float v1) {
			if (youdianTurn == 1) { // the picture's right edge on top
				q.put(l).put(t).put(u1).put(v0);
				q.put(l).put(b).put(u0).put(v0);
				q.put(r).put(t).put(u1).put(v1);
				q.put(r).put(b).put(u0).put(v1);
			} else if (youdianTurn == 2) { // its left edge on top
				q.put(l).put(t).put(u0).put(v1);
				q.put(l).put(b).put(u1).put(v1);
				q.put(r).put(t).put(u0).put(v0);
				q.put(r).put(b).put(u1).put(v0);
			} else {
				q.put(l).put(t).put(u0).put(v0);
				q.put(l).put(b).put(u0).put(v1);
				q.put(r).put(t).put(u1).put(v0);
				q.put(r).put(b).put(u1).put(v1);
			}
		}

		/** A rectangle of the screen (pixels, from the top left) with [p], texture coordinates u0 v0 – u1 v1. */
		private void quad(ShaderProgram p, float x, float y, float w, float h, float u0, float v0, float u1, float v1) {
			float l = 2f * x / viewW - 1f, r = 2f * (x + w) / viewW - 1f;
			float t = 1f - 2f * y / viewH, b = 1f - 2f * (y + h) / viewH;
			quadVbo.rewind();
			quadVbo.put(l).put(t).put(u0).put(v0);
			quadVbo.put(l).put(b).put(u0).put(v1);
			quadVbo.put(r).put(t).put(u1).put(v0);
			quadVbo.put(r).put(b).put(u1).put(v1);
			p.loadVbo(quadVbo, 1, 1);
			glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
		}

		private void rect(float x, float y, float w, float h, int argb) {
			glUniform4f(colorProg.uColor, (argb >> 16 & 0xff) / 255f, (argb >> 8 & 0xff) / 255f, (argb & 0xff) / 255f, (argb >>> 24) / 255f);
			quad(colorProg, x, y, w, h, 0, 0, 1, 1);
		}

		/**
		 * 手机壳: the surface covering the screen, a shadow and the bezel (with its rim) round the game's
		 * picture, and each key group in the middle of its band, scaled whole to fit.
		 */
		private void drawPhone() {
			javax.microedition.shell.PhoneMask m = maskUp;
			int W = viewW, H = viewH;
			texProg.use();
			glUniform1i(texProg.uTextureUnit, 0);
			float sw = m.surface.getWidth(), sh = m.surface.getHeight();
			float k = Math.max(W / sw, H / sh), fu = W / (sw * k), fv = H / (sh * k);
			glBindTexture(GL_TEXTURE_2D, maskTex[0]);
			quad(texProg, 0, 0, W, H, (1 - fu) / 2, (1 - fv) / 2, (1 + fu) / 2, (1 + fv) / 2);
			float gx = winX, gy = winY, gw = winW, gh = winH;
			float b = Math.max(4, H * 0.022f);
			glEnable(GL_BLEND);
			colorProg.use();
			glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
			for (int i = 4; i >= 1; i--) {
				float e = b + b * 0.6f * i;
				rect(gx - e, gy - e, gw + 2 * e, gh + 2 * e, 0x1F000000);
			}
			rect(gx - b, gy - b, gw + 2 * b, gh + 2 * b, m.bezel | 0xFF000000);
			float r = Math.max(2, b / 6);
			int rim = m.rim | 0xFF000000;
			rect(gx - b, gy - b, gw + 2 * b, r, rim);
			rect(gx - b, gy + gh + b - r, gw + 2 * b, r, rim);
			rect(gx - b, gy - b, r, gh + 2 * b, rim);
			rect(gx + gw + b - r, gy - b, r, gh + 2 * b, rim);
			// The key groups: premultiplied pictures.
			glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
			texProg.use();
			float[][] bands = {{0, gx - b}, {gx + gw + b, W - (gx + gw + b)}};
			android.graphics.Bitmap[] groups = {m.left, m.right};
			for (int i = 0; i < 2; i++) {
				float bx = bands[i][0], bwid = bands[i][1];
				if (bwid < 24) continue;
				float pw = groups[i].getWidth(), ph = groups[i].getHeight();
				float s = Math.min(bwid * 0.86f / pw, H * 0.82f / ph);
				float w = pw * s, h = ph * s;
				glBindTexture(GL_TEXTURE_2D, maskTex[i + 1]);
				quad(texProg, bx + (bwid - w) / 2, (H - h) / 2, w, h, 0, 0, 1, 1);
			}
			glDisable(GL_BLEND);
		}

		/** The sides: the picture's middle, covering the screen, blurred small, then spread and dimmed. */
		private void drawBackdrop(float bw, float bh) {
			// The part of the picture that covers the screen with its shape kept.
			float u0 = 0, u1 = tw, v0 = 0, v1 = th;
			float picAspect = (float) picW / picH, viewAspect = (float) viewW / viewH;
			if (youdianTurn != 0) viewAspect = 1 / viewAspect; // in the picture's own directions
			if (viewAspect > picAspect) {
				float r = picAspect / viewAspect;
				v0 = th * (0.5f - r / 2);
				v1 = th * (0.5f + r / 2);
			} else {
				float r = viewAspect / picAspect;
				u0 = tw * (0.5f - r / 2);
				u1 = tw * (0.5f + r / 2);
			}
			coverVbo.rewind();
			corners(coverVbo, -1, 1, 1, -1, u0, v0, u1, v1);
			glBindFramebuffer(GL_FRAMEBUFFER, smallFbo[0]);
			glViewport(0, 0, smallW, smallH);
			blur.use();
			glUniform1i(blur.uTextureUnit, 0);
			blur.loadVbo(coverVbo, bw, bh);
			// Taps a fifth of a small pixel's footprint apart: 25 of them cover it.
			glUniform2f(blur.uStep, (u1 - u0) / smallW / 5f * 1.6f, (v1 - v0) / smallH / 5f * 1.6f);
			glUniform2f(blur.uMax, tw - 0.5f / bw, th - 0.5f / bh);
			glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
			glBindFramebuffer(GL_FRAMEBUFFER, 0);
			glViewport(0, 0, viewW, viewH);
			backdrop.use();
			glBindTexture(GL_TEXTURE_2D, smallTex[0]);
			glUniform1i(backdrop.uTextureUnit, 0);
			fullVbo.rewind();
			backdrop.loadVbo(fullVbo, smallW, smallH);
			glUniform2f(backdrop.uStep, 1f / smallW, 1f / smallH);
			glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
		}

		private void initTex() {
			glGenTextures(1, bgTextureId, 0);
			glActiveTexture(GL_TEXTURE0);
			glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			// 游典's shaders take the texels themselves (and blend at the seams): linear for all of them.
			int f = filter || shaderFilter == null ? GL_LINEAR : GL_NEAREST;
			glTexParameteri(GLES20.GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, f);
			glTexParameteri(GLES20.GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, f);
			glTexParameteri(GLES20.GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GLES20.GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

			program.use();
			glUniform1i(program.uTextureUnit, 0);
		}

		/** Where the game's picture is on the screen, in pixels. */
		void setWindow(int x, int y, int w, int h) {
			winX = x;
			winY = y;
			winW = Math.max(1, w);
			winH = Math.max(1, h);
		}

		/** The game's picture: its size, screen pixels per game pixel, and whether it leaves sides. */
		void setPicture(int w, int h, float sx, float sy, boolean sides) {
			picW = Math.max(1, w);
			picH = Math.max(1, h);
			scaleX = sx;
			scaleY = sy;
			this.sides = sides;
		}

		public void updateSize(float gl, float gt, float gr, float gb, float th, float tw) {
			synchronized (vbo) {
				FloatBuffer vertex_bg = vbo;
				vertex_bg.rewind();
				corners(vertex_bg, gl, gt, gr, gb, 0, 0, tw, th);
				this.tw = tw;
				this.th = th;
			}
			if (isStarted) requestRender();
		}

		public void requestRender() {
			mView.requestRender();
		}

		public void setView(GLSurfaceView mView) {
			this.mView = mView;
		}

		public void stop() {
			isStarted = false;
			mView.onPause();
		}

		public void start() {
			mView.onResume();
		}

	}

	private class PaintEvent extends Event implements EventFilter {
		final Rect clip = new Rect();

		boolean isPending;

		private int enqueued = 0;

		@Override
		public synchronized void process() {
			if (!visible) {
				return;
			}
			int l, t, r, b;
			synchronized (clip) {
				isPending = false;
				l = clip.left;
				t = clip.top;
				r = clip.right;
				b = clip.bottom;
				clip.setEmpty();
			}
			if (l >= r || t >= b) {
				return;
			}
			Graphics g = offscreen.getSingleGraphics();
			g.reset(l, t, r, b);
			try {
				paint(g);
			} catch (Throwable e) {
				Log.e(TAG, "Error in paint()", e);
			}
			synchronized (bufferLock) {
				offscreen.copyTo(offscreenCopy);
			}
			if (!inPlayer && (surface == null || !surface.isValid())) {
				return;
			}
			requestFlushToScreen();
		}

		@Override
		public void recycle() {
		}

		@Override
		public void enterQueue() {
			enqueued++;
		}

		@Override
		public void leaveQueue() {
			enqueued--;
		}

		/**
		 * The queue should contain no more than two repaint events
		 * <p>
		 * One won't be smooth enough, and if you add more than two,
		 * then how to determine exactly how many of them need to be added?
		 */
		@Override
		public boolean placeableAfter(Event event) {
			return event != this;
		}

		@Override
		public boolean accept(Event event) {
			return event == this;
		}

		private boolean invalidateClip(Canvas canvas, int l, int t, int r, int b) {
			boolean empty = clip.left >= clip.right || clip.top >= clip.bottom;
			if (empty) {
				clip.left = l;
				clip.top = t;
				clip.right = r;
				clip.bottom = b;
			} else {
				if (clip.left > l) clip.left = l;
				if (clip.top > t) clip.top = t;
				if (clip.right < r) clip.right = r;
				if (clip.bottom < b) clip.bottom = b;
			}
			if (clip.left < 0) clip.left = 0;
			if (clip.top < 0) clip.top = 0;
			if (clip.right > width) clip.right = width;
			if (clip.bottom > height) clip.bottom = height;
			return empty;
		}
	}

	private class ViewCallbacks implements View.OnTouchListener, SurfaceHolder.Callback,
			View.OnKeyListener, View.OnGenericMotionListener {
		private final View mView;
		OverlayView overlayView;

		public ViewCallbacks(View view) {
			mView = view;
			overlayView = ContextHolder.getActivity().binding.overlayView;
		}

		@Override
		public boolean onKey(View v, int keyCode, KeyEvent event) {
			switch (event.getAction()) {
				case KeyEvent.ACTION_DOWN:
					return onKeyDown(keyCode, event);
				case KeyEvent.ACTION_UP:
					return onKeyUp(keyCode, event);
				case KeyEvent.ACTION_MULTIPLE:
					if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
						String characters = event.getCharacters();
						for (int i = 0; i < characters.length(); i++) {
							int cp = characters.codePointAt(i);
							postKeyPressed(cp);
							postKeyReleased(cp);
						}
						return true;
					} else {
						return onKeyDown(keyCode, event);
					}
			}
			return false;
		}

		public boolean onKeyDown(int keyCode, KeyEvent event) {
			keyCode = KeyMapper.convertAndroidKeyCode(keyCode, event);
			if (keyCode == 0) {
				return false;
			}
			if (event.getRepeatCount() == 0) {
				if (overlay == null || !overlay.keyPressed(keyCode)) {
					postKeyPressed(keyCode);
				}
			} else {
				if (overlay == null || !overlay.keyRepeated(keyCode)) {
					postKeyRepeated(keyCode);
				}
			}
			return true;
		}

		public boolean onKeyUp(int keyCode, KeyEvent event) {
			int midpKeyCode = KeyMapper.convertAndroidKeyCode(keyCode, event);
			if (midpKeyCode == 0) {
				return false;
			}
			if (overlay == null || !overlay.keyReleased(midpKeyCode)) {
				postKeyReleased(midpKeyCode);
			}
			return true;
		}

		@Override
		@SuppressLint("ClickableViewAccessibility")
		public boolean onTouch(View v, MotionEvent event) {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN:
					if (overlay != null) {
						overlay.show();
					}
				case MotionEvent.ACTION_POINTER_DOWN:
					int index = event.getActionIndex();
					int id = event.getPointerId(index);
					float x = event.getX(index);
					float y = event.getY(index);
					if (overlay != null) {
						overlay.pointerPressed(id, x, y);
					}
					if (touchInput && virtualScreen.contains(x, y)) {
						int cX = Math.round(convertPointerX(x, y));
						int cY = Math.round(convertPointerY(x, y));
						if (id < 20) {
							lastPointerPos[id][0] = cX;
							lastPointerPos[id][1] = cY;
						}
						Display.postEvent(CanvasEvent.getInstance(Canvas.this,
								CanvasEvent.POINTER_PRESSED,
								id,
								cX,
								cY));
					}
					break;
				case MotionEvent.ACTION_MOVE:
					int pointerCount = event.getPointerCount();
					int historySize = event.getHistorySize();
					for (int h = 0; h < historySize; h++) {
						for (int p = 0; p < pointerCount; p++) {
							id = event.getPointerId(p);
							x = event.getHistoricalX(p, h);
							y = event.getHistoricalY(p, h);
							if (overlay != null) {
								overlay.pointerDragged(id, x, y);
							}
							if (touchInput && virtualScreen.contains(x, y)) {
								int cX = Math.round(convertPointerX(x, y));
								int cY = Math.round(convertPointerY(x, y));
								if (id < 20) {
									int oX = lastPointerPos[id][0];
									int oY = lastPointerPos[id][1];
									if (oX == cX && oY == cY) {
										continue;
									}
									lastPointerPos[id][0] = cX;
									lastPointerPos[id][1] = cY;
								}
								Display.postEvent(CanvasEvent.getInstance(Canvas.this,
										CanvasEvent.POINTER_DRAGGED,
										id,
										cX,
										cY));
							}
						}
					}
					for (int p = 0; p < pointerCount; p++) {
						id = event.getPointerId(p);
						x = event.getX(p);
						y = event.getY(p);
						if (overlay != null) {
							overlay.pointerDragged(id, x, y);
						}
						if (touchInput && virtualScreen.contains(x, y)) {
							int cX = Math.round(convertPointerX(x, y));
							int cY = Math.round(convertPointerY(x, y));
							if (id < 20) {
								int oX = lastPointerPos[id][0];
								int oY = lastPointerPos[id][1];
								if (oX == cX && oY == cY) {
									continue;
								}
								lastPointerPos[id][0] = cX;
								lastPointerPos[id][1] = cY;
							}
							Display.postEvent(CanvasEvent.getInstance(Canvas.this,
									CanvasEvent.POINTER_DRAGGED,
									id,
									cX,
									cY));
						}
					}
					break;
				case MotionEvent.ACTION_UP:
					if (overlay != null) {
						overlay.hide();
					}
				case MotionEvent.ACTION_POINTER_UP:
					index = event.getActionIndex();
					id = event.getPointerId(index);
					x = event.getX(index);
					y = event.getY(index);
					if (overlay != null) {
						overlay.pointerReleased(id, x, y);
					}
					if (touchInput && virtualScreen.contains(x, y)) {
						int cX = Math.round(convertPointerX(x, y));
						int cY = Math.round(convertPointerY(x, y));
						lastPointerPos[id][0] = cX;
						lastPointerPos[id][1] = cY;
						Display.postEvent(CanvasEvent.getInstance(Canvas.this,
								CanvasEvent.POINTER_RELEASED,
								id,
								cX,
								cY));
					}
					break;
				case MotionEvent.ACTION_CANCEL:
					if (overlay != null) {
						overlay.cancel();
					}
					break;
				default:
					return false;
			}
			return true;
		}

		@Override
		public boolean onGenericMotion(View view, MotionEvent motionEvent) {
			return handleGamepadMotionEvent(motionEvent);
		}

		@Override
		public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int newWidth, int newHeight) {
			if (displayWidth > displayHeight) {
				if (newWidth < newHeight) {
					softBar.closeMenu();
				}
			} else if (newWidth > newHeight) {
				softBar.closeMenu();
			}
			displayWidth = newWidth;
			displayHeight = newHeight;
			if (checkSizeChanged() || !sizeChangedCalled) {
				Display.postEvent(CanvasEvent.getInstance(Canvas.this,
						CanvasEvent.SIZE_CHANGED,
						width,
						height));
				repaintInternal();
				sizeChangedCalled = true;
			}
		}

		@Override
		public void surfaceCreated(@NonNull SurfaceHolder holder) {
			if (renderer != null) {
				renderer.start();
			}
			surface = holder.getSurface();
			Display.postEvent(CanvasEvent.getInstance(Canvas.this, CanvasEvent.SHOW_NOTIFY));
			repaintInternal();
			if (showFps) {
				fpsCounter = new FpsCounter(overlayView);
				overlayView.addLayer(fpsCounter);
			}
			overlayView.addLayer(softBar, 0);
			overlayView.setVisibility(true);
			overlay = ContextHolder.getVk();
			if (overlay != null) {
				overlay.setTarget(Canvas.this);
			}
		}

		@Override
		public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
			if (renderer != null) {
				renderer.stop();
			}
			synchronized (surfaceLock) {
				surface = null;
			}
			Display.postEvent(CanvasEvent.getInstance(Canvas.this, CanvasEvent.HIDE_NOTIFY));
			if (fpsCounter != null) {
				fpsCounter.stop();
				overlayView.removeLayer(fpsCounter);
				fpsCounter = null;
			}
			overlayView.removeLayer(softBar);
			softBar.closeMenu();
			overlayView.setVisibility(false);
			if (overlay != null) {
				overlay.setTarget(null);
				overlay.cancel();
				overlay = null;
			}
		}

	}

	/**
	 * 游典: inside 游典's own player (a libretro core to it, youdian/libretro): no view and no surface here, the
	 * finished picture is taken by {@link #takeFrame} and drawn by the player, with its masks and filters.
	 */
	private static volatile boolean inPlayer;
	private int frameMade, frameTaken;

	public static void setInPlayer(boolean on) {
		inPlayer = on;
	}

	/** On the player's screen now: what a surface appearing does. */
	public void attachInPlayer() {
		updateSize();
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SHOW_NOTIFY));
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SIZE_CHANGED, width, height));
		sizeChangedCalled = true;
		repaintInternal();
		OverlayView view = ContextHolder.getActivity().binding.overlayView;
		view.addLayer(softBar, 0);
		view.setVisibility(true);
	}

	/** Back from a state (即时存档), as it was shown: nothing told, its last picture up at once, then asked to paint. */
	public void attachRestored() {
		updateSize();
		OverlayView view = ContextHolder.getActivity().binding.overlayView;
		view.addLayer(softBar, 0);
		view.setVisibility(true);
		synchronized (bufferLock) {
			frameMade++;
		}
		repaintInternal();
	}

	/** Off the screen for a state: the game it was isn't there any more, and nothing is told. */
	public void detachRestored() {
		OverlayView view = ContextHolder.getActivity().binding.overlayView;
		view.removeLayer(softBar);
	}

	/** The canvas took another size while shown: the game told. */
	public void sizeChanged() {
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SIZE_CHANGED, width, height));
		repaintInternal();
	}

	/** A finger on the player's picture, in thousandths of it as shown (turned as 旋转画面 says). */
	public void playerTouch(int px, int py, boolean down, boolean was) {
		if (!touchInput) return;
		float a = px / 1000f, b = py / 1000f;
		float x = youdianTurn == 1 ? 1 - b : youdianTurn == 2 ? b : a;
		float y = youdianTurn == 1 ? a : youdianTurn == 2 ? 1 - a : b;
		int cx = Math.min(width - 1, Math.round(x * width)), cy = Math.min(height - 1, Math.round(y * height));
		if (down && was && Math.abs(cx - lastPointerPos[0][0]) < 2 && Math.abs(cy - lastPointerPos[0][1]) < 2) return;
		if (!down) {
			cx = lastPointerPos[0][0];
			cy = lastPointerPos[0][1];
		}
		lastPointerPos[0][0] = cx;
		lastPointerPos[0][1] = cy;
		Display.postEvent(CanvasEvent.getInstance(this, !down ? CanvasEvent.POINTER_RELEASED
				: was ? CanvasEvent.POINTER_DRAGGED : CanvasEvent.POINTER_PRESSED, 0, cx, cy));
	}

	public void postHide() {
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.HIDE_NOTIFY));
	}

	public void postShow() {
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SHOW_NOTIFY));
		repaintInternal();
	}

	public void detachInPlayer() {
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.HIDE_NOTIFY));
		OverlayView view = ContextHolder.getActivity().binding.overlayView;
		view.removeLayer(softBar);
		softBar.closeMenu();
	}

	/**
	 * The picture, when a new one was finished since the last call (or [any]): its pixels (RGBA, the whole
	 * bitmap) into [out] and its size into [size] (width, height, the bitmap's width); false for none.
	 */
	public boolean takeFrame(java.nio.ByteBuffer out, int[] size, boolean any) {
		synchronized (bufferLock) {
			if (offscreenCopy == null || (frameMade == frameTaken && !any)) return false;
			frameTaken = frameMade;
			Bitmap b = offscreenCopy.getBitmap();
			if (b.getRowBytes() != b.getWidth() * 4 || b.getByteCount() > out.capacity()) return false;
			out.rewind();
			b.copyPixelsToBuffer(out);
			size[0] = Math.min(width, b.getWidth());
			size[1] = Math.min(height, b.getHeight());
			size[2] = b.getWidth();
			size[3] = youdianTurn;
			return true;
		}
	}

	private void requestFlushToScreen() {
		if (inPlayer) {
			frameMade++;
			return;
		}
		if (graphicsMode == 1) {
			if (innerView != null) {
				renderer.requestRender();
			}
		} else if (graphicsMode == 2) {
			if (innerView != null) {
				innerView.postInvalidate();
			}
		} else if (!parallelRedraw) {
			repaintScreen();
		} else if (!uiHandler.hasMessages(0)) {
			uiHandler.sendEmptyMessage(0);
		}
	}

	private class SoftBar extends AbstractSoftKeysBar implements Layer {
		private final OverlayView overlayView;
		private final float padding;
		private final int textColor;
		private final int bgColor;
		private final RectF bounds = new RectF();

		private String leftLabel;
		private String rightLabel;
		private float textScale = 1.0f;

		private SoftBar() {
			super(Canvas.this, false);
			MicroActivity activity = ContextHolder.getActivity();
			this.overlayView = activity.binding.overlayView;
			DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
			padding = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5, metrics);
			textColor = R.color.accent;
			bgColor = R.color.background;
			notifyChanged();
		}

		private void showPopup() {
			PopupWindow popup = prepareMenu(fullscreen ? 0 : 1);
			popup.setWidth(Math.min(displayWidth, displayHeight) / 2);
			popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
			int x = (int) (displayWidth - bounds.right);
			int y = (int) (displayHeight - bounds.top);
			popup.showAtLocation(overlayView, Gravity.RIGHT | Gravity.BOTTOM, x, y);
		}

		@Override
		protected void onCommandsChanged() {
			super.onCommandsChanged();
			if (!fullscreen) {
				int size = commands.size();
				switch (size) {
					case 0:
						break;
					case 1:
						leftLabel = commands.get(0).getAndroidLabel();
						rightLabel = null;
						break;
					case 2:
						leftLabel = commands.get(1).getAndroidLabel();
						rightLabel = commands.get(0).getAndroidLabel();
						break;
					default:
						leftLabel = R.string.cmd_menu;
						rightLabel = commands.get(0).getAndroidLabel();
				}
			}
			overlayView.postInvalidate();
		}

		private boolean fireLeftSoft() {
			int size = commands.size();
			if (size == 0) {
				return false;
			}
			if (fullscreen) {
				if (listener != null) {
					showPopup();
					return true;
				}
				return false;
			}
			if (size > 2) {
				showPopup();
				return true;
			}
			if (listener != null) {
				fireCommandAction(commands.get(size > 1 ? 1 : 0));
			}
			return true;
		}

		private boolean fireRightSoft() {
			int size = commands.size();
			if (size == 0) {
				return false;
			}
			if (fullscreen) {
				if (size == 1) {
					return false;
				}
				if (listener != null) {
					showPopup();
					return true;
				}
				return false;
			}
			if (listener != null) {
				fireCommandAction(commands.get(0));
			}
			return true;
		}

		@Override
		public void paint(CanvasWrapper g) {
			if (bounds.isEmpty() || commands.size() == 0) {
				return;
			}
			g.setFillColor(bgColor);
			g.fillRect(bounds);

			if (leftLabel == null) {
				return;
			}
			g.setTextAlign(Paint.Align.LEFT);
			g.setTextScale(textScale);
			g.setTextColor(textColor);
			float y = bounds.centerY();
			g.drawString(leftLabel, bounds.left + padding * textScale, y);
			if (rightLabel != null) {
				g.setTextAlign(Paint.Align.RIGHT);
				g.drawString(rightLabel, bounds.right - padding * textScale, y);
			}

			g.setTextAlign(Paint.Align.CENTER);
			g.setTextScale(1.0f);
		}

		public void resize() {
			float left;
			float right;
			float bottom;
			VirtualKeyboard vk = ContextHolder.getVk();
			if (vk != null && vk.isPhone()) {
				float vkTop = displayHeight - vk.getPhoneKeyboardHeight(displayWidth, displayHeight) - 1;
				if (onWidth < displayWidth / 2.0f || onWidth > displayWidth) {
					textScale = 1.0f;
					left = 0;
					right = displayWidth;
					bottom = vkTop;
				} else {
					textScale = (float) onWidth / displayWidth;
					canvasWrapper.setTextScale(textScale);
					left = onX;
					right = onX + onWidth;
					bottom = onY + onHeight;
					if (bottom > vkTop) {
						bottom = vkTop;
					}
				}
			} else {
				float width = onWidth;
				float minSide = Math.min(displayWidth, displayHeight);
				if (width <= minSide) {
					textScale = width / minSide;
					canvasWrapper.setTextScale(textScale);
					left = onX;
				} else {
					left = (onX + onWidth) / 2.0f - minSide / 2.0f;
					if (left + minSide > displayWidth) {
						left = displayWidth / 2.0f - minSide / 2.0f;
					}
					width = minSide;
				}
				bottom = onY + onHeight;
				right = left + width;
				if (bottom > displayHeight) {
					bottom = displayHeight;
				}
			}
			float top = fullscreen ? bottom : bottom - canvasWrapper.getTextHeight();
			bounds.set(left, top, right, bottom);
			canvasWrapper.setTextScale(1.0f);
		}
	}
}
