/*
 * 游典: 即时存档 for Java games, the objects. Licensed under the Apache License, Version 2.0.
 */
package javax.microedition.shell.freeze;

import android.graphics.Bitmap;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.Vector;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.Ticker;
import javax.microedition.media.BasePlayer;
import javax.microedition.media.MicroPlayer;
import javax.microedition.media.PlayerListener;
import javax.microedition.midlet.MIDlet;
import javax.microedition.rms.RecordStore;
import javax.microedition.shell.AppClassLoader;

/**
 * A stopped game ({@link Freeze#stop}) as bytes, and back. Everything the game can reach: its classes' static
 * fields, its threads' variables, the pending callSerially calls and timers, and on from those. The game's own
 * objects field by field, the runtime's each as it needs ({@link #handler}). What isn't known refuses the whole
 * state, by name: none is made that couldn't be gone on from.
 *
 * Two streams: how each object is made ("shells", in the order of their numbers), then what is in each; so any may
 * point at any. A shell that needs another made first (a Graphics its Image) has that numbered before it.
 */
public final class State {
	private static final String TAG = "YoudianJ2me";
	private static final int FORMAT = 2;

	/** Why a state can't be made of this game (a class of it, or of the runtime's, that isn't known). */
	public static final class Unsupported extends IOException {
		Unsupported(String what) {
			super(what);
		}
	}

	/** What the host knows of the game besides its objects. */
	public static final class Head {
		public MIDlet midlet;
		public int midletState;
		public Displayable current;
		public final List<Runnable> serially = new ArrayList<>();
		public final List<Object> timers = new ArrayList<>();
		public int width, height;
	}

	private static final int OBJECT = 1, STRING = 2, BOX = 3, CLASS = 4, PRIMITIVES = 5, ARRAY = 6, IMAGE = 7, GRAPHICS = 8,
			FONT = 9, DISPLAY = 10, SERIAL = 11, SYSTEM_OUT = 12, RUNTIME = 13, STORE = 14, PLAYER = 15, NOTHING = 16, TEXT = 17, SCREEN = 18, CONSTANT = 19;

	private State() {
	}

	/** Taken; the game may go on while it is made into bytes. */
	public interface Kept {
		byte[] pack() throws IOException;
	}

	// ---- Out -------------------------------------------------------------------------------------

	public static Kept save(Head head, String game) throws IOException {
		Out o = new Out();
		o.write(head);
		return () -> o.pack(head, game);
	}

	private static final class Out {
		final IdentityHashMap<Object, Integer> ids = new IdentityHashMap<>();
		final ArrayList<Object> all = new ArrayList<>();
		final ByteArrayOutputStream shellBytes = new ByteArrayOutputStream(1 << 20), contentBytes = new ByteArrayOutputStream(1 << 18);
		final DataOutputStream shells = new DataOutputStream(shellBytes), out = new DataOutputStream(contentBytes);
		final HashMap<Class<?>, Integer> classes = new HashMap<>();
		final ArrayList<String> classNames = new ArrayList<>();
		String at = "";
		Set<String> started;

		void write(Head head) throws IOException {
			out.writeLong(Freeze.now());
			started = Freeze.started();
			// The game's classes and their static fields.
			List<Class<?>> loaded = new ArrayList<>();
			for (Class<?> c : AppClassLoader.getInstance().gameClasses()) {
				if (c.isInterface() || hasInit(c) && !started.contains(c.getName())) continue;
				loaded.add(c);
			}
			out.writeInt(loaded.size());
			for (Class<?> c : loaded) {
				out.writeUTF(c.getName());
				at = c.getName() + " (static)";
				for (Field f : fields(c, true)) field(f, null);
			}
			at = "the host";
			out.writeInt(head.midletState);
			ref(head.midlet);
			ref(head.current);
			refs(head.serially);
			refs(head.timers);
			at = "the threads";
			refs(Freeze.stopped());
			for (int i = 0; i < all.size(); i++) {
				Object o = all.get(i);
				at = o.getClass().getName();
				content(o);
			}
		}

		byte[] pack(Head head, String game) throws IOException {
			ByteArrayOutputStream whole = new ByteArrayOutputStream(shellBytes.size() / 4 + 1024);
			DataOutputStream d = new DataOutputStream(whole);
			d.writeInt(0x59444A53); // YDJS
			d.writeInt(FORMAT);
			d.writeInt(Freezer.VERSION);
			d.writeUTF(game);
			d.writeInt(head.width);
			d.writeInt(head.height);
			d.flush();
			Deflater fast = new Deflater(1);
			DataOutputStream z = new DataOutputStream(new DeflaterOutputStream(whole, fast, 1 << 16));
			z.writeInt(classNames.size());
			for (String s : classNames) z.writeUTF(s);
			z.writeInt(started.size()); // before any object: making one starts its class
			for (String s : started) z.writeUTF(s);
			z.writeInt(all.size());
			z.writeInt(shells.size());
			shellBytes.writeTo(z);
			z.writeInt(out.size());
			contentBytes.writeTo(z);
			z.close();
			fast.end();
			Log.e(TAG, "state: " + all.size() + " objects, " + (shells.size() + out.size()) / 1024 + " KB → " + whole.size() / 1024 + " KB");
			return whole.toByteArray();
		}

		void refs(List<?> l) throws IOException {
			out.writeInt(l.size());
			for (Object o : l) ref(o);
		}

		int cls(Class<?> c) {
			Integer n = classes.get(c);
			if (n == null) {
				classes.put(c, n = classNames.size());
				classNames.add(c.getName());
			}
			return n;
		}

		void ref(Object o) throws IOException {
			out.writeInt(id(o));
		}

