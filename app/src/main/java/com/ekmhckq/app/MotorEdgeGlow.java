package com.ekmhckq.app;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

/** 边缘红晕动画：全屏 overlay，中心透明、边缘红色，duration 后淡出移除 */
public class MotorEdgeGlow {

	public static void show(final Context context, final long duration) {
		// 触发功能关闭：任何动画拒绝加载
		if (!MotorRootHelper.isTriggerEnabled(context)) return;
		final long dur = duration > 0 ? Math.min(duration, 10000) : 500;
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				try {
					final WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
					if (wm == null) return;
					android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
					int mw = dm.widthPixels, mh = dm.heightPixels;
					float radius = Math.min(mw, mh) * 0.5f;   // 像素：中心到短边
					GradientDrawable g = new GradientDrawable();
					g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
					g.setGradientCenter(0.5f, 0.5f);
					// 中心透明 → 边缘红色（红晕集中在屏幕边缘，不是全屏红）
					g.setColors(new int[]{0x00FF0000, 0x00FF0000, 0x66FF0000, 0xFFFF0000});
					g.setGradientRadius(radius);
					final View v = new View(context);
					v.setBackground(g);
					final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
							WindowManager.LayoutParams.MATCH_PARENT,
							WindowManager.LayoutParams.MATCH_PARENT,
							WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
							WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
									| WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
									| WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
									| WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
							PixelFormat.TRANSLUCENT);
					try {
						wm.addView(v, lp);
					} catch (Throwable t) {
						// 无障碍服务环境：用 ACCESSIBILITY_OVERLAY
						lp.type = 2032;
						wm.addView(v, lp);
					}
					v.setAlpha(1f);
					v.animate().alpha(0f).setStartDelay(dur).setDuration(300).withEndAction(new Runnable() {
						@Override
						public void run() {
							try { wm.removeView(v); } catch (Throwable ignored) { }
						}
					}).start();
				} catch (Throwable ignored) { }
			}
		});
	}
}
