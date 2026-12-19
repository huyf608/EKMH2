package com.ekmhckq.app;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONObject;

/** mod 文字替换：ui_text_overrides（JSON 对象 {原文: 新文}），遍历界面 TextView + hint 替换 */
public class UiText {

	public static void apply(Activity a) {
		if (a == null) return;
		try {
			String json = a.getSharedPreferences("ekmhckq", 0).getString("ui_text_overrides", null);
			if (json == null || json.isEmpty()) return;
			JSONObject map = new JSONObject(json);
			if (map.length() == 0) return;
			View root = a.findViewById(android.R.id.content);
			if (root != null) walk(root, map);
		} catch (Throwable ignored) { }
	}

	private static void walk(View v, JSONObject map) {
		if (v instanceof TextView) {
			TextView tv = (TextView) v;
			try {
				CharSequence t = tv.getText();
				if (t != null) {
					String s = t.toString();
					if (map.has(s)) {
						String nv = map.optString(s, s);
						if (!nv.equals(s)) tv.setText(nv);
					}
				}
				CharSequence h = tv.getHint();
				if (h != null) {
					String s = h.toString();
					if (map.has(s)) {
						String nv = map.optString(s, s);
						if (!nv.equals(s)) tv.setHint(nv);
					}
				}
			} catch (Throwable ignored) { }
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), map);
		}
	}
}
