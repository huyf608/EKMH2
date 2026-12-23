package com.ekmhckq.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.LinkedHashMap;
import java.util.Map;

/** 监听目标：files/targets.txt，每行 包名|时长(毫秒) */
public class MotorTargets {

	public static LinkedHashMap<String, Long> load(Context c) {
		LinkedHashMap<String, Long> out = new LinkedHashMap<String, Long>();
		try {
			File f = new File(c.getFilesDir(), "targets.txt");
			if (!f.exists()) return out;
			BufferedReader br = new BufferedReader(new FileReader(f));
			String line;
			while ((line = br.readLine()) != null) {
				line = line.trim();
				if (line.isEmpty()) continue;
				String[] p = line.split("\\|");
				String pkg = p[0].trim();
				if (pkg.isEmpty()) continue;
				long dur = 500;
				if (p.length > 1) {
					try { dur = Long.parseLong(p[1].trim()); } catch (Throwable ignored) { }
				}
				if (dur <= 0) dur = 500;
				out.put(pkg, dur);
			}
			br.close();
		} catch (Throwable ignored) { }
		return out;
	}

	/** 每个包对应的震动强度：files/amplitudes.txt，每行 包名|强度(0-255，-1=默认) */
	public static LinkedHashMap<String, Integer> loadAmps(Context c) {
		LinkedHashMap<String, Integer> out = new LinkedHashMap<String, Integer>();
		try {
			File f = new File(c.getFilesDir(), "amplitudes.txt");
			if (!f.exists()) return out;
			BufferedReader br = new BufferedReader(new FileReader(f));
			String line;
			while ((line = br.readLine()) != null) {
				line = line.trim();
				if (line.isEmpty()) continue;
				String[] p = line.split("\\|");
				if (p.length < 2) continue;
				try {
					out.put(p[0].trim(), Integer.parseInt(p[1].trim()));
				} catch (Throwable ignored) { }
			}
			br.close();
		} catch (Throwable ignored) { }
		return out;
	}

	public static void saveAmps(Context c, Map<String, Integer> m) {
		try {
			File f = new File(c.getFilesDir(), "amplitudes.txt");
			if (f.getParentFile() != null) f.getParentFile().mkdirs();
			StringBuilder sb = new StringBuilder();
			for (Map.Entry<String, Integer> e : m.entrySet()) {
				sb.append(e.getKey()).append('|').append(e.getValue()).append('\n');
			}
			FileWriter fw = new FileWriter(f, false);
			fw.write(sb.toString());
			fw.close();
		} catch (Throwable ignored) { }
	}

	/** 该包保存的强度；没有则 -1（走全局/默认） */
	public static int getAmp(Context c, String pkg) {
		Integer v = loadAmps(c).get(pkg);
		return v == null ? -1 : v;
	}

	public static void save(Context c, Map<String, Long> m) {
		try {
			File f = new File(c.getFilesDir(), "targets.txt");
			if (f.getParentFile() != null) f.getParentFile().mkdirs();
			StringBuilder sb = new StringBuilder();
			for (Map.Entry<String, Long> e : m.entrySet()) {
				sb.append(e.getKey()).append('|').append(e.getValue()).append('\n');
			}
			FileWriter fw = new FileWriter(f, false);
			fw.write(sb.toString());
			fw.close();
		} catch (Throwable ignored) { }
	}
}
