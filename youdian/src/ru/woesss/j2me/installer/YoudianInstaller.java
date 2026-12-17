package ru.woesss.j2me.installer;

import com.android.dx.command.dexer.Main;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.model.FileHeader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.jar.JarFile;

import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.util.FileUtils;
import ru.playsoftware.j2meloader.util.IOUtils;
import ru.woesss.j2me.jar.Descriptor;

/**
 * 游典: a game installed straight from its .jar (or .jad beside its .jar), without J2ME Loader's
 * app list: the .jar turned into dex in converted/<key>, with its manifest and resources. Done again
 * when the .jar changes (its path, size or time, kept in converted/<key>/source).
 */
public final class YoudianInstaller {
	private static final String SOURCE_FILE = "/source";
	/** "ok": converted so it can be frozen (即时存档); else why not. */
	public static final String FREEZE_FILE = "/freeze";

	private YoudianInstaller() {
	}

	/** The .jar a .jad names (MIDlet-Jar-URL beside it, else the same name), or [rom] itself. */
	public static File jarOf(File rom) throws IOException {
		if (!rom.getName().toLowerCase().endsWith(".jad")) return rom;
		Descriptor jad = new Descriptor(rom, true);
		String url = jad.getJarUrl();
		File dir = rom.getParentFile();
		if (url != null) {
			File named = new File(dir, url.substring(url.lastIndexOf('/') + 1));
			if (named.isFile()) return named;
		}
		String name = rom.getName();
		File same = new File(dir, name.substring(0, name.length() - 4) + ".jar");
		if (same.isFile()) return same;
		throw new IOException("找不到 .jad 对应的 .jar：" + (url != null ? url : same.getName()));
	}

	private static String stamp(File jar) {
		return jar.getAbsolutePath() + "\n" + jar.length() + "\n" + jar.lastModified() + "\n" + Config.RUNTIME_STAMP
				+ "." + javax.microedition.shell.freeze.Freezer.AGAIN;
	}

	/** Whether converted/<key> is the current [rom] already. */
	public static boolean isInstalled(File rom, String key) {
		try {
			File target = new File(Config.getAppDir(), key);
			File source = new File(target, SOURCE_FILE);
			if (!source.isFile() || !new File(target, Config.MIDLET_DEX_FILE).isFile()) return false;
			String was = new String(FileUtils.getBytes(source), StandardCharsets.UTF_8);
			return was.equals(stamp(jarOf(rom)));
		} catch (IOException e) {
			return false;
		}
	}

	/** Converts [rom] into converted/<key>. Throws with why when it can't. */
	public static void install(File rom, String key, File cacheDir) throws IOException, ConverterException {
		File jar = jarOf(rom);
		File target = new File(Config.getAppDir(), key);
		File tmp = new File(Config.getAppDir(), ".tmp-" + key);
		FileUtils.deleteDirectory(tmp);
		if (!tmp.mkdirs()) throw new ConverterException("Can't create directory: " + tmp);
		Descriptor manifest = loadManifest(jar);
		if (rom != jar) {
			Descriptor jad = new Descriptor(rom, true);
			manifest.merge(jad);
		}
		try {
			Main.main(new String[]{"--no-optimize", "--core-library",
					"--output=" + tmp + Config.MIDLET_DEX_FILE, jar.getAbsolutePath()});
		} catch (Throwable e) {
			FileUtils.deleteDirectory(tmp);
			throw new ConverterException("Dexing error", e);
		}
		try (FileOutputStream out = new FileOutputStream(new File(tmp, FREEZE_FILE))) {
			out.write((Main.freezeError == null ? "ok" : Main.freezeError).getBytes(StandardCharsets.UTF_8));
		}
		FileUtils.copyFileUsingChannel(jar, new File(tmp, Config.MIDLET_RES_FILE));
		manifest.writeTo(new File(tmp, Config.MIDLET_MANIFEST_FILE));
		try (FileOutputStream out = new FileOutputStream(new File(tmp, SOURCE_FILE))) {
			out.write(stamp(jar).getBytes(StandardCharsets.UTF_8));
		}
		FileUtils.deleteDirectory(target);
		if (!tmp.renameTo(target)) {
			throw new ConverterException("Can't move '" + tmp + "' to '" + target + "'");
		}
		if (cacheDir != null) FileUtils.clearDirectory(cacheDir);
	}

	public static Descriptor loadManifest(File jar) throws IOException {
		try (ZipFile zip = new ZipFile(jar)) {
			FileHeader header = zip.getFileHeader(JarFile.MANIFEST_NAME);
			if (header == null) {
				throw new IOException("这个 .jar 里没有 " + JarFile.MANIFEST_NAME);
			}
			try (ZipInputStream is = zip.getInputStream(header)) {
				return new Descriptor(new String(IOUtils.toByteArray(is)), false);
			}
		}
	}
}
