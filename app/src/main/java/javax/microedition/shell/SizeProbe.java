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

import java.util.HashMap;
import java.util.Map;

/**
 * 游典: the screen size a game was made for, told by how it draws. Most Java games have their phone's
 * size written in: they clear the screen with fillRect(0, 0, W, H), reset the clip to setClip(0, 0, W, H)
 * and draw a full-screen buffer at 0, 0 — whatever size the canvas has. A game that follows the canvas
 * draws at the canvas's size, and then nothing changes.
 *
 * Watched only on a game's first run (its size not from its manifest or file name), on the screen's own
 * buffers; MicroActivity reads it a few seconds in.
 */
public final class SizeProbe {
	private static volatile boolean active;
	private static final Map<Long, int[]> hits = new HashMap<>();
	private static int total;

	private SizeProbe() {
	}

	public static void start() {
		synchronized (hits) {
			hits.clear();
			total = 0;
		}
		active = true;
	}

	public static void stop() {
		active = false;
	}

	public static boolean isActive() {
		return active;
	}

	/** A full-screen-looking draw at 0, 0 of w × h on the screen's buffer. */
	public static void hit(int w, int h) {
		if (!active || w < 96 || h < 64 || w > 1024 || h > 1024) return;
		long k = ((long) w << 32) | h;
		synchronized (hits) {
			int[] c = hits.get(k);
			if (c == null) hits.put(k, c = new int[]{w, h, 0});
			c[2]++;
			total++;
		}
	}

	public static int total() {
		synchronized (hits) {
			return total;
		}
	}

	// —— lying down: a landscape game of a portrait phone held on its side draws nearly all its pictures turned ——

	private static volatile boolean turning;
	private static int plain, right, left;

	public static void startTurn() {
		synchronized (hits) {
			plain = right = left = 0;
		}
		turning = true;
	}

	public static void stopTurn() {
		turning = false;
	}

	/** A picture drawn with one of Sprite's transforms (0 as it is; 4–7 a quarter turned), or words (0: they can't be turned). */
	public static void drawn(int transform) {
		if (!turning) return;
		synchronized (hits) {
			if (transform == 5 || transform == 7) right++; // ROT90, MIRROR_ROT90
			else if (transform == 6 || transform == 4) left++; // ROT270, MIRROR_ROT270
			else plain++;
		}
	}

	/**
	 * Canvas.youdianTurn for what was drawn since {@link #startTurn}: 1 / 2 a good part of it turned right / left
	 * and next to none the other way, 0 not, -1 too little to tell. An upright game turns none (seven looked at,
	 * 0 of some 5000 pictures); CS抗日 a quarter in its story, its menus and play most. One that turns a ship or a
	 * ball turns it both ways.
	 */
	public static int turn() {
		synchronized (hits) {
			int all = plain + right + left;
			if (all < 120) return -1;
			return right > all * 0.25f && left < right * 0.1f ? 1 : left > all * 0.25f && right < left * 0.1f ? 2 : 0;
		}
	}

	public static String turnSaid() {
		return plain + " plain, " + right + " right, " + left + " left";
	}

	/** The size most of those draws had, when it's most of them; else null. */
	public static int[] dominant() {
		synchronized (hits) {
			int[] best = null;
			for (int[] c : hits.values()) {
				if (best == null || c[2] > best[2] || (c[2] == best[2] && c[0] * c[1] > best[0] * best[1])) best = c;
			}
			if (best == null || best[2] * 2 < total) return null;
			return new int[]{best[0], best[1]};
		}
	}
}
