/*
 * 游典: 即时存档 for Java games. Licensed under the Apache License, Version 2.0.
 */
package javax.microedition.shell.freeze;

import java.lang.reflect.Constructor;

/** Objects of the game's classes made without its constructors, which would play their part again (youdian/freeze). */
final class Maker {
	static {
		System.loadLibrary("youdian_freeze");
	}

	private Maker() {
	}

	/** A [c], the part of it that is [base]'s by [ctor] (null: nothing done; a constructor taking a boolean gets [arg]). */
	static native Object make(Class<?> c, Class<?> base, Constructor<?> ctor, boolean arg);
}