		/** Its number, its shell written at the first sight of it. */
		int id(Object o) throws IOException {
			if (o == null) return 0;
			Integer n = ids.get(o);
			if (n != null) return n;
			int before = 0;
			if (o instanceof Graphics) before = id(get(o, "image"));
			n = all.size() + 1;
			ids.put(o, n);
			all.add(o);
			shell(o, before);
			return n;
		}

		void shell(Object o, int before) throws IOException {
			Class<?> c = o.getClass();
			DataOutputStream s = shells;
			if (o instanceof String) {
				String t = (String) o;
				s.writeByte(STRING);
				s.writeBoolean(t == t.intern());
				text(s, t);
			} else if (o instanceof Number || o instanceof Boolean || o instanceof Character) {
				s.writeByte(BOX);
				char k = "IJSBFDZC".charAt(o instanceof Integer ? 0 : o instanceof Long ? 1 : o instanceof Short ? 2 : o instanceof Byte ? 3
						: o instanceof Float ? 4 : o instanceof Double ? 5 : o instanceof Boolean ? 6 : 7);
				s.writeChar(k);
				s.writeLong(k == 'F' ? Float.floatToRawIntBits((Float) o) : k == 'D' ? Double.doubleToRawLongBits((Double) o)
						: k == 'Z' ? ((Boolean) o ? 1 : 0) : k == 'C' ? (Character) o : ((Number) o).longValue());
			} else if (o instanceof Class) {
				s.writeByte(CLASS);
				s.writeInt(cls((Class<?>) o));
			} else if (c.isArray()) {
				int n = Array.getLength(o);
				if (c.getComponentType().isPrimitive()) {
					s.writeByte(PRIMITIVES);
					primitives(s, o, c.getComponentType(), n);
				} else {
					s.writeByte(ARRAY);
					s.writeInt(cls(c));
					s.writeInt(n);
				}
			} else if (c == Image.class) {
				s.writeByte(IMAGE);
				image((Image) o);
			} else if (c == Graphics.class) {
				s.writeByte(GRAPHICS);
				s.writeInt(before);
			} else if (c == Font.class) {
				s.writeByte(FONT);
				s.writeInt((Integer) get(o, "face"));
				s.writeInt((Integer) get(o, "style"));
				s.writeInt((Integer) get(o, "size"));
			} else if (o instanceof Display) {
				s.writeByte(DISPLAY);
			} else if (c == StringBuffer.class || c == StringBuilder.class) {
				s.writeByte(TEXT);
				s.writeBoolean(c == StringBuffer.class);
				text(s, o.toString());
			} else if (c == Random.class || o instanceof Date && c == Date.class || o instanceof Calendar || o instanceof TimeZone) {
				ByteArrayOutputStream b = new ByteArrayOutputStream();
				try (ObjectOutputStream x = new ObjectOutputStream(b)) {
					x.writeObject(o);
				}
				s.writeByte(SERIAL);
				s.writeInt(b.size());
				b.writeTo(s);
			} else if (o instanceof PrintStream) {
				s.writeByte(SYSTEM_OUT);
			} else if (o instanceof Runtime) {
				s.writeByte(RUNTIME);
			} else if (o instanceof RecordStore) {
				s.writeByte(STORE);
				s.writeUTF((String) get(o, "recordStoreName"));
				s.writeInt((Boolean) get(o, "open") ? Math.max(1, (Integer) get(o, "openCount")) : 0);
			} else if (c == MicroPlayer.class || c == BasePlayer.class) {
				s.writeByte(PLAYER);
				player((BasePlayer) o);
			} else if (gone(o)) {
				Log.e(TAG, "state: " + c.getName() + " in " + at + " left out");
				s.writeByte(NOTHING);
			} else if (constant(o) >= 0) {
				s.writeByte(CONSTANT);
				s.writeByte(constant(o));
			} else if (handler(base(c)) == FORM) {
				Class<?> b = base(c);
				s.writeByte(SCREEN);
				s.writeInt(cls(c));
				String[] a = formArgs(b);
				s.writeByte(a.length);
				for (String f : a) {
					Object v = f.startsWith("textField.") ? get(get(o, "textField"), f.substring(10)) : get(o, f);
					s.writeInt(v instanceof Boolean ? ((Boolean) v ? 1 : 0) : (Integer) v);
				}
			} else {
				known(o);
				s.writeByte(OBJECT);
				s.writeInt(cls(c));
			}
		}

		/** A connection: gone by the time a state is loaded, as after the phone lost its signal. */
		private boolean gone(Object o) {
			return o instanceof javax.microedition.io.Connection;
		}

		/** Throws when an object of this class can't be made again. */
		private void known(Object o) throws Unsupported {
			Class<?> b = base(o.getClass());
			if (handler(b) < 0) throw new Unsupported(b.getName() + " (" + at + ")");
		}

		private void primitives(DataOutputStream s, Object o, Class<?> t, int n) throws IOException {
			if (t == byte.class) {
				s.writeChar('B');
				s.writeInt(n);
				s.write((byte[]) o);
				return;
			}
			ByteBuffer b;
			char k;
			if (t == int.class) {
				k = 'I';
				(b = ByteBuffer.allocate(n * 4)).asIntBuffer().put((int[]) o);
			} else if (t == short.class) {
				k = 'S';
				(b = ByteBuffer.allocate(n * 2)).asShortBuffer().put((short[]) o);
			} else if (t == char.class) {
				k = 'C';
				(b = ByteBuffer.allocate(n * 2)).asCharBuffer().put((char[]) o);
			} else if (t == long.class) {
				k = 'J';
				(b = ByteBuffer.allocate(n * 8)).asLongBuffer().put((long[]) o);
			} else if (t == float.class) {
				k = 'F';
				(b = ByteBuffer.allocate(n * 4)).asFloatBuffer().put((float[]) o);
			} else if (t == double.class) {
				k = 'D';
				(b = ByteBuffer.allocate(n * 8)).asDoubleBuffer().put((double[]) o);
			} else {
				k = 'Z';
				b = ByteBuffer.allocate(n);
				boolean[] z = (boolean[]) o;
				for (int i = 0; i < n; i++) b.put(i, (byte) (z[i] ? 1 : 0));
			}
			s.writeChar(k);
			s.writeInt(n);
			s.write(b.array());
		}

