package ru.woesss.j2me.installer;

/**
 * Some jars shared online went through another J2ME Loader build's 变速 converter, which rewrote the game's
 * Thread.sleep(ms) calls into SpeedControl.sleep(ms). Without this class every such game falls over with
 * NoClassDefFoundError as it starts (Pocket BLOCK 1219-T93AD: (初章)魔界X-死亡之翼 and the rest). Here it sleeps
 * as the game meant to; 游典's own 加速 speeds the game up from outside.
 */
public final class SpeedControl {
	private SpeedControl() {}

	public static void sleep(long ms) throws InterruptedException {
		Thread.sleep(ms);
	}

	public static void sleep(long ms, int nanos) throws InterruptedException {
		Thread.sleep(ms, nanos);
	}
}
