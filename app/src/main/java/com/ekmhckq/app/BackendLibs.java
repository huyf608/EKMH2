package com.ekmhckq.app;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Android 的 .so 在 APK 里没有真实路径，而腾讯的 ggml_backend_load 需要文件路径。
 * 这里把后端库从 APK 解压到 files/libs/，返回真实路径。
 */
public class BackendLibs {

	private static final String[] NAMES = {
			"libggml-cpu-android_armv9.2_2.so", "libggml-cpu-android_armv9.2_1.so",
			"libggml-cpu-android_armv9.0_1.so", "libggml-cpu-android_armv8.6_1.so",
			"libggml-cpu-android_armv8.2_2.so", "libggml-cpu-android_armv8.2_1.so",
			"libggml-cpu-android_armv8.0_1.so"
	};

	/** 解压第一个成功的后端库，返回它的真实路径；失败返回 null */
	public static String ensureOne(Context c) {
		File dir = new File(c.getFilesDir(), "libs");
		dir.mkdirs();
		String abi = "arm64-v8a";
		ZipFile zip = null;
		try {
			zip = new ZipFile(c.getApplicationInfo().sourceDir);
			for (String name : NAMES) {
				File out = new File(dir, name);
				if (out.exists() && out.length() > 1024) return out.getAbsolutePath();
				ZipEntry e = zip.getEntry("lib/" + abi + "/" + name);
				if (e == null) continue;
				InputStream in = zip.getInputStream(e);
				FileOutputStream fos = new FileOutputStream(out);
				byte[] buf = new byte[1 << 16];
				int n;
				while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
				fos.close();
				in.close();
				TranslateHelper.log("解压后端: " + name + " " + out.length() + " 字节");
				return out.getAbsolutePath();
			}
		} catch (Throwable t) {
			TranslateHelper.log("解压后端失败: " + t);
		} finally {
			try { if (zip != null) zip.close(); } catch (Throwable ignored) { }
		}
		return null;
	}
}