		private void image(Image o) throws IOException {
			Bitmap b = o.getBitmap();
			Bitmap p = b.getConfig() == Bitmap.Config.ARGB_8888 && b.getRowBytes() == b.getWidth() * 4 ? b : b.copy(Bitmap.Config.ARGB_8888, false);
			if (p == null) throw new Unsupported("a picture " + b.getConfig());
			DataOutputStream s = shells;
			s.writeInt(b.getWidth());
			s.writeInt(b.getHeight());
			s.writeInt(o.getWidth());
			s.writeInt(o.getHeight());
			s.writeBoolean(b.isMutable());
			s.writeBoolean(b.hasAlpha());
			s.writeBoolean(o.isBlackWhiteAlpha());
			s.writeBoolean((Boolean) get(o, "screen"));
			s.writeInt(b.getDensity());
			byte[] px = new byte[p.getByteCount()];
			p.copyPixelsToBuffer(ByteBuffer.wrap(px));
			s.write(px);
			if (p != b) p.recycle();
		}

		private void player(BasePlayer p) throws IOException {
			DataOutputStream s = shells;
			boolean sounds = p instanceof MicroPlayer;
			s.writeBoolean(sounds);
			if (sounds) {
				javax.microedition.media.protocol.DataSource d = (javax.microedition.media.protocol.DataSource) get(p, "source");
				String type = d.getContentType();
				s.writeUTF(type == null ? "" : type);
				File f = new File(d.getLocator());
				byte[] b = new byte[(int) f.length()];
				try (DataInputStream in = new DataInputStream(new java.io.FileInputStream(f))) {
					in.readFully(b);
				} catch (IOException e) { // closed: its file is gone
					b = new byte[0];
				}
				s.writeInt(b.length);
				s.write(b);
			}
		}

		void field(Field f, Object o) throws IOException {
			try {
				Class<?> t = f.getType();
				if (!t.isPrimitive()) {
					String was = at;
					at = f.getDeclaringClass().getName() + "." + f.getName();
					ref(f.get(o));
					at = was;
				}
				else if (t == int.class) out.writeInt(f.getInt(o));
				else if (t == boolean.class) out.writeBoolean(f.getBoolean(o));
				else if (t == byte.class) out.writeByte(f.getByte(o));
				else if (t == short.class) out.writeShort(f.getShort(o));
				else if (t == char.class) out.writeChar(f.getChar(o));
				else if (t == long.class) out.writeLong(f.getLong(o));
				else if (t == float.class) out.writeFloat(f.getFloat(o));
				else out.writeDouble(f.getDouble(o));
			} catch (IllegalAccessException e) {
				throw new IOException(e);
			}
		}

		/** What is in it: the game's classes' own fields, then the runtime's part. */
		void content(Object o) throws IOException {
			Class<?> c = o.getClass();
			if (c.isArray()) {
				if (!c.getComponentType().isPrimitive()) for (Object x : (Object[]) o) ref(x);
				return;
			}
			if (o instanceof Graphics) {
				Graphics g = (Graphics) o;
				android.graphics.Rect r = (android.graphics.Rect) get(o, "clip");
				out.writeInt((Integer) get(o, "translateX"));
				out.writeInt((Integer) get(o, "translateY"));
				out.writeInt(r.left);
				out.writeInt(r.top);
				out.writeInt(r.width());
				out.writeInt(r.height());
				out.writeInt(g.getColor());
				out.writeInt(g.getStrokeStyle());
				ref(g.getFont());
				return;
			}
			if (o instanceof Image) {
				ref(get(o, "graphics"));
				return;
			}
			if (c == MicroPlayer.class || c == BasePlayer.class) {
				BasePlayer p = (BasePlayer) o;
				int st = p.getState();
				out.writeInt(st);
				out.writeInt((Integer) get(o, "loopCount"));
				out.writeInt(p.getLevel());
				out.writeInt(p.getPan());
				out.writeBoolean(p.isMuted());
				long at = 0;
				if (st == BasePlayer.PREFETCHED || st == BasePlayer.STARTED) at = Math.max(0, p.getMediaTime());
				out.writeLong(at);
				List<Object> game = new ArrayList<>();
				for (Object l : (List<?>) get(o, "listeners")) if (isGame(l.getClass())) game.add(l); // (a Nokia Sound puts its own back)
				refs(game);
				return;
			}
			if (o instanceof String || o instanceof Number || o instanceof Boolean || o instanceof Character || o instanceof Class || c == Font.class
					|| o instanceof Display || c == StringBuffer.class || c == StringBuilder.class || c == Random.class || c == Date.class
					|| o instanceof Calendar || o instanceof TimeZone || o instanceof PrintStream || o instanceof Runtime || o instanceof RecordStore || gone(o) || constant(o) >= 0) return;
			for (; isGame(c); c = c.getSuperclass()) for (Field f : fields(c, false)) field(f, o);
			switch (handler(c)) {
				case VECTOR: {
					Vector<?> v = (Vector<?>) o;
					out.writeInt(v.size());
					for (Object x : v) ref(x);
					break;
				}
				case TABLE: {
					Hashtable<?, ?> h = (Hashtable<?, ?>) o;
					out.writeInt(h.size());
					for (Map.Entry<?, ?> e : h.entrySet()) {
						ref(e.getKey());
						ref(e.getValue());
					}
					break;
				}
				case THREAD: {
					GameThread t = (GameThread) o;
					ref(t.target);
					out.writeUTF(t.name);
					out.writeInt(t.priority);
					out.writeInt(t.state);
					out.writeBoolean(t.foreign);
					out.writeInt(t.leaf);
					ref(t.on);
					out.writeLong(t.until);
					out.writeBoolean(t.signalled);
					GameThread.Stack s = t.stack;
					out.writeInt(s.nSites);
					for (int i = 0; i < s.nSites; i++) out.writeInt(s.sites[i]);
					out.writeInt(s.nBits);
					for (int i = 0; i < s.nBits; i++) out.writeLong(s.bits[i]);
					out.writeInt(s.nRefs);
					at = "a variable of " + t;
					for (int i = 0; i < s.nRefs; i++) ref(s.refs[i]);
					break;
				}
				case CANVAS: {
					for (Class<?> x = c; x != Canvas.class; x = x.getSuperclass()) for (Field f : fields(x, false)) field(f, o);
					for (String n : CANVAS_FIELDS) field(find(Canvas.class, n), o);
					ref(get(o, "title"));
					ref(get(o, "listener"));
					ref(get(o, "ticker"));
					refs((List<?>) get(o, "commands"));
					break;
				}
				case TASK:
				case TIMER:
				case TIMER_IMPL:
					((Freezes) o).freeze(new Writer() {
						@Override
						public void ref(Object x) throws IOException {
							Out.this.ref(x);
						}

						@Override
						public DataOutputStream out() {
							return out;
						}
					});
					break;
				case FORM:
				case FORM_PART:
					for (; c != Object.class; c = c.getSuperclass()) {
						for (Field f : fields(c, false)) {
							Class<?> t = f.getType();
							if (java.util.List.class.isAssignableFrom(t)) refs((List<?>) get(o, c, f.getName()));
							else if (f.getName().equals("textField")) {
								String text = (String) get(get(o, "textField"), "text");
								out.writeBoolean(text != null);
								if (text != null) text(out, text);
							} else if (formData(f)) field(f, o);
						}
					}
					break;
				case SOUND:
					ref(get(o, "soundListener"));
					ref(get(o, "player"));
					out.writeInt((Integer) get(o, "state"));
					out.writeInt((Integer) get(o, "gain"));
					break;
				case STREAM:
					for (String n : streamFields(c)) field(find(c, n), o);
					break;
				case FIELDS:
					for (; c != Object.class; c = c.getSuperclass()) for (Field f : fields(c, false)) field(f, o);
					break;
				default:
			}
		}
	}

