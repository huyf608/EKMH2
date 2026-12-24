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

	/** 最新 Release 的结果 */
	static class Latest {
		String version;
		String url;
	}

	static final String RELEASES_API = "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest";

	/** 优先读 GitHub Releases API（正式版在 Release 资产里），失败再回退 version.json / 仓库页面 */
	static Latest fetchLatest() {
		Latest r = new Latest();
		// 1) Releases API
		try {
			String json = fetch(RELEASES_API);
			if (json != null && json.length() > 0) {
				org.json.JSONObject o = new org.json.JSONObject(json);
				String tag = o.optString("tag_name", "");
				String bestVer = null;
				String bestUrl = null;
				org.json.JSONArray assets = o.optJSONArray("assets");
				if (assets != null) {
					for (int i = 0; i < assets.length(); i++) {
						org.json.JSONObject a = assets.optJSONObject(i);
						if (a == null) continue;
						String name = a.optString("name", "");
						Matcher m = APK.matcher(name);
						if (m.find()) {
							String v = m.group(2);
							if (bestVer == null || compare(v, bestVer) > 0) {
								bestVer = v;
								bestUrl = a.optString("browser_download_url", "");
							}
						}
					}
				}
				if (bestVer == null && tag.matches("v?[0-9]+(?:\\.[0-9]+)*")) {
					bestVer = tag.startsWith("v") ? tag.substring(1) : tag;
				}
				if (bestVer != null) {
					r.version = bestVer;
					r.url = bestUrl;
					return r;
				}
			}
		} catch (Throwable ignored) { }
		// 2) raw version.json
		try {
			String vj = fetch(rawBase() + "version.json");
			if (vj != null && vj.length() > 0) {
				org.json.JSONObject o = new org.json.JSONObject(vj);
				String v = o.optString("versionName", o.optString("version", ""));
				String u = o.optString("url", "");
				if (!v.isEmpty()) {
					r.version = v;
					r.url = u;
					return r;
				}
			}
		} catch (Throwable ignored) { }
		// 3) 仓库页面 HTML 旧逻辑
		try {
			String html = fetch(repoPage());
			if (html != null) {
				String bestVersion = null, bestFile = null;
				for (Matcher m = APK.matcher(html); m.find(); ) {
					String v = m.group(2);
					if (bestVersion == null || compare(v, bestVersion) > 0) {
						bestVersion = v;
						bestFile = m.group(1);
					}
				}
				if (bestVersion != null) {
					r.version = bestVersion;
					r.url = rawBase() + bestFile;
					return r;
				}
			}
		} catch (Throwable ignored) { }
		return r;
	}

	public interface OnResult {
		void onUpdate(String version, String downloadUrl);
	}

	static String repoPage() {
		return "https://github.com/" + OWNER + "/" + REPO;
	}

	static String rawBase() {
		return "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/main/";
	}

	public static void checkAsync(Context c, OnResult cb) {
		final Context app = c.getApplicationContext();
		new Thread(new Runnable() {
			@Override
			public void run() {
				Latest l = fetchLatest();
				if (l.version == null) return;
				if (compare(l.version, currentVersion(app)) <= 0) return;
				if (compare(l.version, skipped(app)) <= 0) return;

				cb.onUpdate(l.version, l.url);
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
				Latest l = fetchLatest();
				if (l.version == null) {
					cb.onResult(false, null, null, cur);
					return;
				}
				cb.onResult(compare(l.version, cur) > 0, l.version, l.url, cur);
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
