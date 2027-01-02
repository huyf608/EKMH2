package com.ekmhckq.app;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** 翻译后的图片（缓存）：缓存保留期内可保存到 Download/DSH-Go/已翻译图片，过期自动消失 */
public final class TranslatedImages {

	/** 缓存保留时间：3 天（到点后未保存的译文自动清理） */
	public static final long KEEP_MS = 3L * 24L * 3600L * 1000L;
	private static final String SAVE_DIR = "/sdcard/Download/DSH-Go/已翻译图片";

	private TranslatedImages() { }

	public static File root(Context c) {
		return new File(c.getCacheDir(), "translated");
	}

	/** 标记该目录为刚生成（刷新倒计时） */
	public static void touch(File dir) {
		try { if (dir != null) dir.setLastModified(System.currentTimeMillis()); } catch (Throwable ignored) { }
	}

	public static long expiry(File dir) {
		long t = dir == null ? 0 : dir.lastModified();
		return t + KEEP_MS;
	}

	public static String countdown(File dir) {
		long left = expiry(dir) - System.currentTimeMillis();
		if (left <= 0) return "已过期";
		long s = left / 1000;
		long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
		if (d > 0) return "还剩 " + d + " 天 " + h + " 小时";
		if (h > 0) return "还剩 " + h + " 小时 " + m + " 分";
		return "还剩 " + m + " 分";
	}

	/** 清理过期译文目录 */
	public static void purgeExpired(Context c) {
		try {
			File[] ds = root(c).listFiles();
			if (ds == null) return;
			long now = System.currentTimeMillis();
			for (File d : ds) {
				if (d.isDirectory() && now - d.lastModified() > KEEP_MS) deleteDir(d);
			}
		} catch (Throwable ignored) { }
	}

	public static int countImages(Context c) {
		int n = 0;
		try {
			File[] ds = root(c).listFiles();
			if (ds == null) return 0;
			for (File d : ds) {
				File[] fs = d.listFiles();
				if (fs == null) continue;
				for (File f : fs) if (f.isFile() && f.getName().endsWith(".png")) n++;
			}
		} catch (Throwable ignored) { }
		return n;
	}

	/** 把某章译文保存到 Download/DSH-Go/已翻译图片/<章名>/ */
	public static int saveAll(File outDir, String name) {
		int n = 0;
		try {
			File dst = new File(SAVE_DIR, name == null ? outDir.getName() : name);
			dst.mkdirs();
			File[] fs = outDir.listFiles();
			if (fs == null) return 0;
			for (File f : fs) {
				if (!f.isFile() || !f.getName().endsWith(".png")) continue;
				File t = new File(dst, f.getName());
				FileInputStream in = new FileInputStream(f);
				FileOutputStream out = new FileOutputStream(t);
				byte[] buf = new byte[1 << 16];
				int r;
				while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
				in.close();
				out.close();
				TranslatedImages.touch(dst);
				n++;
			}
		} catch (Throwable ignored) { }
		return n;
	}

	public static void deleteDir(File d) {
		try {
			File[] fs = d.listFiles();
			if (fs != null) for (File f : fs) {
				if (f.isDirectory()) deleteDir(f);
				else f.delete();
			}
			d.delete();
		} catch (Throwable ignored) { }
	}
}