	// ---- In --------------------------------------------------------------------------------------

	/** Made again, in a fresh loader of the game's classes; {@link Head} for the host to put in place, then Freeze.go. */
	public static Head load(byte[] state, String game, int width, int height, ClassLoader loader, Runnable ready) throws IOException {
		DataInputStream d = new DataInputStream(new ByteArrayInputStream(state));
		if (d.readInt() != 0x59444A53 || d.readInt() != FORMAT || d.readInt() != Freezer.VERSION) throw new IOException("another version's");
		if (!d.readUTF().equals(game)) throw new IOException("another game's");
		Head head = new Head();
		head.width = d.readInt();
		head.height = d.readInt();
		if (head.width != width || head.height != height) throw new IOException("made at " + head.width + "×" + head.height);
		long clock = Freeze.now();
		Set<String> started = Freeze.started();
		boolean done = false;
		try {
			new In(loader, ready).read(new DataInputStream(new java.io.BufferedInputStream(new InflaterInputStream(d), 1 << 16)), head);
			done = true;
			return head;
		} catch (ClassNotFoundException | RuntimeException e) {
			throw new IOException(e.toString(), e);
		} finally {
			Freeze.setQuietInit(null);
			if (!done) {
				Freeze.setClock(clock);
				Freeze.setStarted(started);
			}
		}
	}

	private static final class In {
		final ClassLoader loader;
		Object[] all;
		Class<?>[] classes;
		DataInputStream in;
		final List<Runnable> later = new ArrayList<>();

		final Runnable ready;

		In(ClassLoader loader, Runnable ready) {
			this.loader = loader;
			this.ready = ready;
		}

		void read(DataInputStream z, Head head) throws IOException, ClassNotFoundException {
			classes = new Class<?>[z.readInt()];
			for (int i = 0; i < classes.length; i++) classes[i] = named(z.readUTF());
			Set<String> started = new HashSet<>();
			for (int n = z.readInt(); n > 0; n--) started.add(z.readUTF());
			Freeze.setQuietInit(started);
			Freeze.setStarted(started); // (one more starting as it goes is added there)
			all = new Object[z.readInt() + 1];
			byte[] b = new byte[z.readInt()];
			z.readFully(b);
			in = new DataInputStream(new ByteArrayInputStream(b));
			for (int i = 1; i < all.length; i++) all[i] = shell();
			b = new byte[z.readInt()];
			z.readFully(b);
			in = new DataInputStream(new ByteArrayInputStream(b));
			Freeze.setClock(in.readLong());
			for (String s : started) Class.forName(s, true, loader); // (their initializers stay out of the way: Freeze.starts)
			for (int n = in.readInt(); n > 0; n--) {
				Class<?> c = Class.forName(in.readUTF(), true, loader);
				for (Field f : fields(c, true)) field(f, null);
			}
			head.midletState = in.readInt();
			head.midlet = (MIDlet) ref();
			head.current = (Displayable) ref();
			for (Object o : refs()) head.serially.add((Runnable) o);
			head.timers.addAll(refs());
			List<GameThread> threads = new ArrayList<>();
			for (Object o : refs()) threads.add((GameThread) o);
			for (int i = 1; i < all.length; i++) content(all[i]);
			ready.run();
			for (Runnable r : later) r.run();
			Freeze.replace(threads);
		}

		private Class<?> named(String n) throws ClassNotFoundException {
			return Class.forName(n, false, loader);
		}

