/*
 *  Copyright 2020 Yury Kharchenko
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package ru.playsoftware.j2meloader.config;

import android.util.SparseIntArray;

import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;

import java.io.File;

import javax.microedition.lcdui.keyboard.VirtualKeyboard;
import javax.microedition.util.ContextHolder;

import ru.playsoftware.j2meloader.util.SparseIntArrayAdapter;

public class ProfileModel {
	public static final int VERSION = 3;
	/** True if this is a new profile (not yet saved to file) */
	public final transient boolean isNew;

	public transient File dir;

	@SerializedName("Version")
	public int version;

	@SerializedName("ScreenWidth")
	public int screenWidth;

	@SerializedName("ScreenHeight")
	public int screenHeight;

	@SerializedName("ScreenBackgroundColor")
	public int screenBackgroundColor;

	@SerializedName("ScreenScaleRatio")
	public int screenScaleRatio;

	@SerializedName("Orientation")
	public int orientation;

	@SerializedName("ScreenScaleToFit")
	public boolean screenScaleToFit;

	@SerializedName("ScreenKeepAspectRatio")
	public boolean screenKeepAspectRatio;

	@SerializedName("ScreenScaleType")
	public int screenScaleType;

	@SerializedName("ScreenGravity")
	public int screenGravity;

	@SerializedName("ScreenFilter")
	public boolean screenFilter;

	@SerializedName("ImmediateMode")
	public boolean immediateMode;

	@SerializedName("HwAcceleration")
	public boolean hwAcceleration;

	@SerializedName("GraphicsMode")
	public int graphicsMode;

	@SerializedName("M3GForceDisableLighting")
	public boolean m3gForceDisableLighting;

	@SerializedName("Shader")
	public ShaderInfo shader;

	/** 游典: the size isn't known yet: the first run watches what size the game draws at (SizeProbe). */
	@SerializedName("YoudianSizeAuto")
	public boolean youdianSizeAuto;

	/** 游典: whether the game is one of a screen lying down has been looked at (SizeGuess), or the member chose the size. */
	@SerializedName("YoudianCodeLooked")
	public boolean youdianSizeLooked;

	/** 游典: that it looks like a 320 × 240 game, kept at 240 × 320 for its 即时存档, has been said. */
	@SerializedName("YoudianWideSaid")
	public boolean youdianWideSaid;

	/** 游典's 画面: 0 高清 (edges smoothed), 1 像素 (sharp, fills the screen), 2 整数倍 (whole multiples). */
	@SerializedName("YoudianLook")
	public int youdianLook;

	/** 游典's 两边: 0 the picture blurred behind it, 1 black, 2 a 手机壳 mask ({@link #youdianMask}). */
	@SerializedName("YoudianBackdrop")
	public int youdianBackdrop;

	/** 游典's buttons changed for this game (KeyLayout's names → phone keys); null: none. */
	@SerializedName("YoudianKeys")
	public java.util.Map<String, Integer> youdianKeys;

	/** In 游典's player: the D-pad as the number keys 2 4 6 8 instead of the arrows. */
	@SerializedName("YoudianNumbers")
	public boolean youdianNumbers;

	/** 游典's soft key codes: 0 as found in the game ({@link #youdianSoftFound}), 1 Nokia's -6 / -7, 2 Motorola's -21 / -22. */
	@SerializedName("YoudianSoft")
	public int youdianSoft;

	/** What KeyLayout.motorolaSoftKeys told of the game: 0 not looked yet, 1 Nokia's, 2 Motorola's. */
	@SerializedName("YoudianSoftFound")
	public int youdianSoftFound;

	/** 游典's 旋转画面: 0 no, 1 / 2 the picture turned left / right (Canvas.youdianTurn), the D-pad with it. */
	@SerializedName("YoudianTurn")
	public int youdianTurn;

	/** Whether the game draws lying down was looked at (SizeProbe.turn) or set by the member: not looked again. */
	@SerializedName("YoudianTurnKnown")
	public boolean youdianTurnKnown;

	/** 游典's 方向键转向: 0 by itself ({@link #youdianArrowsFound}, else with the picture), 1 not, 2 / 3 turned left / right. */
	@SerializedName("YoudianArrows")
	public int youdianArrows;

	/** KeyLayout.arrowsFound of the game: 0 not looked yet, 1 nothing known, 2 / 3 its arrows lie turned left / right. */
	@SerializedName("YoudianArrowsFound")
	public int youdianArrowsFound;

	/** The way the arrows are turned (as {@link #youdianTurn}): the picture's, unless the game or the member has them another. */
	public int arrowTurn() {
		if (youdianArrows > 0) return youdianArrows - 1;
		return youdianArrowsFound > 1 ? youdianArrowsFound - 1 : youdianTurn;
	}

	/** The line of what the buttons press was shown on the game's first run. */
	@SerializedName("YoudianKeysShown")
	public boolean youdianKeysShown;

	/** 游典's 手机壳: the mask pack's folder, when 两边 is 2. */
	@SerializedName("YoudianMask")
	public String youdianMask;

	@SerializedName("ParallelRedrawScreen")
	public boolean parallelRedrawScreen;

	@SerializedName("ShowFps")
	public boolean showFps;

	@SerializedName("FpsLimit")
	public int fpsLimit;

	@SerializedName("ForceFullscreen")
	public boolean forceFullscreen;

	@SerializedName("FontSizeSmall")
	public int fontSizeSmall;

	@SerializedName("FontSizeMedium")
	public int fontSizeMedium;

	@SerializedName("FontSizeLarge")
	public int fontSizeLarge;

	@SerializedName("FontApplyDimensions")
	public boolean fontApplyDimensions;

	@SerializedName("FontAntiAlias")
	public boolean fontAA;

	@SerializedName("TouchInput")
	public boolean touchInput;

	@SerializedName("ShowKeyboard")
	public boolean showKeyboard;

	@SerializedName("VirtualKeyboardType")
	public int vkType;

	@SerializedName("ButtonShape")
	public int vkButtonShape;

	@SerializedName("VirtualKeyboardAlpha")
	public int vkAlpha;

	@SerializedName("VirtualKeyboardForceOpacity")
	public boolean vkForceOpacity;

	@SerializedName("VirtualKeyboardFeedback")
	public boolean vkFeedback;

	@SerializedName("VirtualKeyboardDelay")
	public int vkHideDelay;

	@SerializedName("VirtualKeyboardColorBackground")
	public int vkBgColor;

	@SerializedName("VirtualKeyboardColorBackgroundSelected")
	public int vkBgColorSelected;

	@SerializedName("VirtualKeyboardColorForeground")
	public int vkFgColor;

	@SerializedName("VirtualKeyboardColorForegroundSelected")
	public int vkFgColorSelected;

	@SerializedName("VirtualKeyboardColorOutline")
	public int vkOutlineColor;

	@SerializedName("Layout")
	public int keyCodesLayout;

	@JsonAdapter(SparseIntArrayAdapter.class)
	@SerializedName("KeyCodeMap")
	public SparseIntArray keyCodeMap;

	@JsonAdapter(SparseIntArrayAdapter.class)
	@SerializedName("KeyMappings")
	public SparseIntArray keyMappings;

	@SerializedName("SoundBank")
	public String soundBank;

	@SerializedName("SystemProperties")
	public String systemProperties;

	@SerializedName("DisablePause")
	public boolean disablePause;

	@SuppressWarnings("unused") // Gson uses default constructor if present
	public ProfileModel() {
		isNew = false;
	}

	public ProfileModel(File dir) {
		this.dir = dir;
		isNew = true;
		version = VERSION;
		screenWidth = 240;
		screenHeight = 320;
		screenBackgroundColor = 0xD0D0D0;
		screenScaleType = 1;
		screenGravity = 1;
		screenScaleRatio = 100;
		screenScaleToFit = true;
		screenKeepAspectRatio = true;
		graphicsMode = 1;

		fontSizeSmall = 18;
		fontSizeMedium = 22;
		fontSizeLarge = 26;
		fontAA = true;

		showKeyboard = true;
		touchInput = true;

		vkButtonShape = VirtualKeyboard.ROUND_RECT_SHAPE;
		vkAlpha = 64;

		vkBgColor = 0xD0D0D0;
		vkFgColor = 0x000080;
		vkBgColorSelected = 0x000080;
		vkFgColorSelected = 0xFFFFFF;
		vkOutlineColor = 0xFFFFFF;
		systemProperties = ContextHolder.getAssetAsString("defaults/system.props");
	}
}
