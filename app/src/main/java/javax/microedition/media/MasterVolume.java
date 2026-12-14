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

package javax.microedition.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** 游典's player's volume (and its silence while its menu is up) over whatever volume a game gives its sounds. */
public final class MasterVolume {
	/** A sound that takes its volume again when the master changes. */
	public interface Sound {
		void applyVolume();
	}

	private static volatile float level = 1;
	private static final Set<Sound> sounds = Collections.newSetFromMap(new WeakHashMap<>());

	private MasterVolume() {
	}

	public static float get() {
		return level;
	}

	public static void add(Sound s) {
		synchronized (sounds) {
			sounds.add(s);
		}
	}

	public static void set(float v) {
		v = Math.max(0, Math.min(1, v));
		if (v == level) return;
		level = v;
		ArrayList<Sound> now;
		synchronized (sounds) {
			now = new ArrayList<>(sounds);
		}
		for (Sound s : now) {
			try {
				s.applyVolume();
			} catch (Throwable ignored) { // one closed meanwhile
			}
		}
	}
}
