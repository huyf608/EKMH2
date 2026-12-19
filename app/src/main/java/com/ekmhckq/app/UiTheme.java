package com.ekmhckq.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;

/** 全局深浅色与卡片样式，供引导页、视频页等复用 */
public final class UiTheme {

	private UiTheme() {
	}

	// ===== mod UI 覆盖（PatchManager 写入 ui_override_<key>） =====
	private static String ovStr(Context c, String key) {
		return c.getSharedPreferences("ekmhckq", 0).getString("ui_override_" + key, null);
	}

	private static Integer ovColor(Context c, String key) {
		String s = ovStr(c, key);
		if (s == null || s.isEmpty()) return null;
		try { return android.graphics.Color.parseColor(s); } catch (Throwable t) { return null; }
	}

	private static float ovFloat(Context c, String key) {
		String s = ovStr(c, key);
		if (s == null || s.isEmpty()) return -1;
		try { return Float.parseFloat(s); } catch (Throwable t) { return -1; }
	}

	/** 主题模式：0=跟随系统 1=浅色 2=深色 */
	public static int themeMode(Context c) {
		return c.getSharedPreferences("ekmhckq", 0).getInt("theme_mode", 0);
	}

	/** 当前 UI 风格：default / miuix / material */
	public static String style(Context c) {
		return c.getSharedPreferences("ekmhckq", 0).getString("ui_style", "default");
	}

	/** 主题模式优先于风格；Miuix/Material 默认浅色但可被 themeMode 覆盖 */
	public static boolean dark(Context c) {
		int mode = themeMode(c);
		if (mode == 1) return false;   // 浅色
		if (mode == 2) return true;    // 深色
		// 跟随系统：Miuix/Material 强制浅色，默认跟随 dark_ui
		String st = style(c);
		if ("miuix".equals(st) || "material".equals(st)) return false;
		return darkRaw(c);
	}

	private static boolean darkRaw(Context c) {
		return c.getSharedPreferences("ekmhckq", 0).getBoolean("dark_ui", false);
	}

	/** 高性能模式：更快的解压缓冲与并行缩略图（默认关闭） */
	public static boolean fastMode(Context c) {
		return c.getSharedPreferences("ekmhckq", 0).getBoolean("fast_mode", false);
	}

	/** 设备可用的最大线程数（至少 3） */
	public static int maxThreads() {
		return Math.max(3, Runtime.getRuntime().availableProcessors());
	}

	/** 高性能模式的线程数：3 ~ 最高，默认 4 */
	public static int fastThreads(Context c) {
		int max = maxThreads();
		int def = Math.min(4, max);
		int v = c.getSharedPreferences("ekmhckq", 0).getInt("fast_threads", def);
		return Math.max(3, Math.min(max, v));
	}

	/** 强调色：优先用户选择的主题色，否则按风格 */
	public static int accent(Context c) {
		Integer ov = ovColor(c, "accent");
		if (ov != null) return ov;
		String tc = c.getSharedPreferences("ekmhckq", 0).getString("theme_color", "auto");
		if ("green".equals(tc)) return 0xFF3DDC84;
		if ("blue".equals(tc)) return 0xFF3482FF;
		if ("purple".equals(tc)) return 0xFF6750A4;
		if ("orange".equals(tc)) return 0xFFFF8A3D;
		if ("red".equals(tc)) return 0xFFE5484D;
		String st = style(c);
		if ("miuix".equals(st)) return 0xFF3482FF;
		if ("material".equals(st)) return 0xFF6750A4;
		return 0xFF3DDC84;
	}

	public static int bg(Context c) {
		Integer ov = ovColor(c, "bg");
		if (ov != null) return ov;
		return dark(c) ? 0xFF0D0D11 : 0xFFF5F6F8;
	}

	public static int text(Context c) {
		Integer ov = ovColor(c, "text");
		if (ov != null) return ov;
		return dark(c) ? 0xFFF2F2F5 : 0xFF1A1A1C;
	}

	/** 按钮文字：比正文更亮，保证在深色卡片上可读 */
	public static int buttonText(Context c) {
		Integer ov = ovColor(c, "button_text");
		if (ov != null) return ov;
		return dark(c) ? 0xFFDCDCE4 : 0xFF1A1A1C;
	}

	public static int sub(Context c) {
		Integer ov = ovColor(c, "sub");
		if (ov != null) return ov;
		return dark(c) ? 0xFF8A8A96 : 0xFF6E6E78;
	}

	/** 对话框/面板纯色背景（不透明） */
	public static int card0(Context c) {
		Integer ov = ovColor(c, "card0");
		if (ov != null) return ov;
		return dark(c) ? 0xFF141418 : 0xFFFFFFFF;
	}

	public static int cardColor(Context c) {
		Integer ov = ovColor(c, "card");
		if (ov != null) return ov;
		return dark(c) ? 0x14FFFFFF : 0xFFFFFFFF;
	}

	public static int strokeColor(Context c) {
		Integer ov = ovColor(c, "stroke");
		if (ov != null) return ov;
		return dark(c) ? 0x1FFFFFFF : 0xFFE6E8EE;
	}

	/** 卡片圆角（dp），可被 mod 的 ui.card_radius 覆盖 */
	public static int cardRadius(Context c) {
		float v = ovFloat(c, "card_radius");
		return v >= 0 ? dp(c, (int) v) : dp(c, 18);
	}

	/** 按钮圆角（dp），可被 mod 的 ui.button_radius 覆盖 */
	public static int buttonRadius(Context c) {
		float v = ovFloat(c, "button_radius");
		return v >= 0 ? dp(c, (int) v) : dp(c, 14);
	}

	public static GradientDrawable card(Context c) {
		GradientDrawable g = new GradientDrawable();
		g.setCornerRadius(cardRadius(c));
		g.setColor(cardColor(c));
		g.setStroke(dp(c, 1), strokeColor(c));
		return g;
	}

	public static GradientDrawable button(Context c) {
		GradientDrawable g = new GradientDrawable();
		g.setCornerRadius(buttonRadius(c));
		g.setColor(dark(c) ? 0x1AFFFFFF : 0xFFEDF0F5);
		g.setStroke(dp(c, 1), strokeColor(c));
		return g;
	}

	/** 状态栏/导航栏颜色与图标明暗跟随主题 */
	public static void applySystemBars(android.app.Activity a) {
		boolean dark = dark(a);
		android.view.Window w = a.getWindow();
		int color = dark ? 0xFF0D0D11 : 0xFFF5F6F8;
		w.setStatusBarColor(color);
		w.setNavigationBarColor(color);

		int flags = w.getDecorView().getSystemUiVisibility();
		if (dark) flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
		else flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
		w.getDecorView().setSystemUiVisibility(flags);
	}

	public static int dp(Context c, int v) {
		return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
	}
}
