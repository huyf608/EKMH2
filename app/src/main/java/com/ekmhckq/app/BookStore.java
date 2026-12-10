package com.ekmhckq.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 「册」的持久化：一个册 = 若干压缩包目录，按用户选择的顺序排列 */
public final class BookStore {

	public static final class Book {
		public String name;
		public final List<String> dirs = new ArrayList<String>();

		public Book(String name) {
			this.name = name;
		}
	}

	private static final String PREF = "ekmhckq";
	private static final String KEY = "books";

	private BookStore() {
	}

	public static List<Book> load(Context c) {
		List<Book> out = new ArrayList<Book>();
		String raw = c.getSharedPreferences(PREF, 0).getString(KEY, "[]");
		try {
			JSONArray arr = new JSONArray(raw);
			for (int i = 0; i < arr.length(); i++) {
				JSONObject o = arr.getJSONObject(i);
				Book b = new Book(o.optString("name", "未命名"));
				JSONArray ds = o.optJSONArray("dirs");
				if (ds != null) {
					for (int j = 0; j < ds.length(); j++) {
						String d = ds.getString(j);
						if (new File(d).isDirectory()) b.dirs.add(d);
					}
				}
				if (!b.dirs.isEmpty()) out.add(b);
			}
		} catch (Throwable ignored) {
		}
		return out;
	}

	public static void save(Context c, List<Book> books) {
		JSONArray arr = new JSONArray();
		try {
			for (Book b : books) {
				JSONObject o = new JSONObject();
				o.put("name", b.name);
				JSONArray ds = new JSONArray();
				for (String d : b.dirs) ds.put(d);
				o.put("dirs", ds);
				arr.put(o);
			}
		} catch (Throwable ignored) {
		}
		c.getSharedPreferences(PREF, 0).edit().putString(KEY, arr.toString()).apply();
	}
}
