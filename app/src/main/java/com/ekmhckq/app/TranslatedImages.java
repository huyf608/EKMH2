package com.ekmhckq.app;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 翻译后的图片（缓存）：缓存保留期内可保存到 Download/DSH-Go/已翻译图片，过期自动消失 */
public final class TranslatedImages {

	/** 缓存保留时间：3 天（到点后未保存的译文自动清理） */
	public static final long KEEP_MS = 3L * 24L * 3600L * 1000L;
	private static final String SAVE_DIR = "/sdcard/Download/DSH-Go/已翻译图片";

	private TranslatedImages() { }

	public static File root(Context c) {
		return new File(c.getCacheDir(), "translated");
	}

	/** 倒计时私有目录（不显示；放 未保存xxx章节.zip + 时间戳标记；到期强清） */
	public static File pendingDir(Context c) {
		File d = new File(c.getFilesDir(), "translated_pending");
		d.mkdirs();
		return d;
	}

	/** 已保存私有目录（放 已保存xxx章节.zip） */
	public static File savedDir(Context c) {
		File d = new File(c.getFilesDir(), "translated_saved");
		d.mkdirs();
		return d;
	}

	public static File pendingZip(Context c, String name) {
		return new File(pendingDir(c), "未保存" + name + ".zip");
	}

	public static File savedZip(Context c, String name) {
		return new File(savedDir(c), "已保存" + name + ".zip");
	}

	public static boolean isSaved(Context c, String name) {
		return savedZip(c, name).exists();
	}

	/** 把某章译文打包为 未保存xxx章节.zip（含时间戳标记 = 文件修改时间） */
	public static void packageZip(Context c, File outDir, String name) {
		try {
			File zip = pendingZip(c, name);
			if (zip.exists()) { zip.setLastModified(System.currentTimeMillis()); return; }
			File[] fs = outDir.listFiles();
			if (fs == null) return;
			ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip));
			for (File f : fs) {
				if (!f.isFile() || !f.getName().endsWith(".png")) continue;
				zos.putNextEntry(new ZipEntry(f.getName()));
				FileInputStream in = new FileInputStream(f);
				byte[] buf = new byte[1 << 16];
				int n;
				while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
				in.close();
				zos.closeEntry();
			}
			zos.close();
		} catch (Throwable ignored) { }
	}

	/** 保存：从未保存 zip 移到已保存目录并改名 已保存xxx章节.zip */
	public static boolean saveChapter(Context c, String name) {
		try {
			File p = pendingZip(c, name);
			if (!p.exists()) return isSaved(c, name);
			File s = savedZip(c, name);
			if (s.exists()) s.delete();
			if (p.renameTo(s)) return true;
			// 跨目录 rename 失败则复制
			FileInputStream in = new FileInputStream(p);
			FileOutputStream out = new FileOutputStream(s);
			byte[] buf = new byte[1 << 16];
			int n;
			while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
			in.close();
			out.close();
			p.delete();
			return s.exists();
		} catch (Throwable t) {
			return false;
		}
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

	/** 清理过期译文目录 + 到期的未保存 zip */
	public static void purgeExpired(Context c) {
		try {
			long now0 = System.currentTimeMillis();
			File[] zs = pendingDir(c).listFiles();
			if (zs != null) for (File z : zs) {
				if (z.isFile() && now0 - z.lastModified() > KEEP_MS) {
					// 到期强清：未保存 zip 及其缓存译文
					String nm = z.getName();
					if (nm.startsWith("未保存") && nm.endsWith(".zip")) {
						String ch = nm.substring(3, nm.length() - 4);
						File cd = new File(root(c), ch);
						if (cd.isDirectory()) deleteDir(cd);
					}
					z.delete();
				}
			}
		} catch (Throwable ignored) { }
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
