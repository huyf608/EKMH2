package com.ekmhckq.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 静默检查更新：启动时后台读一次 GitHub 仓库页面，
 * 从文件列表里找形如 EKMHCKQ-1.5.apk 的包，比较版本；
 * 任何异常都静默忽略。
 */
public class UpdateChecker {

	/** 改成你自己的 GitHub 用户名与仓库名 */
	static final String OWNER = "huyf608";
	static final String REPO = "EK";

	static final String PREF = "ekmhckq";
	static final String KEY_SKIP = "skip_version";

	/** 匹配仓库页里的 APK 文件名：EKMHCKQ-1.4.apk 或 EKMHCKQ_1.4.apk 都认 */
	private static final Pattern APK = Pattern.compile("(EKMHCKQ[-_]([0-9]+(?:\\.[0-9]+)*)\\.apk)");

	public interface OnResult {
		void onUpdate(String version, String downloadUrl);
	}

	static String repoPage() {
		return "https://github.com/" + OWNER + "/" + REPO;
	}

	static String rawBase() {
		return "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/main/";
	}

	/** 下载链接改为 GitHub Release 资产（修复原来 raw.githubusercontent 404 的问题） */
	static String releaseUrl(String version, String file) {
		return "https://github.com/" + OWNER + "/" + REPO + "/releases/download/v" + version + "/" + file;
	}

	public static void checkAsync(Context c, OnResult cb) {
		final Context app = c.getApplicationContext();
		new Thread(new Runnable() {
			@Override
			public void run() {
				String html = fetch(repoPage());
				if (html == null) return;

				String bestVersion = null;
				String bestFile = null;
				for (Matcher m = APK.matcher(html); m.find(); ) {
					String v = m.group(2);
					if (bestVersion == null || compare(v, bestVersion) > 0) {
						bestVersion = v;
						bestFile = m.group(1);
					}
				}
				if (bestVersion == null) return;

				if (compare(bestVersion, currentVersion(app)) <= 0) return;
				if (compare(bestVersion, skipped(app)) <= 0) return;

				cb.onUpdate(bestVersion, releaseUrl(bestVersion, bestFile));
			}
		}).start();
	}

	/** 手动检查：无论成功与否都会回调，用于「设置 → 检查更新」 */
	public interface ManualCallback {
		void onResult(boolean ok, String latestVersion, String downloadUrl, String currentVersion);
	}

	public static void checkNow(Context c, ManualCallback cb) {
		final Context app = c.getApplicationContext();
		new Thread(new Runnable() {
			@Override
			public void run() {
				String cur = currentVersion(app);
				String html = fetch(repoPage());
				if (html == null) {
					cb.onResult(false, null, null, cur);
					return;
				}
				String bestVersion = null;
				String bestFile = null;
				for (Matcher m = APK.matcher(html); m.find(); ) {
					String v = m.group(2);
					if (bestVersion == null || compare(v, bestVersion) > 0) {
						bestVersion = v;
						bestFile = m.group(1);
					}
				}
				if (bestVersion == null) {
					cb.onResult(false, null, null, cur);
					return;
				}
				cb.onResult(compare(bestVersion, cur) > 0, bestVersion,
						releaseUrl(bestVersion, bestFile), cur);
			}
		}).start();
	}

	static void skip(Context c, String version) {
		c.getSharedPreferences(PREF, 0).edit().putString(KEY_SKIP, version).apply();
	}

	private static String skipped(Context c) {
		return c.getSharedPreferences(PREF, 0).getString(KEY_SKIP, "");
	}

	static String currentVersion(Context c) {
		try {
			return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
		} catch (Throwable t) {
			return "0";
		}
	}

	/** 按点分段比较版本号，返回 >0 表示 a 更新 */
	static int compare(String a, String b) {
		String[] x = String.valueOf(a).split("\\.");
		String[] y = String.valueOf(b).split("\\.");
		int n = Math.max(x.length, y.length);
		for (int i = 0; i < n; i++) {
			int vi = i < x.length ? toInt(x[i]) : 0;
			int wi = i < y.length ? toInt(y[i]) : 0;
			if (vi != wi) return vi > wi ? 1 : -1;
		}
		return 0;
	}

	private static int toInt(String s) {
		try {
			return Integer.parseInt(s.trim());
		} catch (Throwable t) {
			return 0;
		}
	}

	private static String fetch(String url) {
		HttpURLConnection h = null;
		try {
			h = (HttpURLConnection) new URL(url).openConnection();
			h.setConnectTimeout(8000);
			h.setReadTimeout(8000);
			h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) EKMHCKQ");
			if (h.getResponseCode() != 200) return null;
			BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
			StringBuilder sb = new StringBuilder();
			char[] buf = new char[8192];
			int n;
			while ((n = r.read(buf)) > 0 && sb.length() < 4000000) {
				sb.append(buf, 0, n);
			}
			r.close();
			return sb.toString();
		} catch (Throwable t) {
			return null;
		} finally {
			if (h != null) h.disconnect();
		}
	}
}
