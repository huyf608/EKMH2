package com.ekmhckq.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;

/** 繁体中文 → 简体中文（OpenCC t2s 字表，离线，内置 assets/t2s.txt） */
public final class T2sConverter {

	private static final Map<String, String> phrases = new HashMap<String, String>();
	private static final Map<String, String> chars = new HashMap<String, String>();
	private static int maxPhraseLen = 6;
	private static boolean loaded = false;

	private T2sConverter() { }

	public static synchronized void init(Context c) {
		if (loaded) return;
		loaded = true;
		try {
			java.io.InputStream in = c.getAssets().open("t2s.txt");
			BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
			String linePhrases = r.readLine();
			String lineChars = r.readLine();
			r.close();
			if (linePhrases != null) {
				for (String e : linePhrases.split("\\|")) {
					int sp = e.indexOf(' ');
					if (sp <= 0) continue;
					String a = e.substring(0, sp);
					String b = e.substring(sp + 1);
					phrases.put(a, b);
					if (a.length() > maxPhraseLen) maxPhraseLen = a.length();
				}
			}
			if (lineChars != null) {
				for (String e : lineChars.split("\\|")) {
					int sp = e.indexOf(' ');
					if (sp <= 0) continue;
					chars.put(e.substring(0, sp), e.substring(sp + 1));
				}
			}
			TranslateHelper.log("t2s 词典加载：短语 " + phrases.size() + " / 字 " + chars.size());
		} catch (Throwable t) {
			TranslateHelper.log("t2s 加载失败: " + t);
		}
	}

	/** 繁体 → 简体（优先整词，再逐字） */
	public static String convert(Context c, String text) {
		if (text == null || text.isEmpty()) return text;
		init(c);
		StringBuilder out = new StringBuilder();
		int i = 0, n = text.length();
		while (i < n) {
			int max = Math.min(maxPhraseLen, n - i);
			boolean matched = false;
			for (int len = max; len >= 2; len--) {
				String sub = text.substring(i, i + len);
				String rep = phrases.get(sub);
				if (rep != null) {
					out.append(rep);
					i += len;
					matched = true;
					break;
				}
			}
			if (matched) continue;
			int cp = text.codePointAt(i);
			String key = new String(Character.toChars(cp));
			String rep = chars.get(key);
			out.append(rep != null ? rep : key);
			i += Character.charCount(cp);
		}
		return out.toString();
	}
}
