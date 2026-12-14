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

	/** A [c], the part of it that is [base]'s by [ctor] (null: nothing done) with [args], of the [types] I, Z or L. */
	static native Object make(Class<?> c, Class<?> base, Constructor<?> ctor, String types, int[] ints, Object[] objects);

	static Object make(Class<?> c, Class<?> base, Constructor<?> ctor, int... args) {
		StringBuilder types = new StringBuilder();
		if (ctor != null) for (Class<?> t : ctor.getParameterTypes()) types.append(t == int.class ? 'I' : t == boolean.class ? 'Z' : 'L');
		int[] ints = new int[types.length()];
		int n = 0;
		for (int i = 0; i < ints.length; i++) if (types.charAt(i) != 'L') ints[i] = args[n++];
		return make(c, base, ctor, types.toString(), ints, new Object[ints.length]);
	}
}
