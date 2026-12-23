package com.ekmhckq.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 补丁修复：还原补丁（Mod）写入的 UI / 文字 / 公告 / 功能开关效果 */
public class PatchFixActivity extends Activity {

	private TextView state;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		String uiStyle = getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
		int themeMode = getSharedPreferences("ekmhckq", 0).getInt("theme_mode", 0);
		if (themeMode == 1) setTheme(R.style.Theme_Miuix);
		else if (themeMode == 2) setTheme(R.style.Theme_MyApplication);
		else if ("miuix".equals(uiStyle)) setTheme(R.style.Theme_Miuix);
		else if ("material".equals(uiStyle)) setTheme(R.style.Theme_MaterialDesign);
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_patch_fix);

		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		findViewById(R.id.patchfix_root).setBackgroundColor(UiTheme.bg(this));
		((TextView) findViewById(R.id.patchfix_title)).setTextColor(text);
		((TextView) findViewById(R.id.patchfix_desc)).setTextColor(sub);
		state = (TextView) findViewById(R.id.patchfix_state);
		state.setTextColor(sub);

		TextView restore = (TextView) findViewById(R.id.patchfix_restore);
		restore.setTextColor(UiTheme.buttonText(this));
		restore.setBackground(UiTheme.button(this));
		restore.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { restore(); }
		});

		TextView refresh = (TextView) findViewById(R.id.patchfix_refresh);
		refresh.setTextColor(UiTheme.buttonText(this));
		refresh.setBackground(UiTheme.button(this));
		refresh.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { refreshState(); }
		});

		refreshState();
		UiTheme.applySystemBars(this);
	}

	private void toast(String s) {
		Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
	}

	private static boolean isPatchKey(String k) {
		return k != null && (k.startsWith("ui_override_")
				|| k.equals("ui_text_overrides")
				|| k.equals("ui_notice_override")
				|| k.startsWith("feature_"));
	}

	private void refreshState() {
		List<String> keys = new ArrayList<String>();
		SharedPreferences sp = getSharedPreferences("ekmhckq", 0);
		for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
			if (isPatchKey(e.getKey())) keys.add(e.getKey());
		}
		java.util.Collections.sort(keys);
		StringBuilder sb = new StringBuilder();
		if (keys.isEmpty()) {
			sb.append("当前没有补丁写入的残留效果。");
		} else {
			sb.append("当前补丁残留效果（").append(keys.size()).append(" 项）：\n");
			for (String k : keys) sb.append("· ").append(k).append("\n");
		}
		state.setText(sb.toString());
	}

	private void restore() {
		SharedPreferences sp = getSharedPreferences("ekmhckq", 0);
		SharedPreferences.Editor ed = sp.edit();
		List<String> keys = new ArrayList<String>();
		for (String k : sp.getAll().keySet()) {
			if (isPatchKey(k)) keys.add(k);
		}
		for (String k : keys) ed.remove(k);
		ed.remove("patch_fix_unlocked");
		ed.apply();

		// 清掉“已应用”哈希，让启用的补丁以后能重新应用
		SharedPreferences psp = getSharedPreferences("ekmhckq_patch", 0);
		SharedPreferences.Editor ped = psp.edit();
		List<String> hk = new ArrayList<String>();
		for (String k : psp.getAll().keySet()) {
			if (k.startsWith("h_")) hk.add(k);
		}
		for (String k : hk) ped.remove(k);
		ped.apply();

		toast("已还原 " + keys.size() + " 项补丁效果，重启 App 后完全生效");
		refreshState();
	}
}
