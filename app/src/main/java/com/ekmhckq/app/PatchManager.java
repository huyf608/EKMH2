package com.ekmhckq.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 补丁（Mod）系统。
 * - 内置补丁：assets/patches/*.json（App 自带功能，用户可在「补丁（Mod）」里取消）
 * - 外部补丁：/sdcard/Download/DSH-Go/EKMHCKQ-patches/*.json（同名时外部覆盖内置）
 *
 * 补丁 JSON 字段：
 *   name / desc / enabled
 *   prefs: {...}            改 SharedPreferences（任意设置）
 *   features: {...}         功能开关 feature_<name>（可关内置功能）
 *   reset_prefs: [...]      恢复这些设置项为默认
 *   ui: {...}               颜色/圆角覆盖（accent/bg/text/sub/card/card0/stroke/card_radius/button_radius）
 *   texts: {原文: 新文}      界面文字替换
 *   notice: "文本"           公告覆盖
 *   targets / targets_replace 监听目标
 */
public class PatchManager {

	public static final String DIR = "/sdcard/Download/DSH-Go/EKMHCKQ-patches";
	private static final String PREF = "ekmhckq_patch";

	/** 当前 Mod 读取目录：由用户指定（pref patch_dir），未指定则用默认目录 */
	public static String getDir(Context c) {
		String d = c.getSharedPreferences("ekmhckq", 0).getString("patch_dir", null);
		if (d == null || d.trim().isEmpty()) d = DIR;
		return d.trim();
	}

	public static class Patch {
		public File file;      // null = 内置
		public String asset;   // 内置文件名（assets/patches 下）
		public String key;     // pref 键（启用状态 / 已应用哈希）
		public String name;
		public String desc;
		public boolean enabled;
		public boolean builtin;
		public boolean isZip;
	}

	public static File dir(Context c) {
		File d = new File(getDir(c));
		if (!d.exists()) d.mkdirs();
		return d;
	}

	private static String readAsset(Context c, String path) {
		try {
			InputStream in = c.getAssets().open(path);
			java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
			byte[] buf = new byte[4096];
			int n;
			while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
			in.close();
			return new String(bos.toByteArray(), "UTF-8");
		} catch (Throwable t) {
			return "";
		}
	}

	private static String content(Context c, Patch p) {
		if (p.isZip) {
			try {
				java.io.InputStream in = p.builtin ? c.getAssets().open("patches/" + p.asset)
						: new java.io.FileInputStream(p.file);
				String s = readZipConfig(in);
				return s == null ? "" : s;
			} catch (Throwable t) {
				return "";
			}
		}
		if (p.builtin) return readAsset(c, "patches/" + p.asset);
		return read(p.file);
	}