		Object ref() throws IOException {
			return all[in.readInt()];
		}

		List<Object> refs() throws IOException {
			int n = in.readInt();
			List<Object> l = new ArrayList<>(n);
			while (n-- > 0) l.add(ref());
			return l;
		}

		Object shell() throws IOException {
			int kind = in.readByte();
			switch (kind) {
				case OBJECT: return make(classes[in.readInt()]);
				case STRING: {
					boolean intern = in.readBoolean();
					String s = text(in);
					return intern ? s.intern() : s;
				}
				case BOX: {
					char k = in.readChar();
					long v = in.readLong();
					switch (k) {
						case 'I': return (int) v;
						case 'J': return v;
						case 'S': return (short) v;
						case 'B': return (byte) v;
						case 'F': return Float.intBitsToFloat((int) v);
						case 'D': return Double.longBitsToDouble(v);
						case 'Z': return v != 0;
						default: return (char) v;
					}
				}
				case CLASS: return classes[in.readInt()];
				case PRIMITIVES: return primitives(in.readChar(), in.readInt());
				case ARRAY: {
					Class<?> c = classes[in.readInt()];
					return Array.newInstance(c.getComponentType(), in.readInt());
				}
				case IMAGE: return image();
				case GRAPHICS: return call(Graphics.class, new Class<?>[]{Image.class}, all[in.readInt()]);
				case FONT: return Font.getFont(in.readInt(), in.readInt(), in.readInt());
				case DISPLAY: return Display.getDisplay(null);
				case TEXT: return in.readBoolean() ? new StringBuffer(text(in)) : new StringBuilder(text(in));
				case SERIAL: {
					byte[] b = new byte[in.readInt()];
					in.readFully(b);
					try (ObjectInputStream x = new ObjectInputStream(new ByteArrayInputStream(b))) {
						return x.readObject();
					} catch (ClassNotFoundException e) {
						throw new IOException(e);
					}
				}
				case SYSTEM_OUT: return System.out;
				case RUNTIME: return Runtime.getRuntime();
				case STORE: {
					String name = in.readUTF();
					int n = in.readInt();
					try {
						RecordStore s = RecordStore.openRecordStore(name, true);
						for (int i = 1; i < n; i++) RecordStore.openRecordStore(name, true);
						if (n == 0) s.closeRecordStore();
						return s;
					} catch (Exception e) {
						throw new IOException(e);
					}
				}
				case PLAYER: {
					if (!in.readBoolean()) return new BasePlayer();
					String type = in.readUTF();
					byte[] b = new byte[in.readInt()];
					in.readFully(b);
					try {
						Class<?> ds = Class.forName("javax.microedition.media.InternalDataSource");
						Object source = call(ds, new Class<?>[]{InputStream.class, String.class}, new ByteArrayInputStream(b), type);
						return call(MicroPlayer.class, new Class<?>[]{javax.microedition.media.protocol.DataSource.class}, source);
					} catch (ClassNotFoundException e) {
						throw new IOException(e);
					}
				}
				case SCREEN: {
					Class<?> c = classes[in.readInt()], b = base(c);
					int[] a = new int[in.readByte()];
					for (int i = 0; i < a.length; i++) a[i] = in.readInt();
					try {
						return Maker.make(c, b, b.getDeclaredConstructor(formTypes(b)), a);
					} catch (NoSuchMethodException e) {
						throw new Unsupported(b.getName());
					}
				}
				case CONSTANT: return CONSTANTS[in.readByte()];
				case NOTHING: return null;
				default: throw new IOException("kind " + kind);
			}
		}

		/** One of the game's or the runtime's classes: its runtime part made by that class's own constructor. */
		private Object make(Class<?> c) throws IOException {
			Class<?> b = base(c);
			int h = handler(b);
			if (h < 0) throw new Unsupported(b.getName());
			try {
				if (h == FIELDS || h == FORM_PART || h == SOUND || b == Object.class) return Maker.make(c, b, null);
				Constructor<?> k;
				try {
					k = b.getDeclaredConstructor();
				} catch (NoSuchMethodException e) {
					if (h == STREAM) return stream(c, b);
					k = b.getDeclaredConstructor(boolean.class); // GameCanvas
				}
				return Maker.make(c, b, k, 0);
			} catch (NoSuchMethodException e) {
				throw new Unsupported(b.getName());
			}
		}

		private Object stream(Class<?> c, Class<?> b) throws Unsupported {
			if (c != b) throw new Unsupported(c.getName());
			if (b == ByteArrayInputStream.class) return new ByteArrayInputStream(new byte[0]);
			if (b == DataInputStream.class) return new DataInputStream(null);
			return new DataOutputStream(null);
		}

		private Object primitives(char k, int n) throws IOException {
			byte[] b = new byte[k == 'J' || k == 'D' ? n * 8 : k == 'I' || k == 'F' ? n * 4 : k == 'S' || k == 'C' ? n * 2 : n];
			in.readFully(b);
			ByteBuffer v = ByteBuffer.wrap(b);
			switch (k) {
				case 'B': return b;
				case 'I': {
					int[] a = new int[n];
					v.asIntBuffer().get(a);
					return a;
				}
				case 'S': {
					short[] a = new short[n];
					v.asShortBuffer().get(a);
					return a;
				}
				case 'C': {
					char[] a = new char[n];
					v.asCharBuffer().get(a);
					return a;
				}
				case 'J': {
					long[] a = new long[n];
					v.asLongBuffer().get(a);
					return a;
				}
				case 'F': {
					float[] a = new float[n];
					v.asFloatBuffer().get(a);
					return a;
				}
				case 'D': {
					double[] a = new double[n];
					v.asDoubleBuffer().get(a);
					return a;
				}
				default: {
					boolean[] a = new boolean[n];
					for (int i = 0; i < n; i++) a[i] = b[i] != 0;
					return a;
				}
			}
		}

