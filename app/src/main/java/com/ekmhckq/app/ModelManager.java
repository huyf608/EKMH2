package com.ekmhckq.app;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.net.HttpURLConnection;
import java.net.URL;

/** 翻译模型（GGUF）查找与下载 */
public class ModelManager {

	// 现在用 M2M-100（内置 assets/m2m），不再需要 gguf
	public static final String MODEL_NAME = "m2m";
	// GitHub Release 对 441MB 文件会 500，改走 HuggingFace 镜像
	public static final String MODEL_URL =
			"https://hf-mirror.com/tencent/Hy-MT1.5-1.8B-2bit-GGUF/resolve/main/" + MODEL_NAME;
	public static final String MODEL_DIR = "/sdcard/Download/DSH-Go/hy";

	public interface Callback {
		void onProgress(long done, long total);
		void onDone(File model);
		void onError(String msg);
	}

	/** 在 Download 目录下递归找 .gguf；优先名字带 2bit 的，其次最新的 */
	public static File findGguf() {
		File download = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
		List<File> all = new ArrayList<File>();
		collectGguf(download, all, 0);
		if (all.isEmpty()) return null;
		File best = null;
		for (File f : all) {
			if (f.getName().contains("2bit")) return f;
			if (best == null || f.lastModified() > best.lastModified()) best = f;
		}
		return best;
	}

	private static void collectGguf(File dir, List<File> out, int depth) {
		if (dir == null || depth > 6) return;
		File[] fs = dir.listFiles();
		if (fs == null) return;
		for (File f : fs) {
			if (f.isFile() && f.getName().toLowerCase().endsWith(".gguf")) out.add(f);
		}
		for (File f : fs) {
			if (f.isDirectory()) collectGguf(f, out, depth + 1);
		}
	}

	private static File findGguf(File dir, int depth) {
		if (dir == null || depth > 6) return null;
		File[] fs = dir.listFiles();
		if (fs == null) return null;
		for (File f : fs) {
			if (f.isFile() && f.getName().toLowerCase().endsWith(".gguf")) return f;
		}
		for (File f : fs) {
			if (f.isDirectory()) {
				File r = findGguf(f, depth + 1);
				if (r != null) return r;
			}
		}
		return null;
	}

	/** 已存在则直接返回；否则从 GitHub 下载到 Download/DSH-Go/hy/ */
	public static void ensureModel(final Context c, final Callback cb) {
		final Handler ui = new Handler(Looper.getMainLooper());
		new Thread(new Runnable() {
			@Override
			public void run() {
				File found = findGguf();
				if (found != null) {
					ui.post(() -> cb.onDone(found));
					return;
				}
				File dir = new File(MODEL_DIR);
				dir.mkdirs();
				File dst = new File(dir, MODEL_NAME);
				File tmp = new File(dir, MODEL_NAME + ".part");
				HttpURLConnection conn = null;
				try {
					conn = (HttpURLConnection) new URL(MODEL_URL).openConnection();
					conn.setConnectTimeout(20000);
					conn.setReadTimeout(60000);
					conn.setInstanceFollowRedirects(true);
					conn.connect();
					long total = conn.getContentLengthLong();
					InputStream in = conn.getInputStream();
					FileOutputStream out = new FileOutputStream(tmp);
					byte[] buf = new byte[1 << 16];
					long done = 0;
					int n;
					long last = 0;
					while ((n = in.read(buf)) > 0) {
						out.write(buf, 0, n);
						done += n;
						if (done - last > 512 * 1024) {
							last = done;
							final long d = done, t = total;
							ui.post(() -> cb.onProgress(d, t));
						}
					}
					out.close();
					in.close();
					if (!tmp.renameTo(dst)) {
						// 跨设备 rename 失败时复制
						copy(tmp, dst);
						tmp.delete();
					}
					writeNotice(dir);
					final File f = dst;
					ui.post(() -> cb.onDone(f));
				} catch (Throwable e) {
					ui.post(() -> cb.onError("下载失败：" + e));
				} finally {
					if (conn != null) conn.disconnect();
				}
			}
		}).start();
	}

	private static void copy(File src, File dst) throws Exception {
		FileOutputStream o = new FileOutputStream(dst);
		java.io.FileInputStream i = new java.io.FileInputStream(src);
		byte[] b = new byte[1 << 16];
		int n;
		while ((n = i.read(b)) > 0) o.write(b, 0, n);
		i.close();
		o.close();
	}

	private static void writeNotice(File dir) {
		try {
			FileOutputStream o = new FileOutputStream(new File(dir, "模型文件请勿删除.txt"));
			o.write(("这个目录里是屏幕/漫画翻译用的离线模型：\n\n"
					+ MODEL_NAME + "\n\n"
					+ "· 删除后 App 会重新下载（约 440 MB）\n"
					+ "· 更新 App 不会删除它\n"
					+ "· 可以移动到 Download 下任意文件夹，App 会自动找到\n").getBytes("UTF-8"));
			o.close();
		} catch (Throwable ignored) { }
	}
}
