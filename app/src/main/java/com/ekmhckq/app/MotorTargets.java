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
