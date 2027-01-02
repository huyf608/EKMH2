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
		pathTv.setText("目录：" + PatchManager.getDir(this));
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

		TextView importBtn = (TextView) findViewById(R.id.patch_import);
		if (importBtn != null) {
			importBtn.setTextColor(UiTheme.buttonText(this));
			importBtn.setBackground(UiTheme.button(this));
			importBtn.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) { pickImportFile(); }
			});
		}

		TextView refresh = (TextView) findViewById(R.id.patch_refresh);
		refresh.setTextColor(UiTheme.buttonText(this));
		refresh.setBackground(UiTheme.button(this));
		refresh.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { refresh(); }
		});

		// 读取 /sdcard 的 Mod 目录需要「所有文件访问」，仅在此处按需申请
		StoragePerm.ensure(this, "Mod 补丁目录", null);
		refresh();
		UiTheme.applySystemBars(this);
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (StoragePerm.granted(this)) refresh();
	}

	private void pickImportFile() {
		try {
			android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
			i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
			i.setType("*/*");
			startActivityForResult(i, 1001);
		} catch (Throwable t) {
			toast("无法打开文件选择器");
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode == 1001 && resultCode == RESULT_OK && data != null && data.getData() != null) {
			importFrom(data.getData());
		}
	}

	private void importFrom(android.net.Uri uri) {
		try {
			String name = "imported.json";
			try {
				android.database.Cursor cur = getContentResolver().query(uri, null, null, null, null);
				if (cur != null) {
					if (cur.moveToFirst()) {
						int idx = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
						if (idx >= 0) {
							String n = cur.getString(idx);
							if (n != null && (n.toLowerCase().endsWith(".json") || n.toLowerCase().endsWith(".zip"))) name = n;
						}
					}
					cur.close();
				}
			} catch (Throwable ignored) { }
			java.io.InputStream in = getContentResolver().openInputStream(uri);
			java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
			byte[] buf = new byte[8192];
			int n;
			while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
			in.close();
			String text = new String(bos.toByteArray(), "UTF-8");
			boolean valid = false;
			if (name.toLowerCase().endsWith(".zip")) {
				try {
					java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
							new java.io.ByteArrayInputStream(bos.toByteArray()));
					java.util.zip.ZipEntry ze;
					while ((ze = zis.getNextEntry()) != null) {
						if (!ze.isDirectory() && ze.getName().toLowerCase().endsWith(".json")) {
							valid = true;
							break;
						}
					}
					zis.close();
				} catch (Throwable t) { valid = false; }
			} else {
				try { new org.json.JSONObject(text); valid = true; } catch (Throwable t) { valid = false; }
			}
			if (!valid) { toast("不是有效的 JSON 或 ZIP Mod 文件"); return; }
			if (!PatchManager.isValidModFileName(name)) {
				toast("格式错误，安装失败：" + name + "（应为 mod数字结尾，如 xxxmod1）");
				return;
			}
			java.io.File dir = PatchManager.dir(this);
			java.io.File out = new java.io.File(dir, name);
			java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
			fos.write(bos.toByteArray());
			fos.close();
			toast("已导入：" + name + "（重启 App 后生效）");
			refresh();
		} catch (Throwable t) {
			toast("导入失败：" + t);
		}
	}

	private void toast(String s) {
		Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
	}

	private void refresh() {
		listBox.removeAllViews();
		int text = UiTheme.text(this);
		int sub = UiTheme.sub(this);
		List<PatchManager.Patch> patches = PatchManager.list(this);
		if (!PatchManager.invalidNames().isEmpty()) {
			StringBuilder bad = new StringBuilder();
			for (String n : PatchManager.invalidNames()) bad.append(n).append(' ');
			TextView err = new TextView(this);
			err.setText("格式错误（已拒绝执行）：" + bad.toString().trim()
					+ "\n文件名需以 mod数字 结尾（如 xxxmod1）");
			err.setTextColor(0xFFFF6B6B);
			err.setPadding(8, 8, 8, 8);
			listBox.addView(err);
		}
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
			if (PatchManager.isMod0(p.key)) {
				// 排序启动 mod0 强制启动，不可取消
				cb.setChecked(true);
				cb.setEnabled(false);
				cb.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) { toast("排序启动 mod0 强制启动，不可取消"); }
				});
			} else {
			cb.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) {
					PatchManager.setEnabled(PatchActivity.this, p.key, cb.isChecked());
					if (cb.isChecked()) {
						PatchManager.resetApplied(PatchActivity.this, p.key);
					}
					toast(cb.isChecked() ? "已启用，重启 App 后生效" : "已停用，重启 App 后生效");
				}
			});
			}
			row.setBackground(UiTheme.card(this));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
			lp.topMargin = 8;
			row.setLayoutParams(lp);
			listBox.addView(row);
		}
	}
}