	/** 从 zip 流读 mod.json（或根目录第一个 .json） */
	private static String readZipConfig(java.io.InputStream in) {
		try {
			java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in);
			java.util.zip.ZipEntry e;
			String fallback = null;
			while ((e = zis.getNextEntry()) != null) {
				if (e.isDirectory()) continue;
				String n = e.getName();
				if (!n.toLowerCase().endsWith(".json")) continue;
				java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
				byte[] buf = new byte[4096];
				int k;
				while ((k = zis.read(buf)) > 0) bos.write(buf, 0, k);
				String s = new String(bos.toByteArray(), "UTF-8");
				if (n.equalsIgnoreCase("mod.json") || n.equalsIgnoreCase("patch.json")) {
					zis.close();
					return s;
				}
				if (fallback == null && n.indexOf('/') < 0 && n.indexOf('\\') < 0) fallback = s;
			}
			zis.close();
			return fallback;
		} catch (Throwable t) {
			return null;
		}
	}

	/** 解压 zip mod 的全部文件到 files/mods/<name>/ */
	private static void extractZipMod(Context c, Patch p) {
		try {
			String base = p.key.replace("builtin:", "").replace(".zip", "");
			base = base.replaceAll("[^A-Za-z0-9._-]", "_");
			File dir = new File(c.getFilesDir(), "mods/" + base);
			dir.mkdirs();
			java.io.InputStream in = p.builtin ? c.getAssets().open("patches/" + p.asset)
					: new java.io.FileInputStream(p.file);
			java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in);
			java.util.zip.ZipEntry e;
			byte[] buf = new byte[4096];
			while ((e = zis.getNextEntry()) != null) {
				String n = e.getName();
				if (n.contains("..")) continue;
				File out = new File(dir, n);
				if (e.isDirectory()) { out.mkdirs(); continue; }
				if (out.getParentFile() != null) out.getParentFile().mkdirs();
				java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
				int k;
				while ((k = zis.read(buf)) > 0) fos.write(buf, 0, k);
				fos.close();
			}
			zis.close();
		} catch (Throwable ignored) { }
	}

	/** zip mod 解压目录 */
	public static String modDir(Context c, String key) {
		String base = key.replace("builtin:", "").replace(".zip", "");
		base = base.replaceAll("[^A-Za-z0-9._-]", "_");
		return new File(c.getFilesDir(), "mods/" + base).getAbsolutePath();
	}

	public static List<Patch> list(Context c) {
		List<Patch> out = new ArrayList<Patch>();
		HashSet<String> seen = new HashSet<String>();
		invalidNames.clear();
		// 1) 内置补丁（assets/patches）：.json 或 .zip
		try {
			String[] arr = c.getAssets().list("patches");
			if (arr != null) {
				java.util.Arrays.sort(arr, String.CASE_INSENSITIVE_ORDER);
				for (String n : arr) {
					boolean zip = n.toLowerCase().endsWith(".zip");
					boolean js = n.toLowerCase().endsWith(".json");
					if (!zip && !js) continue;
					String txt = "";
					try {
						if (zip) {
							java.io.InputStream in = c.getAssets().open("patches/" + n);
							txt = readZipConfig(in);
						} else {
							txt = readAsset(c, "patches/" + n);
						}
					} catch (Throwable ignored) { }
					if (txt == null || txt.isEmpty()) continue;
					Patch p = new Patch();
					p.builtin = true;
					p.asset = n;
					p.isZip = zip;
					p.key = "builtin:" + n;
					p.name = n;
					p.desc = "";
					p.enabled = c.getSharedPreferences(PREF, 0).getBoolean(p.key, true);
					try {
						JSONObject o = new JSONObject(txt);
						if (o.has("name")) p.name = o.optString("name", p.name);
						if (o.has("desc")) p.desc = o.optString("desc", "");
						p.enabled = c.getSharedPreferences(PREF, 0)
								.getBoolean(p.key, o.optBoolean("enabled", true));
					} catch (Throwable ignored) { }
					if (isMod0(p.key)) p.enabled = true;   // mod0 强制启用，不可取消
					p.name = "内置 · " + p.name;
					out.add(p);
					seen.add(n.toLowerCase());
				}
			}
		} catch (Throwable ignored) { }
		// 2) 外部补丁目录：.json 或 .zip（mod0 只能存在一个）
		boolean seenMod0 = false;
		try {
			File d = dir(c);
			File[] fs = d.listFiles();
			if (fs != null) {
				java.util.Arrays.sort(fs, NaturalOrder.INSTANCE);
				for (File f : fs) {
					if (!f.isFile()) continue;
					String nm = f.getName().toLowerCase();
					boolean zip = nm.endsWith(".zip");
					boolean js = nm.endsWith(".json");
					if (!zip && !js) continue;
					if (!isValidModFileName(f.getName())) {
						invalidNames.add(f.getName());
						continue;   // 格式错误：拒绝执行
					}
					if (seen.contains(f.getName().toLowerCase())) continue;
					if (isMod0(f.getName())) {
						if (seenMod0) continue;   // 只能存在一个 mod0
						seenMod0 = true;
					}
					String txt;
					if (zip) {
						try {
							txt = readZipConfig(new java.io.FileInputStream(f));
						} catch (Throwable t) { txt = null; }
					} else {
						txt = read(f);
					}
					if (txt == null || txt.isEmpty()) continue;
					Patch p = new Patch();
					p.file = f;
					p.isZip = zip;
					p.key = f.getName();
					p.name = f.getName();
					p.desc = "";
					p.enabled = isEnabled(c, p.key);
					try {
						JSONObject o = new JSONObject(txt);
						if (o.has("name")) p.name = o.optString("name", p.name);
						if (o.has("desc")) p.desc = o.optString("desc", "");
						p.enabled = c.getSharedPreferences(PREF, 0)
								.getBoolean(p.key, o.optBoolean("enabled", true));
					} catch (Throwable ignored) { }
					if (isMod0(p.key)) p.enabled = true;   // mod0 强制启用，不可取消
					out.add(p);
				}
			}
		} catch (Throwable ignored) { }
		return out;
	}

	public static boolean isEnabled(Context c, String key) {
		return c.getSharedPreferences(PREF, 0).getBoolean(key, true);
	}

	public static void setEnabled(Context c, String key, boolean on) {
		if (isMod0(key)) on = true;   // 排序启动 mod0 强制启用，不可取消
		c.getSharedPreferences(PREF, 0).edit().putBoolean(key, on).apply();
	}

	/** mod 功能开关：feature_<name>（默认值由调用方给） */
	public static boolean feature(Context c, String name, boolean def) {
		return c.getSharedPreferences("ekmhckq", 0).getBoolean("feature_" + name, def);
	}

	/** 格式不符合的 mod 文件（拒绝执行，界面提示） */
	private static final java.util.List<String> invalidNames = new java.util.ArrayList<String>();

	public static java.util.List<String> invalidNames() {
		return invalidNames;
	}

	/**
	 * mod 文件名格式校验：文件名里出现 "mod" 时，必须以 mod<数字> 结尾（如 xxxmod1、xxxmod10）；
	 * xxxmod（无数字）或其它 xxxmodabc 形式 → 不合法（格式错误，拒绝执行/安装失败）。
	 */
	public static boolean isValidModFileName(String fileName) {
		if (fileName == null) return true;
		String n = fileName.toLowerCase();
		int dot = n.lastIndexOf('.');
		String base = dot > 0 ? n.substring(0, dot) : n;
		int i = base.lastIndexOf("mod");
		if (i < 0) return true;   // 不含 mod 的名字不受此规则限制
		String tail = base.substring(i + 3);
		if (tail.isEmpty()) return false;   // xxxmod
		for (int k = 0; k < tail.length(); k++) {
			if (!Character.isDigit(tail.charAt(k))) return false;
		}
		return true;
	}

	/** mod 脚本（.js 文件 / json 的 "script" 字段） */
	public static class Script {
		public String name;
		public String code;
	}

	/** 收集启用 mod 的脚本（按事件）：zip 的 .js / json 的 script("create") / scripts{event: code} */
	public static List<Script> scripts(Context c, String event) {
		List<Script> out = new ArrayList<Script>();
		List<Patch> patches = list(c);
		for (Patch p : patches) {
			if (!p.enabled) continue;
			try {
				List<String> cfgs = new ArrayList<String>();
				if (p.isZip) {
					cfgs = readZipConfigs(c, p);
					if ("create".equals(event)) {
						List<String> js = readZipJs(c, p);
						for (String code : js) {
							Script s = new Script();
							s.name = p.key;
							s.code = code;
							out.add(s);
						}
					}
				} else {
					String t = content(c, p);
					if (t != null && !t.isEmpty()) cfgs.add(t);
				}
				for (String cfg : cfgs) {
					try {
						JSONObject o = new JSONObject(cfg);
						if ("create".equals(event)) {
							String sc = o.optString("script", "");
							if (sc != null && !sc.isEmpty()) {
								Script s = new Script();
								s.name = p.key;
								s.code = sc;
								out.add(s);
							}
						}
						JSONObject scs = o.optJSONObject("scripts");
						if (scs != null && event != null && scs.has(event)) {
							String v = scs.optString(event, "");
							if (v != null && !v.isEmpty()) {
								Script s = new Script();
								s.name = p.key + ":" + event;
								s.code = v;
								out.add(s);
							}
						}
					} catch (Throwable ignored) { }
				}
			} catch (Throwable ignored) { }
		}
		return out;
	}

	/** 兼容旧调用：默认 create 事件 */
	public static List<Script> scripts(Context c) {
		return scripts(c, "create");
	}

	/** 读 zip 内全部 .js */
	private static List<String> readZipJs(Context c, Patch p) {
		List<String> out = new ArrayList<String>();
		try {
			java.io.InputStream in = p.builtin ? c.getAssets().open("patches/" + p.asset)
					: new java.io.FileInputStream(p.file);
			java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in);
			java.util.zip.ZipEntry e;
			byte[] buf = new byte[4096];
			while ((e = zis.getNextEntry()) != null) {
				if (e.isDirectory()) continue;
				String n = e.getName();
				if (!n.toLowerCase().endsWith(".js")) continue;
				java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
				int k;
				while ((k = zis.read(buf)) > 0) bos.write(buf, 0, k);
				out.add(new String(bos.toByteArray(), "UTF-8"));
			}
			zis.close();
		} catch (Throwable ignored) { }
		return out;
	}

	/** 「排序启动 mod0」：文件名以 mod0 结尾（json/zip），最高优先级且只能存在一个 */
	public static boolean isMod0(String name) {
		if (name == null) return false;
		String n = name.toLowerCase();
		return n.endsWith("mod0.json") || n.endsWith("mod0.zip");
	}

	/** 收集启用补丁里声明的动态设置项（settings_items） */
	public static JSONArray settingsItems(Context c) {
		JSONArray all = new JSONArray();
		List<Patch> patches = list(c);
		for (Patch p : patches) {
			if (!p.enabled) continue;
			try {
				JSONObject o = new JSONObject(content(c, p));
				JSONArray arr = o.optJSONArray("settings_items");
				if (arr != null) {
					for (int i = 0; i < arr.length(); i++) all.put(arr.get(i));
				}
			} catch (Throwable ignored) { }
		}
		return all;
	}

	private static String read(File f) {
		StringBuilder sb = new StringBuilder();
		try {
			BufferedReader br = new BufferedReader(new FileReader(f));
			String line;
			while ((line = br.readLine()) != null) sb.append(line).append('\n');
			br.close();
		} catch (Throwable ignored) { }
		return sb.toString();
	}

	/** 把已启用补丁应用到设置 / 功能开关 / UI / 监听目标（文件内容变过才应用） */
	public static void applyAll(Context c) {
		List<Patch> patches = list(c);

		// 排序启动 mod0：最高优先级、最先启动（只能一个）
		Patch mod0 = null;
		for (Patch p : patches) {
			if (isMod0(p.key)) { mod0 = p; break; }
		}
		if (mod0 != null) {
			mod0.enabled = true;
			applyOne(c, mod0);
		}

		// 其余 mod 按文件名自然顺序逐一启动（xxxxmod1 → xxxxmod2 → …）
		List<Patch> rest = new ArrayList<Patch>();
		for (Patch p : patches) {
			if (p != mod0) rest.add(p);
		}
		java.util.Collections.sort(rest, new java.util.Comparator<Patch>() {
			@Override public int compare(Patch a, Patch b) {
				String an = a.builtin ? (a.asset == null ? "" : a.asset)
						: (a.file == null ? "" : a.file.getName());
				String bn = b.builtin ? (b.asset == null ? "" : b.asset)
						: (b.file == null ? "" : b.file.getName());
				return NaturalOrder.compareNames(an, bn);
			}
		});
		for (Patch p : rest) {
			applyOne(c, p);
		}
	}

	/** 应用单个补丁（启用且内容变化时） */
	private static void applyOne(Context c, Patch p) {
		if (!p.enabled) return;
		try {
			List<String> cfgs = new ArrayList<String>();
			if (p.isZip) {
				cfgs = readZipConfigs(c, p);   // zip 内所有 .json：一个 zip mod 可含多项功能
			} else {
				String t = content(c, p);
				if (t != null && !t.isEmpty()) cfgs.add(t);
			}
			if (cfgs.isEmpty()) return;
			StringBuilder all = new StringBuilder();
			for (String s : cfgs) all.append(s).append('\n');
			String h = String.valueOf(all.toString().hashCode());
			String hk = "h_" + p.key;
			String last = c.getSharedPreferences(PREF, 0).getString(hk, "");
			if (h.equals(last)) return;   // 内容没变：不重复应用
			for (String cfg : cfgs) {
				try { applyConfig(c, cfg); } catch (Throwable ignored) { }
			}
			c.getSharedPreferences(PREF, 0).edit().putString(hk, h).apply();
			if (p.isZip) extractZipMod(c, p);
			try { MotorRootHelper.syncEnabledFlag(c); } catch (Throwable ignored) { }
		} catch (Throwable ignored) { }
	}

	private static void applyConfig(Context c, String txt) throws Exception {
				JSONObject o = new JSONObject(txt);

				// 1) 设置项 prefs
				JSONObject prefs = o.optJSONObject("prefs");
				if (prefs != null) {
					SharedPreferences.Editor ed = c.getSharedPreferences("ekmhckq", 0).edit();
					java.util.Iterator<String> it = prefs.keys();
					while (it.hasNext()) {
						String k = it.next();
						Object v = prefs.opt(k);
						if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
						else if (v instanceof Integer) ed.putInt(k, (Integer) v);
						else if (v instanceof Long) ed.putInt(k, ((Long) v).intValue());
						else if (v instanceof Double) ed.putInt(k, ((Double) v).intValue());
						else ed.putString(k, String.valueOf(v));
					}
					ed.apply();
				}

				// 2) 功能开关 features: { "image_translate": false, ... }
				JSONObject feat = o.optJSONObject("features");
				if (feat != null) {
					SharedPreferences.Editor ed = c.getSharedPreferences("ekmhckq", 0).edit();
					java.util.Iterator<String> it = feat.keys();
					while (it.hasNext()) {
						String k = it.next();
						ed.putBoolean("feature_" + k, feat.optBoolean(k, true));
					}
					ed.apply();
				}

				// 3) 恢复设置默认 reset_prefs: ["key", ...]
				JSONArray rp = o.optJSONArray("reset_prefs");
				if (rp != null) {
					SharedPreferences.Editor ed = c.getSharedPreferences("ekmhckq", 0).edit();
					for (int i = 0; i < rp.length(); i++) {
						String k = rp.optString(i, "");
						if (!k.isEmpty()) ed.remove(k);
					}
					ed.apply();
				}

				// 4) UI 覆盖（颜色/圆角）
				JSONObject ui = o.optJSONObject("ui");
				if (ui != null) {
					SharedPreferences.Editor edUi = c.getSharedPreferences("ekmhckq", 0).edit();
					java.util.Iterator<String> itUi = ui.keys();
					while (itUi.hasNext()) {
						String k = itUi.next();
						edUi.putString("ui_override_" + k, ui.optString(k));
					}
					edUi.apply();
				}

				// 5) 文字替换 texts
				JSONObject texts = o.optJSONObject("texts");
				if (texts != null) {
					c.getSharedPreferences("ekmhckq", 0).edit()
							.putString("ui_text_overrides", texts.toString()).apply();
				}

				// 6) 公告覆盖 notice
				if (o.has("notice")) {
					c.getSharedPreferences("ekmhckq", 0).edit()
							.putString("ui_notice_override", o.optString("notice", "")).apply();
				}

				// 7) 监听目标 targets
				JSONArray targets = o.optJSONArray("targets");
				if (targets != null) {
					LinkedHashMap<String, Long> m = MotorTargets.load(c);
					if (o.optBoolean("targets_replace", false)) m.clear();
					for (int i = 0; i < targets.length(); i++) {
						JSONObject t = targets.optJSONObject(i);
						if (t == null) continue;
						String pkg = t.optString("pkg", "").trim();
						long dur = t.optLong("duration", 500);
						if (dur <= 0) dur = 500;
						if (!pkg.isEmpty()) m.put(pkg, dur);
					}
					MotorTargets.save(c, m);
					if (MotorRootHelper.isRootMode(c)) MotorRootHelper.syncRootScripts(c);
				}

	}

	/** 读 zip 内全部 .json（按 zip 内顺序；后者覆盖前者） */
	private static List<String> readZipConfigs(Context c, Patch p) {
		List<String> out = new ArrayList<String>();
		try {
			java.io.InputStream in = p.builtin ? c.getAssets().open("patches/" + p.asset)
					: new java.io.FileInputStream(p.file);
			java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in);
			java.util.zip.ZipEntry e;
			byte[] buf = new byte[4096];
			while ((e = zis.getNextEntry()) != null) {
				if (e.isDirectory()) continue;
				String n = e.getName();
				if (!n.toLowerCase().endsWith(".json")) continue;
				java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
				int k;
				while ((k = zis.read(buf)) > 0) bos.write(buf, 0, k);
				out.add(new String(bos.toByteArray(), "UTF-8"));
			}
			zis.close();
		} catch (Throwable ignored) { }
		return out;
	}

	/** 清掉“已应用”记录（重新启用补丁时用，下次启动会重新应用） */
	public static void resetApplied(Context c, String key) {
		c.getSharedPreferences(PREF, 0).edit().remove("h_" + key).apply();
	}

	/** 生成一个示例补丁模板 */
	public static File writeTemplate(Context c) {
		try {
			File d = dir(c);
			File f = new File(d, "example.json");
			if (f.exists()) return f;
			String s = "{\n"
					+ "  \"name\": \"示例补丁\",\n"
					+ "  \"desc\": \"可改 设置 / 功能开关 / UI颜色圆角 / 文字 / 公告 / 监听目标\",\n"
					+ "  \"prefs\": { \"theme_color\": \"purple\", \"ui_style\": \"material\", \"motor_enabled\": true },\n"
					+ "  \"features\": { \"image_translate\": true, \"better_boot_animation\": true, \"mod_system\": true },\n"
					+ "  \"reset_prefs\": [ \"motor_amplitude\" ],\n"
					+ "  \"ui\": { \"accent\": \"#FF8800\", \"bg\": \"#101014\", \"text\": \"#FFFFFF\", \"sub\": \"#9099A6\", \"card\": \"#1E1E24\", \"card_radius\": 24, \"button_radius\": 16 },\n"
					+ "  \"texts\": { \"检查更新\": \"检测升级\" },\n"
					+ "  \"notice\": \"这是由补丁覆盖的公告内容\",\n"
					+ "  \"targets_replace\": false,\n"
					+ "  \"targets\": [ { \"pkg\": \"com.example.app\", \"duration\": 600 } ]\n"
					+ "}\n";
			FileWriter fw = new FileWriter(f, false);
			fw.write(s);
			fw.close();
			return f;
		} catch (Throwable t) {
			return null;
		}
	}
}
