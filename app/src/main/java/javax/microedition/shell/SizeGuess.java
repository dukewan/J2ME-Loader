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

import android.util.Log;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 游典: a game for a phone with its screen lying down (320 × 240: Nokia E62, E71, BlackBerry), told before it is
 * opened. Such a game has its size written in — the numbers 320, 240 one after the other (fillRect(0, 0, 320,
 * 240), createImage(320, 240)) and whole-screen pictures of that size — and says it nowhere else; opened at
 * 240 × 320 it is cut off or black (the owner, 12-23, on the Nova: 合金弹头, Puzzle Quest 2). Of 105 games on
 * the Nova some 80 are; of 158 others none is surely taken for one.
 */
final class SizeGuess {
	/** Not / perhaps (one sign: {@link SizeProbe} still looks) / surely. */
	static final int NO = 0, PERHAPS = 1, SURE = 2;

	private int wide, tall, small;

	private SizeGuess() {
	}

	/** [rom]: the .jar, or the .jad beside it. */
	static int landscape(File rom) {
		SizeGuess g = new SizeGuess();
		try (ZipFile z = new ZipFile(ru.woesss.j2me.installer.YoudianInstaller.jarOf(rom))) {
			for (ZipEntry e : Collections.list(z.entries())) {
				if (e.isDirectory()) continue;
				byte[] b;
				try (InputStream in = z.getInputStream(e)) {
					b = read(in);
				} catch (IOException bad) {
					continue;
				}
				if (e.getName().endsWith(".class")) g.code(b);
				else g.pictures(b);
			}
		} catch (Throwable e) {
			Log.w("YoudianJ2me", "size of " + rom + ": " + e);
			return NO;
		}
		int is = of(g.wide, g.tall, g.small);
		Log.e("YoudianJ2me", "size guess: 320x240 " + g.wide + ", 240x320 " + g.tall + ", 176 " + g.small + " → " + is);
		return is;
	}

	static int of(int wide, int tall, int small) {
		if (wide >= 2 && wide >= 2 * tall + 1) return SURE;
		// (More often lying down than upright, with both in it — SplitSecond, 2 to 1: 「Orientation not supported」 upright.)
		return wide > tall && small == 0 ? PERHAPS : NO;
	}

	private void size(int w, int h, boolean phone176) {
		if (w == 320 && h == 240) wide++;
		else if (w == 240 && h == 320) tall++;
		else if (phone176 && w == 176 && (h == 208 || h == 220)) small++;
	}

	/** The sizes of the PNGs in [b], packed one after another in a game's own files too. */
	private void pictures(byte[] b) {
		for (int i = 0; i + 24 <= b.length; i++) {
			if (b[i] != (byte) 0x89 || b[i + 1] != 'P' || b[i + 2] != 'N' || b[i + 3] != 'G') continue;
			if (b[i + 12] != 'I' || b[i + 13] != 'H' || b[i + 14] != 'D' || b[i + 15] != 'R') continue;
			size(number(b, i + 16), number(b, i + 20), true);
			i += 23;
		}
	}

	private static int number(byte[] b, int at) {
		return (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | b[at + 3] & 0xFF;
	}

	/** Two numbers pushed one after the other (one instruction between them at most). */
	private void code(byte[] b) {
		try {
			new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9) {
				@Override
				public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
					return new Pairs();
				}
			}, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		} catch (Throwable unreadable) {
			// a class made unreadable on purpose
		}
	}

	private final class Pairs extends MethodVisitor {
		private int before = -1, gap = 9;

		Pairs() {
			super(Opcodes.ASM9);
		}

		private void number(int v) {
			if (++gap <= 2) size(before, v, true);
			before = v;
			gap = 0;
		}

		@Override
		public void visitIntInsn(int opcode, int v) {
			if (opcode == Opcodes.NEWARRAY) gap++;
			else number(v);
		}

		@Override
		public void visitLdcInsn(Object v) {
			if (v instanceof Integer) number((Integer) v);
			else gap++;
		}

		@Override
		public void visitInsn(int opcode) {
			if (opcode >= Opcodes.ICONST_0 && opcode <= Opcodes.ICONST_5) number(opcode - Opcodes.ICONST_0);
			else gap++;
		}

		@Override
		public void visitVarInsn(int opcode, int index) {
			gap++;
		}

		@Override
		public void visitFieldInsn(int opcode, String owner, String name, String desc) {
			gap++;
		}

		@Override
		public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
			gap++;
		}

		@Override
		public void visitTypeInsn(int opcode, String type) {
			gap++;
		}

		@Override
		public void visitJumpInsn(int opcode, Label label) {
			gap += 3;
		}
	}

	private static byte[] read(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] b = new byte[16384];
		for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
		return out.toByteArray();
	}
}
