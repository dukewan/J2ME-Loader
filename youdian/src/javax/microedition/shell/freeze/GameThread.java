/*
 * 游典: 即时存档 for Java games. Licensed under the Apache License, Version 2.0.
 */
package javax.microedition.shell.freeze;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * java.lang.Thread to the game: one that can be made again as it was, its methods where they stood. The thread
 * that runs it is Android's and may be another one after a state is loaded.
 */
public class GameThread implements Runnable {
	public static final int MIN_PRIORITY = 1, NORM_PRIORITY = 5, MAX_PRIORITY = 10;

	private static final ThreadLocal<GameThread> here = new ThreadLocal<>();
	private static int count;

	/** What it runs (null: its own run). */
	Runnable target;
	String name;
	int priority = NORM_PRIORITY;
	/** 0 new, 1 running, 2 done. */
	volatile int state;
	/** Stands for a thread of the runtime's (the event queue's…), as currentThread() gives it there. */
	boolean foreign;

	/** Its methods off the stack ({@link Freeze}). */
	final Stack stack = new Stack();
	/** The call it waits in: 0 none, 1 sleep, 2 wait, 3 join, 4 serviceRepaints; on what; until when (Freeze.now, 0 no end). */
	int leaf;
	Object on;
	long until;
	/** Arrived at a call it can leave at; signalled (wait's). */
	boolean arrived, signalled;
	Thread body;

	public GameThread() {
		this(null, null);
	}

	public GameThread(Runnable target) {
		this(target, null);
	}

	public GameThread(String name) {
		this(null, name);
	}

	public GameThread(Runnable target, String name) {
		this.target = target;
		this.name = name != null ? name : "Thread-" + count++;
	}

	public void run() {
		if (target != null) target.run();
	}

	public void start() {
		synchronized (this) {
			if (state != 0) throw new IllegalThreadStateException();
			state = 1;
		}
		launch();
	}

	/** Its Android thread, from the start or (its stack filled) from where it stood. */
	void launch() {
		Thread t = new Thread(null, () -> Freeze.body(this), name, 512 * 1024);
		body = t;
		try {
			t.setPriority(Math.max(1, Math.min(10, priority)));
		} catch (RuntimeException ignored) {
		}
		Freeze.join(this, true);
		t.start();
	}

	void enter() {
		here.set(this);
	}

	private static final Map<Thread, GameThread> others = new WeakHashMap<>();

	public static GameThread currentThread() {
		GameThread t = here.get();
		if (t == null) {
			Thread me = Thread.currentThread();
			t = new GameThread(null, me.getName());
			t.foreign = true;
			t.state = 1;
			t.body = me;
			here.set(t);
		}
		return t;
	}

	/** The game's own thread running this, null on any other. */
	static GameThread mine() {
		GameThread t = here.get();
		return t == null || t.foreign ? null : t;
	}

	public final boolean isAlive() {
		return state == 1;
	}

	public void interrupt() {
		Thread t = body;
		if (t != null) t.interrupt();
	}

	public boolean isInterrupted() {
		Thread t = body;
		return t != null && t.isInterrupted();
	}

	public static boolean interrupted() {
		return Thread.interrupted();
	}

	public final void setPriority(int p) {
		priority = p;
		Thread t = body;
		if (t != null) try {
			t.setPriority(Math.max(1, Math.min(10, p)));
		} catch (RuntimeException ignored) {
		}
	}

	public final int getPriority() {
		return priority;
	}

	public final String getName() {
		return name;
	}

	public final void setName(String n) {
		name = n;
	}

	public final void setDaemon(boolean on) {
	}

	public final boolean isDaemon() {
		return false;
	}

	public long getId() {
		return System.identityHashCode(this);
	}

	public static int activeCount() {
		return Freeze.count() + 1;
	}

	public static void dumpStack() {
	}

	@Override
	public String toString() {
		return "Thread[" + name + "," + priority + "]";
	}

	/** Its methods' variables, the last method first, and which call each stood at. */
	static final class Stack {
		long[] bits = new long[32];
		Object[] refs = new Object[32];
		int[] sites = new int[8];
		int nBits, nRefs, nSites;

		void put(long v) {
			if (nBits == bits.length) bits = java.util.Arrays.copyOf(bits, nBits * 2);
			bits[nBits++] = v;
		}

		void put(Object v) {
			if (nRefs == refs.length) refs = java.util.Arrays.copyOf(refs, nRefs * 2);
			refs[nRefs++] = v;
		}

		void site(int k) {
			if (nSites == sites.length) sites = java.util.Arrays.copyOf(sites, nSites * 2);
			sites[nSites++] = k;
		}

		Object takeRef() {
			Object v = refs[--nRefs];
			refs[nRefs] = null;
			return v;
		}

		void clear() {
			java.util.Arrays.fill(refs, 0, nRefs, null);
			nBits = nRefs = nSites = 0;
		}
	}
}
