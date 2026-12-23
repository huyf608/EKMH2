package com.ekmhckq.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** 补丁（Mod）入口：管理 /sdcard/Download/DSH-Go/EKMHCKQ-patches 里的 JSON 补丁 */
public class PatchActivity extends Activity {

	private LinearLayout listBox;
	private TextView pathTv;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		String uiStyle = getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
		int themeMode = getSharedPreferences("ekmhckq", 0).getInt("theme_mode", 0);
		if (themeMode == 1) setTheme(R.style.Theme_Miuix);
		else if (themeMode == 2) setTheme(R.style.Theme_MyApplication);
		else if ("miuix".equals(uiStyle)) setTheme(R.style.Theme_Miuix);
		else if ("material".equals(uiStyle)) setTheme(R.style.Theme_MaterialDesign);
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_patch);

		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		findViewById(R.id.patch_root).setBackgroundColor(UiTheme.bg(this));
		((TextView) findViewById(R.id.patch_title)).setTextColor(text);
		((TextView) findViewById(R.id.patch_desc)).setTextColor(sub);
		pathTv = (TextView) findViewById(R.id.patch_path);
		pathTv.setTextColor(sub);
		pathTv.setText("目录：" + PatchManager.DIR);
		listBox = (LinearLayout) findViewById(R.id.patch_list);

		final TextView fixBtn = (TextView) findViewById(R.id.patch_fix);
		if (fixBtn != null) {
			fixBtn.setTextColor(UiTheme.buttonText(this));
			fixBtn.setBackground(UiTheme.button(this));
			fixBtn.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) {
					startActivity(new android.content.Intent(PatchActivity.this, PatchFixActivity.class));
				}
			});
			fixBtn.setVisibility(getSharedPreferences("ekmhckq", 0)
					.getBoolean("patch_fix_unlocked", false) ? View.VISIBLE : View.GONE);
		}

		TextView refresh = (TextView) findViewById(R.id.patch_refresh);
		refresh.setTextColor(UiTheme.buttonText(this));
		refresh.setBackground(UiTheme.button(this));
		refresh.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { refresh(); }
		});

		TextView template = (TextView) findViewById(R.id.patch_template);
		template.setTextColor(UiTheme.buttonText(this));
		template.setBackground(UiTheme.button(this));
		template.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) {
				java.io.File f = PatchManager.writeTemplate(PatchActivity.this);
				toast(f == null ? "生成失败（检查存储权限）" : "已生成：" + f.getAbsolutePath());
				refresh();
			}
		});

		refresh();
		UiTheme.applySystemBars(this);
	}

	private void toast(String s) {
		Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
	}

	private void refresh() {
		listBox.removeAllViews();
		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		List<PatchManager.Patch> patches = PatchManager.list(this);
		if (patches.isEmpty()) {
			TextView tv = new TextView(this);
			tv.setText("（暂无补丁，可点下方「生成示例补丁」）");
			tv.setTextColor(sub);
			tv.setPadding(8, 8, 8, 8);
			listBox.addView(tv);
			return;
		}
		for (final PatchManager.Patch p : patches) {
			View row = getLayoutInflater().inflate(R.layout.item_patch, listBox, false);
			TextView nm = (TextView) row.findViewById(R.id.tv_patch_name);
			nm.setText(p.name);
			nm.setTextColor(text);
			TextView desc = (TextView) row.findViewById(R.id.tv_patch_desc);
			desc.setText((p.builtin ? "内置" : p.file.getName()) + (p.desc.isEmpty() ? "" : "\n" + p.desc));
			desc.setTextColor(sub);
			final CheckBox cb = (CheckBox) row.findViewById(R.id.cb_patch_enable);
			cb.setChecked(p.enabled);
			cb.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) {
					PatchManager.setEnabled(PatchActivity.this, p.key, cb.isChecked());
					if (cb.isChecked()) {
						PatchManager.resetApplied(PatchActivity.this, p.key);
						// 勾选最下面的「UI Mod 示例」后，解锁「补丁修复」入口（之后停用该补丁入口也不消失）
						if (p.key != null && p.key.endsWith("ui_mod_example.json")) {
							getSharedPreferences("ekmhckq", 0).edit()
									.putBoolean("patch_fix_unlocked", true).apply();
							View fb = findViewById(R.id.patch_fix);
							if (fb != null) fb.setVisibility(View.VISIBLE);
						}
					}
					toast(cb.isChecked() ? "已启用，重启 App 后生效" : "已停用，重启 App 后生效");
				}
			});
			row.setBackground(UiTheme.card(this));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
			lp.topMargin = 8;
			row.setLayoutParams(lp);
			listBox.addView(row);
		}
	}
}