		private Image image() throws IOException {
			int w = in.readInt(), h = in.readInt(), sw = in.readInt(), sh = in.readInt();
			boolean mutable = in.readBoolean(), alpha = in.readBoolean(), bw = in.readBoolean(), screen = in.readBoolean();
			int density = in.readInt();
			byte[] px = new byte[w * h * 4];
			in.readFully(px);
			Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
			b.copyPixelsFromBuffer(ByteBuffer.wrap(px));
			b.setHasAlpha(alpha);
			b.setDensity(density);
			if (!mutable) {
				Bitmap fixed = b.copy(Bitmap.Config.ARGB_8888, false);
				b.recycle();
				b = fixed;
				b.setDensity(density);
			}
			Image o = new Image(b);
			o.getBounds().set(0, 0, sw, sh);
			o.setBlackWhiteAlpha(bw);
			if (screen) o.markScreen();
			return o;
		}

		void field(Field f, Object o) throws IOException {
			try {
				Class<?> t = f.getType();
				if (!t.isPrimitive()) f.set(o, ref());
				else if (t == int.class) f.setInt(o, in.readInt());
				else if (t == boolean.class) f.setBoolean(o, in.readBoolean());
				else if (t == byte.class) f.setByte(o, in.readByte());
				else if (t == short.class) f.setShort(o, in.readShort());
				else if (t == char.class) f.setChar(o, in.readChar());
				else if (t == long.class) f.setLong(o, in.readLong());
				else if (t == float.class) f.setFloat(o, in.readFloat());
				else f.setDouble(o, in.readDouble());
			} catch (IllegalAccessException e) {
				throw new IOException(e);
			}
		}

		@SuppressWarnings("unchecked")
		void content(Object o) throws IOException {
			if (o == null) return;
			Class<?> c = o.getClass();
			if (c.isArray()) {
				if (c.getComponentType().isPrimitive()) return;
				Object[] a = (Object[]) o;
				for (int i = 0; i < a.length; i++) a[i] = ref();
				return;
			}
			if (o instanceof Graphics) {
				Graphics g = (Graphics) o;
				set(o, "translateX", in.readInt());
				set(o, "translateY", in.readInt());
				g.setClip(in.readInt(), in.readInt(), in.readInt(), in.readInt());
				g.setColorAlpha(in.readInt());
				g.setStrokeStyle(in.readInt());
				g.setFont((Font) ref());
				return;
			}
			if (o instanceof Image) {
				set(o, "graphics", ref());
				return;
			}
			if (c == MicroPlayer.class || c == BasePlayer.class) {
				BasePlayer p = (BasePlayer) o;
				int st = in.readInt(), loops = in.readInt(), level = in.readInt(), pan = in.readInt();
				boolean mute = in.readBoolean();
				long at = in.readLong();
				List<Object> listeners = refs();
				later.add(() -> {
					try {
						if (st == BasePlayer.CLOSED) {
							p.close();
							return;
						}
						if (st >= BasePlayer.REALIZED) p.realize();
						if (st >= BasePlayer.PREFETCHED) p.prefetch();
						p.setLoopCount(loops);
						p.setLevel(level);
						p.setPan(pan);
						if (mute) p.setMute(true);
						if (st >= BasePlayer.PREFETCHED) p.setMediaTime(at);
						if (st == BasePlayer.STARTED) p.start();
					} catch (Throwable e) {
						Log.e(TAG, "state: a sound not put back", e);
					}
					for (Object l : listeners) p.addPlayerListener((PlayerListener) l);
				});
				return;
			}
			if (o instanceof String || o instanceof Number || o instanceof Boolean || o instanceof Character || o instanceof Class || c == Font.class
					|| o instanceof Display || c == StringBuffer.class || c == StringBuilder.class || c == Random.class || c == Date.class
					|| o instanceof Calendar || o instanceof TimeZone || o instanceof PrintStream || o instanceof Runtime || o instanceof RecordStore || constant(o) >= 0) return;
			for (; isGame(c); c = c.getSuperclass()) for (Field f : fields(c, false)) field(f, o);
			switch (handler(c)) {
				case VECTOR: {
					Vector<Object> v = (Vector<Object>) o;
					for (int n = in.readInt(); n > 0; n--) v.addElement(ref());
					break;
				}
				case TABLE: {
					Hashtable<Object, Object> h = (Hashtable<Object, Object>) o;
					int n = in.readInt();
					Object[] kv = new Object[n * 2];
					for (int i = 0; i < n * 2; i++) kv[i] = ref();
					later.add(0, () -> { // once its keys are whole: they are asked for their hashCode
						for (int i = 0; i < kv.length; i += 2) h.put(kv[i], kv[i + 1]);
					});
					break;
				}
				case THREAD: {
					GameThread t = (GameThread) o;
					t.target = (Runnable) ref();
					t.name = in.readUTF();
					t.priority = in.readInt();
					t.state = in.readInt();
					t.foreign = in.readBoolean();
					t.leaf = in.readInt();
					t.on = ref();
					t.until = in.readLong();
					t.signalled = in.readBoolean();
					GameThread.Stack s = t.stack;
					for (int n = in.readInt(); n > 0; n--) s.site(in.readInt());
					for (int n = in.readInt(); n > 0; n--) s.put(in.readLong());
					for (int n = in.readInt(); n > 0; n--) s.put(ref());
					break;
				}
				case CANVAS: {
					for (Class<?> x = c; x != Canvas.class; x = x.getSuperclass()) for (Field f : fields(x, false)) field(f, o);
					for (String n : CANVAS_FIELDS) field(find(Canvas.class, n), o);
					set(o, "title", ref());
					set(o, "listener", (CommandListener) ref());
					set(o, "ticker", (Ticker) ref());
					List<Object> l = (List<Object>) get(o, "commands");
					l.clear();
					for (Object x : refs()) l.add((Command) x);
					break;
				}
				case TASK:
				case TIMER:
				case TIMER_IMPL:
					((Freezes) o).thaw(new Reader() {
						@Override
						public Object ref() throws IOException {
							return In.this.ref();
						}

						@Override
						public DataInputStream in() {
							return in;
						}
					}, later);
					break;
				case FORM:
				case FORM_PART:
					for (; c != Object.class; c = c.getSuperclass()) {
						for (Field f : fields(c, false)) {
							Class<?> t = f.getType();
							if (java.util.List.class.isAssignableFrom(t)) {
								List<Object> l = (List<Object>) get(o, c, f.getName());
								l.clear();
								l.addAll(refs());
							} else if (f.getName().equals("textField")) set(get(o, "textField"), "text", in.readBoolean() ? text(in) : null);
							else if (formData(f)) field(f, o);
						}
					}
					break;
				case SOUND: {
					Object listener = ref(), player = ref();
					set(o, "soundListener", listener);
					set(o, "player", player);
					set(o, "state", in.readInt());
					set(o, "gain", in.readInt());
					((com.nokia.mid.sound.Sound) o).thawed();
					break;
				}
				case STREAM:
					for (String n : streamFields(c)) field(find(c, n), o);
					break;
				case FIELDS:
					for (; c != Object.class; c = c.getSuperclass()) for (Field f : fields(c, false)) field(f, o);
					break;
				default:
			}
		}
	}

