package com.ekmhckq.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 补丁（Mod）系统：把 .json 补丁放到 /sdcard/Download/DSH-Go/EKMHCKQ-patches/ 即可，
 * 不重装 APK 就能改设置和监听目标。
 *
 * 补丁 JSON 示例：
 * {
 *   "name": "示例补丁",
 *   "desc": "说明",
 *   "prefs": { "theme_color": "purple", "ui_style": "material" },
 *   "targets_replace": false,
 *   "targets": [ { "pkg": "com.example.app", "duration": 600 } ]
 * }
 */
public class PatchManager {

	public static final String DIR = "/sdcard/Download/DSH-Go/EKMHCKQ-patches";
	private static final String PREF = "ekmhckq_patch";

	public static class Patch {
		public File file;
		public String name;
		public String desc;
		public boolean enabled;
	}

	public static File dir() {
		File d = new File(DIR);
		if (!d.exists()) d.mkdirs();
		return d;
	}

	public static List<Patch> list(Context c) {
		List<Patch> out = new ArrayList<Patch>();
		try {
			File d = dir();
			File[] fs = d.listFiles();
			if (fs == null) return out;
			java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
				@Override public int compare(File a, File b) {
					return a.getName().compareToIgnoreCase(b.getName());
				}
			});
			for (File f : fs) {
				if (!f.isFile() || !f.getName().toLowerCase().endsWith(".json")) continue;
				Patch p = new Patch();
				p.file = f;
				p.name = f.getName();
				p.desc = "";
				try {
					JSONObject o = new JSONObject(read(f));
					if (o.has("name")) p.name = o.optString("name", p.name);
					if (o.has("desc")) p.desc = o.optString("desc", "");
					// 未手动切换过时，用 JSON 的 enabled（默认 true）
					p.enabled = c.getSharedPreferences(PREF, 0)
							.getBoolean(f.getName(), o.optBoolean("enabled", true));
					out.add(p);
					continue;
				} catch (Throwable ignored) { }
				p.enabled = isEnabled(c, f.getName());
				out.add(p);
			}
		} catch (Throwable ignored) { }
		return out;
	}

	public static boolean isEnabled(Context c, String fileName) {
		return c.getSharedPreferences(PREF, 0).getBoolean(fileName, true);
	}

	public static void setEnabled(Context c, String fileName, boolean on) {
		c.getSharedPreferences(PREF, 0).edit().putBoolean(fileName, on).apply();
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

	/** 把已启用补丁应用到设置 / 监听目标（每次启动调用，幂等） */
	public static void applyAll(Context c) {
		List<Patch> patches = list(c);
		for (Patch p : patches) {
			if (!p.enabled) continue;
			try {
				String txt = read(p.file);
				String h = String.valueOf(txt.hashCode());
				String last = c.getSharedPreferences(PREF, 0).getString("h_" + p.file.getName(), "");
				if (h.equals(last)) continue;   // 文件没变：不重复应用（保留用户在 UI 的修改）
				JSONObject o = new JSONObject(txt);
				// 1) 设置项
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
				// UI 覆盖（颜色/圆角）：ui: { "accent": "#FF8800", "card_radius": 24, ... }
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
				// 文字替换：texts: { "原文": "新文" }
				JSONObject texts = o.optJSONObject("texts");
				if (texts != null) {
					c.getSharedPreferences("ekmhckq", 0).edit()
							.putString("ui_text_overrides", texts.toString()).apply();
				}
				// 公告覆盖：notice: "文本"
				if (o.has("notice")) {
					c.getSharedPreferences("ekmhckq", 0).edit()
							.putString("ui_notice_override", o.optString("notice", "")).apply();
				}
				// 2) 监听目标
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
				// 应用完成，记录文件哈希
				c.getSharedPreferences(PREF, 0).edit()
						.putString("h_" + p.file.getName(), h).apply();
				try { MotorRootHelper.syncEnabledFlag(c); } catch (Throwable ignored) { }
			} catch (Throwable ignored) { }
		}
	}

	/** 清掉“已应用”记录（重新启用补丁时用，下次启动会重新应用） */
	public static void resetApplied(Context c, String fileName) {
		c.getSharedPreferences(PREF, 0).edit().remove("h_" + fileName).apply();
	}

	/** 生成一个示例补丁模板 */
	public static File writeTemplate(Context c) {
		try {
			File d = dir();
			File f = new File(d, "example.json");
			if (f.exists()) return f;
			String s = "{\n"
					+ "  \"name\": \"示例补丁\",\n"
					+ "  \"desc\": \"可改 设置 / UI颜色圆角 / 文字 / 公告 / 监听目标\",\n"
					+ "  \"prefs\": { \"theme_color\": \"purple\", \"ui_style\": \"material\", \"motor_enabled\": true },\n"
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
