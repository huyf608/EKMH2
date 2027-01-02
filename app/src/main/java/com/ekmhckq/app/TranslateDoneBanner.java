package com.ekmhckq.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** 翻译完成横幅：从屏幕顶部滑下（像短信横幅），显示 章节已处理完成 + 主题色进度条 + 前往查看 */
public final class TranslateDoneBanner {

	private static View current;
	private static final Handler handler = new Handler(Looper.getMainLooper());

	private TranslateDoneBanner() { }

	private static int dp(Context c, int v) {
		return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int statusBar(Context c) {
		try {
			int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
			if (id > 0) return c.getResources().getDimensionPixelSize(id);
		} catch (Throwable ignored) { }
		return 0;
	}

	public static void show(final Context ctx, final String chapterName, final java.io.File chapterDir) {
		handler.post(new Runnable() {
			@Override public void run() {
				try {
					if (!(ctx instanceof Activity)) return;
					final Activity act = (Activity) ctx;
					final Context app = act;
					final ViewGroup root = (ViewGroup) act.getWindow().getDecorView();
					if (current != null) {
						try { ((ViewGroup) current.getParent()).removeView(current); } catch (Throwable ignored) { }
						current = null;
					}
					int d = dp(app, 1);
					LinearLayout card = new LinearLayout(app);
					card.setOrientation(LinearLayout.VERTICAL);
					card.setPadding(16 * d, 12 * d, 16 * d, 8 * d);
					GradientDrawable bg = UiTheme.card(app);
					card.setBackground(bg);

					TextView title = new TextView(app);
					title.setText(chapterName + " 章节已处理完成");
					title.setTextColor(UiTheme.text(app));
					title.setTextSize(15);
					card.addView(title);

					ProgressBar pb = new ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
					pb.setIndeterminate(true);
					try {
						pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(UiTheme.accent(app)));
					} catch (Throwable ignored) { }
					LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
							LinearLayout.LayoutParams.MATCH_PARENT, dp(app, 4));
					plp.topMargin = 8 * d;
					card.addView(pb, plp);

					TextView go = new TextView(app);
					go.setText("前往查看");
					go.setTextColor(UiTheme.accent(app));
					go.setTextSize(13);
					go.setGravity(Gravity.END);
					go.setPadding(0, 6 * d, 0, 0);
					go.setOnClickListener(new View.OnClickListener() {
						@Override public void onClick(View v) {
							dismiss();
							try {
								Intent i = new Intent(app, ReaderActivity.class);
								i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
								i.putExtra("dirs", new String[]{chapterDir.getAbsolutePath()});
								i.putExtra("start", 0);
								i.putExtra("title", chapterName);
								i.putExtra("showTranslated", true);
								app.startActivity(i);
							} catch (Throwable ignored) { }
						}
					});
					card.addView(go);

					FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
							FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
					lp.gravity = Gravity.TOP;
					lp.topMargin = statusBar(app) + 6 * d;
					lp.leftMargin = 8 * d;
					lp.rightMargin = 8 * d;
					root.addView(card, lp);
					current = card;
					card.setTranslationY(-240 * d);
					card.animate().translationY(0).setDuration(300).start();
					handler.postDelayed(new Runnable() {
						@Override public void run() { dismiss(); }
					}, 8000);
				} catch (Throwable ignored) { }
			}
		});
	}

	public static void dismiss() {
		handler.post(new Runnable() {
			@Override public void run() {
				try { if (current != null && current.getParent() instanceof ViewGroup) ((ViewGroup) current.getParent()).removeView(current); } catch (Throwable ignored) { }
				current = null;
			}
		});
	}
}