	// ---- Both ways -------------------------------------------------------------------------------

	/** A runtime class whose own fields want its own hand (a timer). */
	public interface Freezes {
		void freeze(Writer w) throws IOException;

		void thaw(Reader r, List<Runnable> later) throws IOException;
	}

	public interface Writer {
		void ref(Object o) throws IOException;

		DataOutputStream out();
	}

	public interface Reader {
		Object ref() throws IOException;

		DataInputStream in();
	}

	private static final int PLAIN = 0, VECTOR = 1, TABLE = 2, THREAD = 3, CANVAS = 4, TASK = 5, TIMER = 6, TIMER_IMPL = 7, SOUND = 8, STREAM = 9, FIELDS = 10, FORM = 11, FORM_PART = 12;
	/** A Canvas's own that a state keeps; the rest is the screen's it is on. */
	private static final String[] CANVAS_FIELDS = {"fullscreen", "width", "height", "maxHeight", "offscreen", "offscreenCopy", "visible", "sizeChangedCalled",
			"skipLeftSoft", "skipRightSoft"};

	private static String[] streamFields(Class<?> c) {
		return c == ByteArrayInputStream.class ? new String[]{"buf", "pos", "mark", "count"} : c == ByteArrayOutputStream.class ? new String[]{"buf", "count"}
				: c == DataInputStream.class ? new String[]{"in"} : new String[]{"out", "written"};
	}

	/** How an object of a class not the game's is kept (the first such above a game's own); −1: it can't be. */
	private static int handler(Class<?> b) {
		if (b == Object.class || b == MIDlet.class) return PLAIN;
		if (b == GameThread.class) return THREAD;
		if (b == Vector.class || b == java.util.Stack.class) return VECTOR;
		if (b == Hashtable.class) return TABLE;
		if (b == ByteArrayInputStream.class || b == ByteArrayOutputStream.class || b == DataInputStream.class || b == DataOutputStream.class) return STREAM;
		if (Canvas.class.isAssignableFrom(b)) return CANVAS;
		if (b == com.nokia.mid.sound.Sound.class) return SOUND;
		String n = b.getName();
		if (n.equals("javax.microedition.shell.custom.TimerTask")) return TASK;
		if (n.equals("javax.microedition.shell.custom.Timer")) return TIMER;
		if (n.equals("javax.microedition.shell.custom.Timer$TimerImpl")) return TIMER_IMPL;
		if (Throwable.class.isAssignableFrom(b)) return PLAIN;
		if (b == InputStream.class || b == OutputStream.class) return PLAIN;
		if (b.getClassLoader() != State.class.getClassLoader()) return -1;
		if (formArgs(b) != null) return FORM;
		if (b == javax.microedition.lcdui.list.CompoundItem.class) return FORM_PART;
		// The runtime's plain ones (Sprite, Command…): all their fields; what those hold is asked in its turn.
		if (Displayable.class.isAssignableFrom(b) || javax.microedition.lcdui.Item.class.isAssignableFrom(b)
				|| javax.microedition.media.Control.class.isAssignableFrom(b) || n.startsWith("javax.microedition.m3g.")
				|| n.startsWith("com.mascotcapsule.") || n.startsWith("javax.microedition.media.") || n.startsWith("javax.microedition.rms.")
				|| n.startsWith("ru.woesss.")) return -1;
		return FIELDS;
	}

	// The lists and forms: made by their own constructors (these fields' values its numbers), their data put in, no view:
	// that is made as they come to be shown.
	private static String[] formArgs(Class<?> b) {
		if (b == javax.microedition.lcdui.Form.class || b == javax.microedition.lcdui.Alert.class
				|| b == javax.microedition.lcdui.CustomItem.class) return new String[0];
		if (b == javax.microedition.lcdui.List.class) return new String[]{"listType"};
		if (b == javax.microedition.lcdui.ChoiceGroup.class) return new String[]{"choiceType"};
		if (b == javax.microedition.lcdui.TextBox.class || b == javax.microedition.lcdui.TextField.class)
			return new String[]{"textField.maxSize", "textField.constraints"};
		if (b == javax.microedition.lcdui.StringItem.class) return new String[]{"appearanceMode"};
		if (b == javax.microedition.lcdui.ImageItem.class) return new String[]{"layoutmode", "appearanceMode"};
		if (b == javax.microedition.lcdui.Gauge.class) return new String[]{"interactive", "maxValue", "value"};
		if (b == javax.microedition.lcdui.DateField.class) return new String[]{"mode"};
		if (b == javax.microedition.lcdui.Spacer.class) return new String[]{"width", "height"};
		return null;
	}

