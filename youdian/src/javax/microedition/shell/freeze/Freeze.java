/*
 * 游典: 即时存档 for Java games, what the rewritten game calls. Licensed under the Apache License, Version 2.0.
 */
package javax.microedition.shell.freeze;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Stops a game whole and sets it going again. {@link #stop}: every thread of the game's comes to a call it can
 * leave at ({@link Freezer}) and the runtime's callbacks into the game end; then the threads leave one at a time,
 * their methods' variables in their {@link GameThread.Stack}. Now the game is nothing but objects: a state is those
 * ({@link State}). {@link #go}: each thread starts again, its methods take their variables back down to that same
 * call, and when all are there the game goes on. A thread that doesn't come (it computes, or waits where it can't
 * leave) within the time given: all go on as if nothing had been.
 *
 * Lock order: the game's own locks, then {@link #lock}.
 */
public final class Freeze {
	/** Line numbers of rewritten calls start here ({@link Freezer}). */
	static final int SITE = 100;

	private static final int RUN = 0, GATHER = 1, LEAVE = 2, STOPPED = 3, BACK = 4;

	/** A thread is leaving or coming back: the rewritten calls look closer. */
	public static volatile boolean any;

	private static final Object lock = new Object();
	private static volatile int phase = RUN;
	/** The one leaving or coming back now. */
	private static volatile GameThread turn;
	private static final List<GameThread> threads = new ArrayList<>();
	/** The runtime's calls into the game under way. */
	private static int inCallback;
	private static final ThreadLocal<int[]> depth = new ThreadLocal<int[]>() {
		@Override
		protected int[] initialValue() {
			return new int[1];
		}
	};
	private static volatile long clock;
	private static volatile boolean quietInit;
	private static Set<String> started = new HashSet<>();

	/** Whether a class is the game's (set by its loader). */
	public interface Game {
		boolean has(String className);
	}

	private static volatile Game game = c -> false;

	public static void setGame(Game g) {
		game = g;
	}

	private Freeze() {
	}

	// ---- Called by the rewritten game -----------------------------------------------------------

	/** The game's clock: it stands while a state waits to be loaded. */
	public static long now() {
		return System.currentTimeMillis() + clock;
	}

	static void setClock(long now) {
		clock = now - System.currentTimeMillis();
	}

	/** A class's static initializer: whether to run it (not when a state sets its fields). */
	public static boolean starts(String name) {
		synchronized (started) {
			started.add(name);
		}
		return !quietInit;
	}

	static Set<String> started() {
		synchronized (started) {
			return new HashSet<>(started);
		}
	}

	static void setStarted(Set<String> names) {
		started = new HashSet<>(names);
	}

	static void setQuietInit(boolean on) {
		quietInit = on;
	}

	public static boolean leaving() {
		GameThread t = turn;
		return phase == LEAVE && t != null && t.body == Thread.currentThread();
	}

	public static boolean returning() {
		GameThread t = turn;
		return phase == BACK && t != null && t.body == Thread.currentThread() && t.stack.nSites > 0;
	}

	private static Object self;

	/** The object the method just left was called on. */
	public static void callee() {
		turn.stack.put(self);
		self = null;
	}

	public static void left(Object me, int site) {
		self = me;
		turn.stack.site(site);
	}

	public static int site() {
		GameThread.Stack s = turn.stack;
		return s.sites[--s.nSites];
	}

	public static void putI(int v) {
		turn.stack.put((long) v);
	}

	public static void putJ(long v) {
		turn.stack.put(v);
	}

	public static void putF(float v) {
		turn.stack.put((long) Float.floatToRawIntBits(v));
	}

	public static void putD(double v) {
		turn.stack.put(Double.doubleToRawLongBits(v));
	}

	public static void putA(Object v) {
		turn.stack.put(v);
	}

	public static long takeJ() {
		GameThread.Stack s = turn.stack;
		return s.bits[--s.nBits];
	}

	public static int takeI() {
		return (int) takeJ();
	}

	public static float takeF() {
		return Float.intBitsToFloat((int) takeJ());
	}

	public static double takeD() {
		return Double.longBitsToDouble(takeJ());
	}

	public static Object takeA() {
		return turn.stack.takeRef();
	}

	// ---- The calls that wait ----------------------------------------------------------------------

	public static void sleep(long ms, int nanos) throws InterruptedException {
		sleep(ms);
	}

	public static void sleep(long ms) throws InterruptedException {
		GameThread t = GameThread.mine();
		if (t == null) {
			Thread.sleep(ms);
			return;
		}
		if (!back(t)) {
			if (ms < 0) throw new IllegalArgumentException();
			t.leaf = 1;
			t.on = null;
			t.until = now() + ms;
		} else if (!meet(t)) {
			return;
		}
		while (true) {
			if (phase != RUN && !point(t)) return; // leaving
			long rest = t.until - now();
			if (rest <= 0) break;
			Thread.sleep(Math.min(rest, 40));
		}
		t.leaf = 0;
	}

	public static void join(GameThread other) throws InterruptedException {
		join(other, 0);
	}

	public static void join(GameThread other, long ms) throws InterruptedException {
		GameThread t = GameThread.mine();
		if (t == null) {
			long end = now() + ms;
			while (other.isAlive() && (ms == 0 || now() < end)) Thread.sleep(5);
			return;
		}
		if (!back(t)) {
			t.leaf = 3;
			t.on = other;
			t.until = ms == 0 ? 0 : now() + ms;
		} else if (!meet(t)) {
			return;
		}
		while (true) {
			if (phase != RUN && !point(t)) return;
			if (!((GameThread) t.on).isAlive() || (t.until != 0 && now() >= t.until)) break;
			Thread.sleep(5);
		}
		t.leaf = 0;
		t.on = null;
	}

	public static void serviceRepaints(Object canvas) {
		GameThread t = GameThread.mine();
		if (t != null) {
			if (!back(t)) {
				t.leaf = 4;
				t.on = canvas;
			} else if (!meet(t)) {
				return;
			}
			if (phase != RUN && !point(t)) return;
			canvas = t.on;
			t.leaf = 0;
			t.on = null;
		}
		painter.paintNow(canvas);
	}

	/** Canvas.serviceRepaints, for a thread that can't be stopped inside it. */
	public interface Painter {
		void paintNow(Object canvas);
	}

	public static Painter painter = c -> {
	};

	/** Threads in wait, by the object's signals: game threads here, others in Object.wait itself. */
	private static final List<GameThread> waiters = new ArrayList<>();

	public static void await(Object o) throws InterruptedException {
		await(o, 0);
	}

	public static void await(Object o, long ms, int nanos) throws InterruptedException {
		await(o, ms);
	}

	public static void await(Object o, long ms) throws InterruptedException {
		GameThread t = GameThread.mine();
		if (t == null) {
			o.wait(ms);
			return;
		}
		boolean again = back(t);
		if (!again) {
			if (!Thread.holdsLock(o)) throw new IllegalMonitorStateException();
			t.leaf = 2;
			t.on = o;
			t.until = ms == 0 ? 0 : now() + ms;
			t.signalled = false;
		} else {
			o = t.on;
		}
		synchronized (waiters) {
			waiters.add(t);
		}
		boolean leaving = false;
		try {
			if (again) {
				// Back where it stood: said so, but its lock let go at once — another may come back through it.
				synchronized (lock) {
					t.arrived = true;
					lock.notifyAll();
				}
				while (phase == BACK) o.wait(20);
				t.arrived = false;
			}
			while (!t.signalled) {
				if (phase != RUN && canLeave(t)) {
					synchronized (lock) {
						if (phase == GATHER) {
							t.arrived = true;
							lock.notifyAll();
						}
					}
					while (true) {
						synchronized (lock) {
							if (phase == LEAVE) {
								if (turn == t) {
									t.arrived = false;
									leaving = true;
									return;
								}
							} else if (phase != GATHER || t.signalled) { // (signalled by a thread not stopped yet: it goes on)
								t.arrived = false;
								break;
							}
						}
						o.wait(10);
					}
					continue;
				}
				long rest = t.until == 0 ? 40 : Math.min(40, t.until - now());
				if (rest <= 0) break;
				o.wait(rest);
			}
		} finally {
			synchronized (waiters) {
				waiters.remove(t);
			}
			if (!leaving) {
				t.leaf = 0;
				t.on = null;
			}
		}
	}

	public static void signal(Object o) {
		if (!Thread.holdsLock(o)) throw new IllegalMonitorStateException();
		synchronized (waiters) {
			for (GameThread t : waiters) {
				if (t.on == o && !t.signalled) {
					t.signalled = true;
					break;
				}
			}
		}
		o.notifyAll();
	}

	public static void signalAll(Object o) {
		if (!Thread.holdsLock(o)) throw new IllegalMonitorStateException();
		synchronized (waiters) {
			for (GameThread t : waiters) if (t.on == o) t.signalled = true;
		}
		o.notifyAll();
	}

	// ---- Meeting ------------------------------------------------------------------------------------

	/** This call is the one [t] stood in before: its methods are back. */
	private static boolean back(GameThread t) {
		return phase == BACK && turn == t && t.leaf != 0 && t.stack.nSites == 0 && !t.arrived;
	}

	/** Back at its call: waits for the others. False: it is to leave again (a state loaded over this one). */
	private static boolean meet(GameThread t) {
		synchronized (lock) {
			t.arrived = true;
			lock.notifyAll();
			while (phase == BACK) quietly(0);
			t.arrived = false;
		}
		return true;
	}

	/** At a call, with a stop asked for. True: go on (stopped and gone on, or not asked after all); false: leave. */
	private static boolean point(GameThread t) {
		if (!canLeave(t)) return true;
		synchronized (lock) {
			if (phase != GATHER) return true;
			t.arrived = true;
			lock.notifyAll();
			while (phase == GATHER || (phase == LEAVE && turn != t)) quietly(0);
			t.arrived = false;
			return phase != LEAVE;
		}
	}

	private static void quietly(long ms) {
		try {
			lock.wait(ms);
		} catch (InterruptedException e) {
			// Not here: the game is only held for a moment.
		}
	}

	/** Every method of the game on this stack is at a rewritten call, with nothing of the runtime's between. */
	private static boolean canLeave(GameThread t) {
		StackTraceElement[] s = Thread.currentThread().getStackTrace();
		boolean in = false;
		for (StackTraceElement e : s) {
			String c = e.getClassName();
			if (game.has(c)) {
				in = true;
				if (e.getLineNumber() < SITE) return refuse(c + "." + e.getMethodName() + " line " + e.getLineNumber());
			} else if (c.equals(FREEZE) && e.getMethodName().equals("body")) {
				return in;
			} else if (in && !c.startsWith(GAME_THREAD)) {
				return refuse("called by " + c + "." + e.getMethodName());
			}
		}
		return refuse("no end of the stack");
	}

	private static final String FREEZE = Freeze.class.getName(), GAME_THREAD = GameThread.class.getName();
	private static volatile String why = "";

	private static boolean refuse(String what) {
		why = what;
		return false;
	}

	/** What kept the last {@link #stop} from working. */
	public static String why() {
		return why;
	}

	// ---- The threads' bodies, and the runtime's calls into the game --------------------------------

	static void join(GameThread t, boolean on) {
		synchronized (lock) {
			if (on) threads.add(t);
			else threads.remove(t);
			lock.notifyAll();
		}
	}

	static int count() {
		synchronized (lock) {
			return threads.size();
		}
	}

	static void body(GameThread t) {
		t.enter();
		// Started while the rest is being stopped: it hasn't begun, and begins when they go on.
		if (t.leaf == 0) enter();
		else synchronized (lock) {
			while (phase != BACK || turn != t) quietly(0);
		}
		boolean leaves = false;
		try {
			if (t.leaf == 0) leaveCallback();
			t.run();
			leaves = leaving();
		} finally {
			synchronized (lock) {
				if (leaves) {
					turn = null;
				} else {
					t.state = 2;
					threads.remove(t);
				}
				self = null;
				t.body = null;
				lock.notifyAll();
			}
		}
	}

	private static void leaveCallback() {
		exit();
	}

	/** The runtime is about to call the game on one of its own threads: waits while the game is stopped. */
	public static void enter() {
		int[] d = depth.get();
		if (d[0]++ > 0) return;
		synchronized (lock) {
			while (phase != RUN) quietly(0);
			inCallback++;
		}
	}

	public static void exit() {
		int[] d = depth.get();
		if (--d[0] > 0) return;
		synchronized (lock) {
			inCallback--;
			lock.notifyAll();
		}
	}

	// ---- Stopping and going on ------------------------------------------------------------------------

	/** Every thread off its stack, or (false, after [ms]) all as they were. */
	public static synchronized boolean stop(long ms) {
		long end = System.nanoTime() / 1000000 + ms;
		why = "";
		synchronized (lock) {
			if (phase != RUN) return false;
			phase = GATHER;
			while (true) {
				boolean all = inCallback == 0;
				for (GameThread t : threads) all &= t.arrived;
				if (all) break;
				long rest = end - System.nanoTime() / 1000000;
				if (rest <= 0) {
					if (why.isEmpty()) why = inCallback > 0 ? "in a callback" : "a thread didn't come";
					phase = RUN;
					lock.notifyAll();
					return false;
				}
				quietly(rest);
			}
			any = true;
			phase = LEAVE;
			for (GameThread t : new ArrayList<>(threads)) {
				t.stack.clear();
				turn = t;
				lock.notifyAll();
				while (turn == t) quietly(0);
			}
			turn = null;
			phase = STOPPED;
			any = false;
			return true;
		}
	}

	/** The game's threads while it is stopped: what a state keeps, or is to bring back. */
	static List<GameThread> stopped() {
		synchronized (lock) {
			return new ArrayList<>(threads);
		}
	}

	/** Others in their place (a state's). */
	static void replace(List<GameThread> with) {
		synchronized (lock) {
			threads.clear();
			threads.addAll(with);
		}
		synchronized (waiters) {
			waiters.clear();
		}
	}

	/** On from where it stood. */
	public static synchronized void go() {
		List<GameThread> all = stopped();
		synchronized (lock) {
			if (phase != STOPPED) return;
			threads.clear();
			any = true;
			phase = BACK;
		}
		for (GameThread t : all) {
			t.arrived = false;
			t.launch();
			synchronized (lock) {
				turn = t;
				lock.notifyAll();
				while (!t.arrived && t.body != null) quietly(0);
			}
		}
		synchronized (lock) {
			turn = null;
			any = false;
			phase = RUN;
			lock.notifyAll();
		}
	}
}
