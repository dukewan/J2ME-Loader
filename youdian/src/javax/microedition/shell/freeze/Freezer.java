/*
 * 游典: 即时存档 for Java games, the install-time half. Licensed under the Apache License, Version 2.0.
 */
package javax.microedition.shell.freeze;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.Interpreter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rewrites a game so its threads can be taken off the stack and put back. Android runs the game's code as its own:
 * no one can copy a thread's stack from outside, so the game's methods do it themselves. A method that may be
 * waiting (it sleeps, waits for a lock's signal or for the screen, or calls one that does) gets, after each such
 * call, "leaving? then hand over my variables and return", and, as it starts, "coming back? then take them and go
 * on at that call". Only those: in a usual game a few in a hundred.
 *
 * Besides: java.lang.Thread is {@link GameThread} (Android's can't be made again as it was), wait / notify and the
 * clock are {@link Freeze}'s, and a class's static fields can be put back (none is final).
 *
 * The line numbers of a rewritten method are its calls' numbers ({@link Freeze#SITE} on): a stack says by them
 * whether every method on it can leave.
 */
public final class Freezer implements Opcodes {
	/** Part of every state: one from another version's rewriting doesn't fit. */
	public static final int VERSION = 1;
	/** Goes up when games are to be converted again and their states still fit (a method more rewritten). */
	public static final int AGAIN = 2; // 2: SpeedControl.sleep (变速 jars) as Thread.sleep

	private static final String THREAD = "java/lang/Thread";
	private static final String GAME_THREAD = "javax/microedition/shell/freeze/GameThread";
	private static final String FREEZE = "javax/microedition/shell/freeze/Freeze";
	private static final String OBJECT = "java/lang/Object";
	/** An (empty) static method of this name: the class has a static initializer. */
	static final String HAS_CLINIT = "$yd$init";

	private final Map<String, ClassNode> classes = new HashMap<>();
	private final Map<String, MethodNode> methods = new HashMap<>();
	private final Set<String> waiting = new HashSet<>();
	private final Map<String, List<String>> subs = new HashMap<>();
	private final Map<String, Boolean> canvases = new HashMap<>();
	private final ClassLoader api;
	/** What was left as it was, and why (for the log). */
	public final List<String> left = new ArrayList<>();
	public int changed;

	public Freezer(ClassLoader api) {
		this.api = api;
	}

	/** Every class of the game, as {@link #rewrite} will get it. */
	public void add(byte[] data) {
		ClassNode c = new ClassNode();
		new ClassReader(data).accept(c, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		classes.put(c.name, c);
	}

	/** All are in: which methods may be waiting. */
	public void plan() {
		for (ClassNode c : classes.values()) {
			subs.computeIfAbsent(c.superName, k -> new ArrayList<>()).add(c.name);
			for (String i : c.interfaces) subs.computeIfAbsent(i, k -> new ArrayList<>()).add(c.name);
			for (MethodNode m : c.methods) methods.put(c.name + "." + m.name + m.desc, m);
		}
		Map<String, Set<String>> callers = new HashMap<>();
		ArrayDeque<String> todo = new ArrayDeque<>();
		for (ClassNode c : classes.values()) {
			for (MethodNode m : c.methods) {
				String me = c.name + "." + m.name + m.desc;
				for (AbstractInsnNode n : m.instructions) {
					if (!(n instanceof MethodInsnNode)) continue;
					MethodInsnNode q = (MethodInsnNode) n;
					if (leaf(q) != null) {
						if (waiting.add(me)) todo.add(me);
						continue;
					}
					for (String t : targets(q)) callers.computeIfAbsent(t, k -> new HashSet<>()).add(me);
				}
			}
		}
		while (!todo.isEmpty()) {
			for (String x : callers.getOrDefault(todo.poll(), Collections.emptySet())) if (waiting.add(x)) todo.add(x);
		}
	}

	/** The game's methods a call may reach. */
	private Set<String> targets(MethodInsnNode q) {
		Set<String> out = new HashSet<>();
		String sig = "." + q.name + q.desc;
		String o = q.owner;
		while (o != null && classes.containsKey(o)) {
			if (methods.containsKey(o + sig)) {
				out.add(o + sig);
				break;
			}
			o = classes.get(o).superName;
		}
		if (q.getOpcode() == INVOKEVIRTUAL || q.getOpcode() == INVOKEINTERFACE) {
			ArrayDeque<String> d = new ArrayDeque<>();
			Set<String> seen = new HashSet<>();
			d.add(q.owner);
			while (!d.isEmpty()) {
				for (String s : subs.getOrDefault(d.poll(), Collections.emptyList())) {
					if (!seen.add(s)) continue;
					if (methods.containsKey(s + sig)) out.add(s + sig);
					d.add(s);
				}
			}
		}
		return out;
	}

	/** {@link Freeze}'s stand-in for a call that waits; null for any other. */
	private String[] leaf(MethodInsnNode q) {
		boolean thread = isA(q.owner, THREAD) || isA(q.owner, GAME_THREAD);
		if (thread && q.getOpcode() == INVOKESTATIC && q.name.equals("sleep")) return new String[]{"sleep", q.desc};
		if (thread && q.getOpcode() == INVOKESTATIC && q.name.equals("yield") && q.desc.equals("()V")) return new String[]{"pause", q.desc};
		if (thread && q.name.equals("join") && q.desc.endsWith(")V")) {
			return new String[]{"join", "(L" + GAME_THREAD + ";" + q.desc.substring(1)};
		}
		if (q.getOpcode() == INVOKEVIRTUAL && q.name.equals("wait")
				&& (q.desc.equals("()V") || q.desc.equals("(J)V") || q.desc.equals("(JI)V"))) {
			return new String[]{"await", "(L" + OBJECT + ";" + q.desc.substring(1)};
		}
		if (q.name.equals("serviceRepaints") && q.desc.equals("()V") && targets(q).isEmpty() && isCanvas(q.owner)) {
			return new String[]{"serviceRepaints", "(L" + OBJECT + ";)V"};
		}
		return null;
	}

	private boolean isA(String name, String base) {
		for (String c = name; c != null; c = classes.containsKey(c) ? classes.get(c).superName : null) {
			if (c.equals(base)) return true;
		}
		return false;
	}

	private boolean isCanvas(String name) {
		String c = name;
		while (classes.containsKey(c)) c = classes.get(c).superName;
		return canvases.computeIfAbsent(c, k -> {
			try {
				Class<?> x = Class.forName(k.replace('/', '.'), false, api);
				for (; x != null; x = x.getSuperclass()) if (x.getName().equals("javax.microedition.lcdui.Canvas")) return true;
			} catch (Throwable ignored) {
			}
			return false;
		});
	}

	// ---- A class ------------------------------------------------------------------------------

	public byte[] rewrite(byte[] data) {
		Set<String> skip = new HashSet<>();
		while (true) {
			ClassNode c = new ClassNode();
			new ClassReader(data).accept(c, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			for (MethodNode m : c.methods) {
				String why = null;
				String id = c.name + "." + m.name + m.desc;
				if (waiting.contains(id)) {
					if (m.name.startsWith("<")) why = "constructor";
					else if (m.instructions.size() == 0) why = null;
					else if (skip.contains(m.name + m.desc)) why = "too large";
					else {
						MethodNode copy = new MethodNode(ASM9, m.access, m.name, m.desc, m.signature, m.exceptions.toArray(new String[0]));
						m.accept(copy);
						try {
							why = weave(c.name, copy);
							if (why == null) {
								m.instructions = copy.instructions;
								m.tryCatchBlocks = copy.tryCatchBlocks;
								m.maxLocals = copy.maxLocals;
								m.maxStack = copy.maxStack;
								changed++;
							}
						} catch (AnalyzerException | RuntimeException e) {
							why = "not understood: " + e;
						}
					}
					if (why != null) {
						left.add(id + ": " + why);
						unmoved(m);
					}
				}
				swap(m);
			}
			statics(c);
			if (c.superName.equals(THREAD)) c.superName = GAME_THREAD;
			for (FieldNode f : c.fields) f.desc = type(f.desc);
			try {
				ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
				c.accept(w);
				return w.toByteArray();
			} catch (org.objectweb.asm.MethodTooLargeException e) {
				if (!skip.add(e.getMethodName() + e.getDescriptor())) throw e;
			}
		}
	}

	/** A method left as it was says so by its lines: without any, Android gives an instruction's place in the method
	 *  for its line, and one far enough down read as a call it can leave at ({@link Freeze#SITE}). */
	private static void unmoved(MethodNode m) {
		if (m.instructions.size() == 0) return;
		LabelNode top = new LabelNode();
		m.instructions.insert(new LineNumberNode(1, top));
		m.instructions.insert(top);
	}

	/** What can't throw: an exception's range of a lock's often runs past the letting go, over the jump out. */
	private static boolean quiet(int op) {
		return op < 0 || op <= DCONST_1 || op == BIPUSH || op == SIPUSH || (op >= ILOAD && op <= ALOAD) || (op >= ISTORE && op <= ASTORE)
				|| (op >= POP && op <= SWAP) || op == IINC || (op >= IFEQ && op <= GOTO) || op == TABLESWITCH || op == LOOKUPSWITCH
				|| (op >= IRETURN && op <= RETURN) || op == IFNULL || op == IFNONNULL;
	}

	private static String type(String desc) {
		return desc.replace("L" + THREAD + ";", "L" + GAME_THREAD + ";");
	}

	private static String name(String internal) {
		return internal.startsWith("[") ? type(internal) : internal.equals(THREAD) ? GAME_THREAD : internal;
	}

	/** The stand-ins, everywhere: threads, locks' signals, the clock; the waiting calls [weave] didn't take. */
	private void swap(MethodNode m) {
		m.desc = type(m.desc);
		for (AbstractInsnNode n : m.instructions.toArray()) {
			if (n instanceof MethodInsnNode) {
				MethodInsnNode q = (MethodInsnNode) n;
				String[] leaf = q.owner.equals(FREEZE) ? null : leaf(q);
				if (leaf != null) {
					q.setOpcode(INVOKESTATIC);
					q.owner = FREEZE;
					q.name = leaf[0];
					q.desc = leaf[1];
				} else if (q.owner.equals("java/lang/System") && q.name.equals("currentTimeMillis")) {
					q.owner = FREEZE;
					q.name = "now";
				} else if (q.getOpcode() == INVOKEVIRTUAL && q.desc.equals("()V") && (q.name.equals("notify") || q.name.equals("notifyAll"))) {
					q.setOpcode(INVOKESTATIC);
					q.owner = FREEZE;
					q.name = q.name.equals("notify") ? "signal" : "signalAll";
					q.desc = "(L" + OBJECT + ";)V";
				}
				q.owner = name(q.owner);
				q.desc = type(q.desc);
			} else if (n instanceof FieldInsnNode) {
				((FieldInsnNode) n).desc = type(((FieldInsnNode) n).desc);
			} else if (n instanceof TypeInsnNode) {
				((TypeInsnNode) n).desc = name(((TypeInsnNode) n).desc);
			} else if (n instanceof MultiANewArrayInsnNode) {
				((MultiANewArrayInsnNode) n).desc = type(((MultiANewArrayInsnNode) n).desc);
			}
		}
	}

	/** Static fields that can be put back, and an initializer that says it ran and stays out of a state's way. */
	private void statics(ClassNode c) {
		if ((c.access & ACC_INTERFACE) != 0) return;
		for (FieldNode f : c.fields) if (f.value == null) f.access &= ~ACC_FINAL;
		for (MethodNode m : c.methods) {
			if (!m.name.equals("<clinit>")) continue;
			InsnList l = new InsnList();
			LabelNode go = new LabelNode();
			l.add(new LdcInsnNode(c.name.replace('/', '.')));
			l.add(new MethodInsnNode(INVOKESTATIC, FREEZE, "starts", "(Ljava/lang/String;)Z", false));
			l.add(new JumpInsnNode(IFNE, go));
			l.add(new InsnNode(RETURN));
			l.add(go);
			m.instructions.insert(l);
			MethodNode mark = new MethodNode(ACC_STATIC | ACC_PRIVATE | ACC_SYNTHETIC, HAS_CLINIT, "()V", null, null);
			mark.instructions.add(new InsnNode(RETURN));
			c.methods.add(mark);
			return;
		}
	}

	// ---- A method that may be waiting -----------------------------------------------------------

	private static final class Site {
		MethodInsnNode call;
		Flow at;
		int args;
		boolean leaf;
		LabelNode label = new LabelNode();
	}

	/** Null when done; else why this one stays as it was. */
	private String weave(String owner, MethodNode m) throws AnalyzerException {
		boolean isStatic = (m.access & ACC_STATIC) != 0;
		// Its variable 0 used again for something else (obfuscators do): `this` kept in one of its own.
		boolean ownThis = false;
		for (AbstractInsnNode n : m.instructions) {
			if (n.getOpcode() == JSR || n.getOpcode() == RET) return "jsr";
			if (!isStatic && n instanceof VarInsnNode && n.getOpcode() >= ISTORE && ((VarInsnNode) n).var == 0) ownThis = true;
		}
		Types types = new Types();
		Analyzer<BasicValue> z = new Analyzer<BasicValue>(types) {
			@Override
			protected Frame<BasicValue> newFrame(int locals, int stack) {
				return new Flow(locals, stack);
			}

			@Override
			protected Frame<BasicValue> newFrame(Frame<? extends BasicValue> f) {
				return new Flow(f);
			}

			/** Taking and letting go a lock doesn't throw; what a catch-all nearer by takes doesn't reach the ones after it. */
			@Override
			protected boolean newControlFlowExceptionEdge(int at, TryCatchBlockNode block) {
				int op = m.instructions.get(at).getOpcode();
				if (op == MONITORENTER || op == MONITOREXIT || quiet(op)) return false;
				for (TryCatchBlockNode b : m.tryCatchBlocks) {
					if (b == block) return true;
					if (b.type == null && m.instructions.indexOf(b.start) <= at && at < m.instructions.indexOf(b.end)) return false;
				}
				return true;
			}
		};
		Frame<BasicValue>[] frames = z.analyze(owner, m);
		AbstractInsnNode[] code = m.instructions.toArray();
		List<Site> sites = new ArrayList<>();
		List<AbstractInsnNode> enters = new ArrayList<>();
		for (int i = 0; i < code.length; i++) {
			if (frames[i] != null && ((Flow) frames[i]).torn) return "locks not paired";
			if (code[i].getOpcode() == MONITORENTER) enters.add(code[i]);
			if (!(code[i] instanceof MethodInsnNode) || frames[i] == null) continue;
			MethodInsnNode q = (MethodInsnNode) code[i];
			boolean leaf = leaf(q) != null;
			if (!leaf) {
				boolean may = false;
				for (String t : targets(q)) may |= waiting.contains(t);
				if (!may) continue;
			}
			Flow f = (Flow) frames[i];
			LabelNode here = new LabelNode();
			boolean raw = q.name.equals("<init>");
			for (int s = 0; s < f.getStackSize(); s++) raw |= f.getStack(s) instanceof Raw;
			if (raw || sites.size() > 2000) {
				// Not here: a line that says so.
				m.instructions.insertBefore(q, here);
				m.instructions.insertBefore(q, new LineNumberNode(1, here));
				continue;
			}
			Site s = new Site();
			s.call = q;
			s.at = f;
			s.leaf = leaf;
			s.args = Type.getArgumentTypes(q.desc).length + (q.getOpcode() == INVOKESTATIC ? 0 : 1);
			sites.add(s);
		}
		if (sites.isEmpty()) return "no call it can leave at";

		// The locks it holds, each kept in a variable of its own.
		int firstLock = m.maxLocals;
		for (AbstractInsnNode e : enters) {
			InsnList l = new InsnList();
			l.add(new InsnNode(DUP));
			l.add(new VarInsnNode(ASTORE, firstLock + enters.indexOf(e)));
			m.instructions.insertBefore(e, l);
		}
		m.maxLocals += enters.size();
		int self = ownThis ? m.maxLocals++ : 0;

		LabelNode begin = new LabelNode();
		LabelNode[] back = new LabelNode[sites.size()];
		InsnList tail = new InsnList();
		for (int k = 0; k < sites.size(); k++) {
			Site s = sites.get(k);
			back[k] = new LabelNode();
			LabelNode go = new LabelNode(), out = new LabelNode();
			m.instructions.insertBefore(s.call, s.label);
			m.instructions.insertBefore(s.call, new LineNumberNode(Freeze.SITE + k, s.label));
			InsnList after = new InsnList();
			after.add(new FieldInsnNode(GETSTATIC, FREEZE, "any", "Z"));
			after.add(new JumpInsnNode(IFEQ, go));
			after.add(freeze("leaving", "()Z"));
			after.add(new JumpInsnNode(IFNE, out));
			after.add(go);
			m.instructions.insert(s.call, after);

			// Leaving.
			int below = s.at.getStackSize() - s.args;
			tail.add(out);
			Type ret = Type.getReturnType(s.call.desc);
			if (ret.getSize() > 0) tail.add(new InsnNode(ret.getSize() == 2 ? POP2 : POP));
			tail.add(freeze("callee", "()V"));
			for (int i = below - 1; i >= 0; i--) {
				BasicValue v = s.at.getStack(i);
				if (isNull(v)) tail.add(new InsnNode(POP));
				else tail.add(put(v));
			}
			int locals = s.at.getLocals();
			for (int i = 0; i < locals; i++) {
				BasicValue v = s.at.getLocal(i);
				if (!kept(v)) continue;
				tail.add(new VarInsnNode(v.getType().getOpcode(ILOAD), i));
				tail.add(put(v));
			}
			for (int e : s.at.locks) {
				tail.add(new VarInsnNode(ALOAD, firstLock + enters.indexOf(code[e])));
				tail.add(freeze("putA", "(Ljava/lang/Object;)V"));
			}
			for (int i = s.at.locks.length - 1; i >= 0; i--) {
				tail.add(new VarInsnNode(ALOAD, firstLock + enters.indexOf(code[s.at.locks[i]])));
				tail.add(new InsnNode(MONITOREXIT));
			}
			tail.add(isStatic ? new InsnNode(ACONST_NULL) : new VarInsnNode(ALOAD, self));
			tail.add(number(k));
			tail.add(freeze("left", "(Ljava/lang/Object;I)V"));
			Type mine = Type.getReturnType(m.desc);
			if (mine.getSort() != Type.VOID) tail.add(zero(mine));
			tail.add(new InsnNode(mine.getOpcode(IRETURN)));

			// Coming back.
			tail.add(back[k]);
			for (int i = s.at.locks.length - 1; i >= 0; i--) {
				tail.add(freeze("takeA", "()Ljava/lang/Object;"));
				tail.add(new VarInsnNode(ASTORE, firstLock + enters.indexOf(code[s.at.locks[i]])));
			}
			for (int e : s.at.locks) {
				tail.add(new VarInsnNode(ALOAD, firstLock + enters.indexOf(code[e])));
				tail.add(new InsnNode(MONITORENTER));
			}
			for (int i = locals - 1; i >= 0; i--) {
				BasicValue v = s.at.getLocal(i);
				if (isNull(v)) {
					tail.add(new InsnNode(ACONST_NULL));
				} else if (!kept(v)) {
					continue;
				} else {
					take(tail, v);
				}
				tail.add(new VarInsnNode(v.getType().getOpcode(ISTORE), i));
			}
			for (int i = 0; i < below; i++) {
				BasicValue v = s.at.getStack(i);
				if (isNull(v)) tail.add(new InsnNode(ACONST_NULL));
				else take(tail, v);
			}
			tail.add(freeze("takeA", "()Ljava/lang/Object;"));
			if (s.leaf || s.call.getOpcode() == INVOKESTATIC) {
				tail.add(new InsnNode(POP));
			}
			if (s.call.getOpcode() != INVOKESTATIC) {
				if (s.leaf) tail.add(new InsnNode(ACONST_NULL));
				tail.add(new TypeInsnNode(CHECKCAST, s.call.owner));
			}
			for (Type a : Type.getArgumentTypes(s.call.desc)) tail.add(zero(a));
			tail.add(new JumpInsnNode(GOTO, s.label));
		}
		InsnList head = new InsnList();
		if (ownThis) {
			head.add(new VarInsnNode(ALOAD, 0));
			head.add(new VarInsnNode(ASTORE, self));
		}
		head.add(new FieldInsnNode(GETSTATIC, FREEZE, "any", "Z"));
		head.add(new JumpInsnNode(IFEQ, begin));
		head.add(freeze("returning", "()Z"));
		head.add(new JumpInsnNode(IFEQ, begin));
		head.add(freeze("site", "()I"));
		head.add(new TableSwitchInsnNode(0, back.length - 1, begin, back));
		head.add(begin);
		m.instructions.insert(head);
		m.instructions.add(tail);
		return null;
	}

	private static MethodInsnNode freeze(String name, String desc) {
		return new MethodInsnNode(INVOKESTATIC, FREEZE, name, desc, false);
	}

	private static boolean isNull(BasicValue v) {
		return v.getType() != null && v.getType().equals(BasicInterpreter.NULL_TYPE);
	}

	private static boolean kept(BasicValue v) {
		return v != BasicValue.UNINITIALIZED_VALUE && v.getType() != null && !(v instanceof Raw) && !isNull(v)
				&& v.getType().getSort() != Type.VOID;
	}

	private static AbstractInsnNode put(BasicValue v) {
		switch (v.getType().getSort()) {
			case Type.LONG: return freeze("putJ", "(J)V");
			case Type.FLOAT: return freeze("putF", "(F)V");
			case Type.DOUBLE: return freeze("putD", "(D)V");
			case Type.OBJECT:
			case Type.ARRAY: return freeze("putA", "(Ljava/lang/Object;)V");
			default: return freeze("putI", "(I)V");
		}
	}

	private static void take(InsnList l, BasicValue v) {
		switch (v.getType().getSort()) {
			case Type.LONG: l.add(freeze("takeJ", "()J")); break;
			case Type.FLOAT: l.add(freeze("takeF", "()F")); break;
			case Type.DOUBLE: l.add(freeze("takeD", "()D")); break;
			case Type.OBJECT:
			case Type.ARRAY:
				l.add(freeze("takeA", "()Ljava/lang/Object;"));
				if (!v.getType().getInternalName().equals(OBJECT)) {
					l.add(new TypeInsnNode(CHECKCAST, v.getType().getInternalName()));
				}
				break;
			default: l.add(freeze("takeI", "()I"));
		}
	}

	private static AbstractInsnNode zero(Type t) {
		switch (t.getSort()) {
			case Type.LONG: return new InsnNode(LCONST_0);
			case Type.FLOAT: return new InsnNode(FCONST_0);
			case Type.DOUBLE: return new InsnNode(DCONST_0);
			case Type.OBJECT:
			case Type.ARRAY: return new InsnNode(ACONST_NULL);
			default: return new InsnNode(ICONST_0);
		}
	}

	private static AbstractInsnNode number(int n) {
		return n < 6 ? new InsnNode(ICONST_0 + n) : n < 128 ? new IntInsnNode(BIPUSH, n) : new IntInsnNode(SIPUSH, n);
	}

	// ---- What every variable is at a call ------------------------------------------------------

	/** An object made but not yet constructed: it can't be handed over. */
	private static final class Raw extends BasicValue {
		final AbstractInsnNode made;

		Raw(Type t, AbstractInsnNode made) {
			super(t);
			this.made = made;
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof Raw && ((Raw) o).made == made;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(made);
		}
	}

	/** A frame that also knows the locks held (their monitorenters, in order). */
	private static final class Flow extends Frame<BasicValue> {
		int[] locks = {};
		boolean torn;
		/** Set by Types as it goes: the index of the instruction being run. */

		Flow(int locals, int stack) {
			super(locals, stack);
		}

		Flow(Frame<? extends BasicValue> f) {
			super(f);
			init(f);
		}

		@Override
		public Frame<BasicValue> init(Frame<? extends BasicValue> f) {
			super.init(f);
			locks = ((Flow) f).locks;
			torn = ((Flow) f).torn;
			return this;
		}

		@Override
		public void execute(AbstractInsnNode n, Interpreter<BasicValue> in) throws AnalyzerException {
			if (n.getOpcode() == MONITORENTER) {
				locks = Arrays.copyOf(locks, locks.length + 1);
				locks[locks.length - 1] = index(n);
			} else if (n.getOpcode() == MONITOREXIT) {
				if (locks.length == 0) torn = true;
				else locks = Arrays.copyOf(locks, locks.length - 1);
			}
			Raw made = null;
			if (n.getOpcode() == INVOKESPECIAL && ((MethodInsnNode) n).name.equals("<init>")) {
				BasicValue v = getStack(getStackSize() - 1 - Type.getArgumentTypes(((MethodInsnNode) n).desc).length);
				if (v instanceof Raw) made = (Raw) v;
			}
			super.execute(n, in);
			if (made != null) {
				BasicValue done = new BasicValue(made.getType());
				for (int i = 0; i < getLocals(); i++) if (made.equals(getLocal(i))) setLocal(i, done);
				for (int i = 0; i < getStackSize(); i++) if (made.equals(getStack(i))) setStack(i, done);
			}
		}

		private static int index(AbstractInsnNode n) {
			int i = 0;
			for (AbstractInsnNode p = n.getPrevious(); p != null; p = p.getPrevious()) i++;
			return i;
		}

		@Override
		public boolean merge(Frame<? extends BasicValue> f, Interpreter<BasicValue> in) throws AnalyzerException {
			boolean was = torn;
			if (!Arrays.equals(locks, ((Flow) f).locks)) torn = true;
			return super.merge(f, in) | torn != was;
		}
	}

	private final class Types extends BasicInterpreter {
		Types() {
			super(ASM9);
		}

		@Override
		public BasicValue newValue(Type t) {
			if (t == null) return BasicValue.UNINITIALIZED_VALUE;
			if (t.getSort() == Type.OBJECT || t.getSort() == Type.ARRAY) return new BasicValue(t);
			return super.newValue(t);
		}

		@Override
		public BasicValue newOperation(AbstractInsnNode n) throws AnalyzerException {
			if (n.getOpcode() == NEW) return new Raw(Type.getObjectType(((TypeInsnNode) n).desc), n);
			return super.newOperation(n);
		}

		@Override
		public BasicValue binaryOperation(AbstractInsnNode n, BasicValue a, BasicValue b) throws AnalyzerException {
			if (n.getOpcode() == AALOAD) {
				Type t = a.getType();
				if (t != null && t.getSort() == Type.ARRAY) return newValue(Type.getType(t.getDescriptor().substring(1)));
				return isNull(a) ? a : new BasicValue(Type.getObjectType(OBJECT));
			}
			return super.binaryOperation(n, a, b);
		}

		@Override
		public BasicValue merge(BasicValue a, BasicValue b) {
			if (a.equals(b)) return a;
			if (a instanceof Raw || b instanceof Raw || !a.isReference() || !b.isReference()) return BasicValue.UNINITIALIZED_VALUE;
			if (isNull(a)) return b;
			if (isNull(b)) return a;
			return new BasicValue(common(a.getType(), b.getType()));
		}

		private Type common(Type a, Type b) {
			if (a.getSort() == Type.ARRAY && b.getSort() == Type.ARRAY) {
				Type x = Type.getType(a.getDescriptor().substring(1)), y = Type.getType(b.getDescriptor().substring(1));
				boolean refs = x.getSort() >= Type.ARRAY && y.getSort() >= Type.ARRAY;
				return refs ? Type.getType("[" + common(x, y).getDescriptor()) : Type.getObjectType(OBJECT);
			}
			if (a.getSort() == Type.ARRAY || b.getSort() == Type.ARRAY) return Type.getObjectType(OBJECT);
			List<String> up = new ArrayList<>();
			for (String c = a.getInternalName(); c != null; c = superOf(c)) up.add(c);
			for (String c = b.getInternalName(); c != null; c = superOf(c)) if (up.contains(c)) return Type.getObjectType(c);
			return Type.getObjectType(OBJECT);
		}
	}

	private String superOf(String c) {
		ClassNode n = classes.get(c);
		if (n != null) return (n.access & ACC_INTERFACE) != 0 ? OBJECT : n.superName;
		if (c.equals(OBJECT)) return null;
		try {
			Class<?> s = Class.forName(c.replace('/', '.'), false, api).getSuperclass();
			return s == null ? OBJECT : s.getName().replace('.', '/');
		} catch (Throwable e) {
			return OBJECT;
		}
	}
}