	private static Class<?>[] formTypes(Class<?> b) {
		Class<?> s = String.class, i = int.class;
		if (b == javax.microedition.lcdui.Form.class || b == javax.microedition.lcdui.Alert.class
				|| b == javax.microedition.lcdui.CustomItem.class) return new Class<?>[]{s};
		if (b == javax.microedition.lcdui.TextBox.class || b == javax.microedition.lcdui.TextField.class) return new Class<?>[]{s, s, i, i};
		if (b == javax.microedition.lcdui.StringItem.class) return new Class<?>[]{s, s, i};
		if (b == javax.microedition.lcdui.ImageItem.class) return new Class<?>[]{s, Image.class, i, s, i};
		if (b == javax.microedition.lcdui.Gauge.class) return new Class<?>[]{s, boolean.class, i, i};
		if (b == javax.microedition.lcdui.Spacer.class) return new Class<?>[]{i, i};
		return new Class<?>[]{s, i};
	}

	/** A list's or a form's field that is the game's doing, not its view's. */
	private static boolean formData(Field f) {
		Class<?> t = f.getType();
		if (t.isPrimitive()) {
			String n = f.getName();
			return !Modifier.isFinal(f.getModifiers()) && !n.equals("tickerMode") && !n.equals("labelmode") && !n.equals("spinnerInitialized");
		}
		return t == String.class || t == Image.class || t == Font.class || t == Command.class || t == Command[].class || t == Ticker.class
				|| t == Calendar.class || t == javax.microedition.lcdui.AlertType.class || Displayable.class.isAssignableFrom(t)
				|| javax.microedition.lcdui.Item.class.isAssignableFrom(t) || t.isInterface() && t.getName().startsWith("javax.microedition.lcdui.");
	}

	/** The runtime's own that a game asks "is it this one" of. */
	private static final Object[] CONSTANTS = {javax.microedition.lcdui.List.SELECT_COMMAND, javax.microedition.lcdui.Alert.DISMISS_COMMAND,
			javax.microedition.lcdui.AlertType.ALARM, javax.microedition.lcdui.AlertType.CONFIRMATION, javax.microedition.lcdui.AlertType.ERROR,
			javax.microedition.lcdui.AlertType.INFO, javax.microedition.lcdui.AlertType.WARNING};

	private static int constant(Object o) {
		for (int i = 0; i < CONSTANTS.length; i++) if (CONSTANTS[i] == o) return i;
		return -1;
	}

	private static boolean isGame(Class<?> c) {
		return c.getClassLoader() instanceof AppClassLoader;
	}

	private static Class<?> base(Class<?> c) {
		while (isGame(c)) c = c.getSuperclass();
		return c;
	}

	private static boolean hasInit(Class<?> c) {
		try {
			c.getDeclaredMethod(Freezer.HAS_CLINIT);
			return true;
		} catch (NoSuchMethodException e) {
			return false;
		}
	}

	private static final Map<Class<?>, Field[][]> known = new HashMap<>();

	private static synchronized Field[] fields(Class<?> c, boolean statics) {
		Field[][] f = known.get(c);
		if (f == null) {
			List<Field> s = new ArrayList<>(), o = new ArrayList<>();
			for (Field x : c.getDeclaredFields()) {
				int m = x.getModifiers();
				if (Modifier.isStatic(m) && Modifier.isFinal(m)) continue; // a constant
				x.setAccessible(true);
				(Modifier.isStatic(m) ? s : o).add(x);
			}
			known.put(c, f = new Field[][]{s.toArray(new Field[0]), o.toArray(new Field[0])});
		}
		return f[statics ? 0 : 1];
	}

	/** The last game's loader gone: its classes forgotten. */
	public static synchronized void forget() {
		known.keySet().removeIf(State::isGame);
	}

	private static Field find(Class<?> c, String name) throws IOException {
		for (Class<?> x = c; x != null; x = x.getSuperclass()) {
			try {
				Field f = x.getDeclaredField(name);
				f.setAccessible(true);
				return f;
			} catch (NoSuchFieldException ignored) {
			}
		}
		throw new IOException("no " + name + " in " + c.getName());
	}

	static Object get(Object o, String name) throws IOException {
		try {
			return find(runtime(o), name).get(o);
		} catch (IllegalAccessException e) {
			throw new IOException(e);
		}
	}

	private static Object get(Object o, Class<?> c, String name) throws IOException {
		try {
			return find(c, name).get(o);
		} catch (IllegalAccessException e) {
			throw new IOException(e);
		}
	}

	static void set(Object o, String name, Object v) throws IOException {
		try {
			find(runtime(o), name).set(o, v);
		} catch (IllegalAccessException e) {
			throw new IOException(e);
		}
	}

	/** Past the game's own classes, which may have fields of the same names. */
	private static Class<?> runtime(Object o) {
		return base(o.getClass());
	}

	private static Object call(Class<?> c, Class<?>[] types, Object... args) throws IOException {
		try {
			Constructor<?> k = c.getDeclaredConstructor(types);
			k.setAccessible(true);
			return k.newInstance(args);
		} catch (ReflectiveOperationException e) {
			throw new IOException(e);
		}
	}

	private static void text(DataOutputStream s, String t) throws IOException {
		s.writeInt(t.length());
		s.writeChars(t);
	}

	private static String text(DataInputStream s) throws IOException {
		byte[] b = new byte[s.readInt() * 2];
		s.readFully(b);
		return new String(b, java.nio.charset.StandardCharsets.UTF_16BE);
	}
}
