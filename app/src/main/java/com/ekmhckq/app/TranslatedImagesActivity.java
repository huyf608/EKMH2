package com.ekmhckq.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;

/** 「翻译后的图片」界面：列出已翻译章节（带首图封面），支持清理翻译缓存 */
public class TranslatedImagesActivity extends Activity {

	private final List<File> dirs = new ArrayList<File>();
	private final List<TextView> rainbowViews = new ArrayList<TextView>();
	private BaseAdapter adapter;
	private TextView empty;
	private final Handler rainbowHandler = new Handler(Looper.getMainLooper());
	private final Runnable rainbowTick = new Runnable() {
		@Override public void run() {
			float t = (System.currentTimeMillis() % 1600) / 1600f * 360f;
			int c = android.graphics.Color.HSVToColor(new float[]{t, 0.85f, 1f});
			for (TextView v : rainbowViews) { try { v.setTextColor(c); } catch (Throwable ignored) { } }
			rainbowHandler.postDelayed(this, 60);
		}
	};

	private int dp(float v) {
		return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setBackgroundColor(UiTheme.bg(this));
		int pad = (int) (16 * getResources().getDisplayMetrics().density + 0.5f);
		root.setPadding(pad, pad, pad, pad);

		TextView title = new TextView(this);
		title.setText("翻译后的图片");
		title.setTextColor(UiTheme.text(this));
		title.setTextSize(19);
		root.addView(title);

		TextView desc = new TextView(this);
		desc.setText("被翻译后的图片支持直接保存；未在倒计时内保存的会消失");
		desc.setTextColor(UiTheme.sub(this));
		desc.setTextSize(12);
		desc.setPadding(0, pad / 4, 0, pad / 2);
		root.addView(desc);

		TextView clear = new TextView(this);
		clear.setText("删除");
		clear.setTextColor(0xFFFF3B30);
		clear.setTextSize(15);
		clear.setBackground(UiTheme.button(this));
		int hp = (int) (20 * getResources().getDisplayMetrics().density + 0.5f);
		int vp = (int) (10 * getResources().getDisplayMetrics().density + 0.5f);
		clear.setPadding(hp, vp, hp, vp);
		clear.setGravity(android.view.Gravity.CENTER);
		android.widget.LinearLayout.LayoutParams clp = new android.widget.LinearLayout.LayoutParams(
				android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
				android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
		clp.topMargin = pad / 4; clp.bottomMargin = pad / 3;
		clear.setLayoutParams(clp);
		clear.setOnClickListener(new View.OnClickListener() {
			@Override public void onClick(View v) { clearCache(); }
		});
		root.addView(clear);

		empty = new TextView(this);
		empty.setText("暂无翻译后的图片");
		empty.setTextColor(UiTheme.sub(this));
		empty.setTextSize(14);
		empty.setPadding(0, pad, 0, 0);
		root.addView(empty);

		ListView lv = new ListView(this);
		lv.setDivider(null);
		lv.setDividerHeight(pad / 2);
		root.addView(lv, new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

		setContentView(root);

		adapter = new BaseAdapter() {
			@Override public int getCount() { return dirs.size(); }
			@Override public Object getItem(int p) { return dirs.get(p); }
			@Override public long getItemId(int p) { return p; }
			@Override public View getView(int p, View c, ViewGroup parent) {
				LinearLayout row = new LinearLayout(TranslatedImagesActivity.this);
				row.setOrientation(LinearLayout.HORIZONTAL);
				row.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);
				row.setBackground(UiTheme.card(TranslatedImagesActivity.this));
				File dir = dirs.get(p);

				ImageView iv = new ImageView(TranslatedImagesActivity.this);
				int s = (int) (72 * getResources().getDisplayMetrics().density + 0.5f);
				LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(s, s);
				ilp.rightMargin = pad / 2;
				iv.setLayoutParams(ilp);
				iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
				iv.setImageBitmap(coverOf(dir));
				row.addView(iv);

				LinearLayout texts = new LinearLayout(TranslatedImagesActivity.this);
				texts.setOrientation(LinearLayout.VERTICAL);
				TextView name = new TextView(TranslatedImagesActivity.this);
				name.setText(dir.getName());
				name.setTextColor(UiTheme.text(TranslatedImagesActivity.this));
				name.setTextSize(15);
				texts.addView(name);
				final String nm = dir.getName();
				final boolean saved = TranslatedImages.isSaved(TranslatedImagesActivity.this, nm);
				TextView sub = new TextView(TranslatedImagesActivity.this);
				if (saved) {
					sub.setText("已保存 · " + countPng(dir) + " 张");
					sub.setTextColor(UiTheme.sub(TranslatedImagesActivity.this));
				} else {
					SpannableStringBuilder ssb = new SpannableStringBuilder();
					ssb.append("请在 ");
					int st = ssb.length();
					ssb.append(TranslatedImages.countdown(dir));
					ssb.setSpan(new ForegroundColorSpan(0xFFFF3B30), st, ssb.length(), 0);
					ssb.append(" 结束前保存 · " + countPng(dir) + " 张");
					sub.setText(ssb);
					sub.setTextColor(UiTheme.sub(TranslatedImagesActivity.this));
				}
				sub.setTextSize(12);
				texts.addView(sub);
				row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

				// 右侧保存按钮（保存后变动态彩色/已保存）
				final TextView saveBtn = new TextView(TranslatedImagesActivity.this);
				saveBtn.setText(saved ? "已保存" : "保存");
				saveBtn.setTextSize(13);
				saveBtn.setGravity(android.view.Gravity.CENTER);
				saveBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
				saveBtn.setBackground(UiTheme.button(TranslatedImagesActivity.this));
				if (saved) {
					saveBtn.setTextColor(0xFFFF3B30);
					rainbowViews.add(saveBtn);
				} else {
					saveBtn.setTextColor(UiTheme.accent(TranslatedImagesActivity.this));
					saveBtn.setOnClickListener(new View.OnClickListener() {
						@Override public void onClick(View v) {
							boolean ok = TranslatedImages.saveChapter(TranslatedImagesActivity.this, nm);
							if (!ok) {
								// 尚无 zip（旧缓存）则先打包再保存
								TranslatedImages.packageZip(TranslatedImagesActivity.this, dir, nm);
								ok = TranslatedImages.saveChapter(TranslatedImagesActivity.this, nm);
							}
							if (ok) {
								Toast.makeText(TranslatedImagesActivity.this,
										"已保存为 已保存" + nm + ".zip", Toast.LENGTH_SHORT).show();
								refresh();
							} else {
								Toast.makeText(TranslatedImagesActivity.this, "保存失败", Toast.LENGTH_SHORT).show();
							}
						}
					});
				}
				row.addView(saveBtn);

				row.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) { open(p); }
				});
				return row;
			}
		};
		lv.setAdapter(adapter);

		refresh();
	}

	@Override
	protected void onResume() {
		super.onResume();
		refresh();
		rainbowHandler.removeCallbacks(rainbowTick);
		rainbowHandler.post(rainbowTick);
	}

	@Override
	protected void onPause() {
		super.onPause();
		rainbowHandler.removeCallbacks(rainbowTick);
	}

	private void refresh() {
		TranslatedImages.purgeExpired(this);
		dirs.clear();
		File[] ds = TranslatedImages.root(this).listFiles();
		if (ds != null) {
			for (File d : ds) if (d.isDirectory() && countPng(d) > 0) dirs.add(d);
		}
		empty.setVisibility(dirs.isEmpty() ? View.VISIBLE : View.GONE);
		rainbowViews.clear();
		if (adapter != null) adapter.notifyDataSetChanged();
	}

	private static int countPng(File d) {
		File[] fs = d.listFiles();
		int n = 0;
		if (fs != null) for (File f : fs) if (f.isFile() && f.getName().endsWith(".png")) n++;
		return n;
	}

	private Bitmap coverOf(File d) {
		try {
			File[] fs = d.listFiles();
			if (fs == null) return null;
			for (File f : fs) {
				if (!f.isFile() || !f.getName().endsWith(".png")) continue;
				BitmapFactory.Options o = new BitmapFactory.Options();
				o.inSampleSize = 4;
				return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
			}
		} catch (Throwable ignored) { }
		return null;
	}

	private void open(int p) {
		File d = dirs.get(p);
		Intent i = new Intent(this, ReaderActivity.class);
		i.putExtra("dirs", new String[]{d.getAbsolutePath()});
		i.putExtra("start", 0);
		i.putExtra("title", d.getName());
		i.putExtra("showTranslated", true);
		startActivity(i);
	}

	private void clearCache() {
		if (dirs.isEmpty()) {
			Toast.makeText(this, "没有可清理的翻译缓存", Toast.LENGTH_SHORT).show();
			return;
		}
		final String[] names = new String[dirs.size()];
		for (int i = 0; i < dirs.size(); i++) names[i] = dirs.get(i).getName();
		final boolean[] checked = new boolean[dirs.size()];
		UiDialog.multiSelect(this, "选择要清理的翻译缓存", names, checked, "清理所选", "取消",
				new UiDialog.OnMulti() {
					@Override public void onMulti(final boolean[] c) {
						final List<File> sel = new ArrayList<File>();
						for (int i = 0; i < c.length; i++) if (c[i]) sel.add(dirs.get(i));
						if (sel.isEmpty()) return;
						UiDialog.confirm(TranslatedImagesActivity.this, "确认清理",
								"将删除选中的 " + sel.size() + " 个章节的翻译缓存（含未保存的译文与 未保存xxx章节.zip）；未保存内容将消失且不可恢复；已保存到 App 私有目录的 已保存xxx章节.zip 不受影响。",
								"清理", "取消", new Runnable() {
									@Override public void run() {
										for (File d : sel) {
											TranslatedImages.deleteDir(d);
											if (!TranslatedImages.isSaved(TranslatedImagesActivity.this, d.getName())) {
												TranslatedImages.pendingZip(TranslatedImagesActivity.this, d.getName()).delete();
											}
										}
										refresh();
										Toast.makeText(TranslatedImagesActivity.this,
												"已清理 " + sel.size() + " 个章节的翻译缓存", Toast.LENGTH_SHORT).show();
									}
								}, null);
					}
				});
	}
}
