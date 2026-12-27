package com.ekmhckq.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

/** 边缘红晕动画：全屏 overlay，四条边向内渐隐（四角也覆盖），duration 后淡出移除 */
public class MotorEdgeGlow {

	public static void show(final Context context, final long duration) {
		if (!MotorRootHelper.isTriggerEnabled(context)) return;
		final long dur = duration > 0 ? Math.min(duration, 10000) : 500;
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				try {
					final WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
					if (wm == null) return;
					final int red = 0xFFFF0000;
					final int clear = 0x00FF0000;
					final View v = new View(context) {
						private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

						@Override
						protected void onDraw(Canvas canvas) {
							int w = getWidth(), h = getHeight();
							if (w <= 0 || h <= 0) return;
							float band = Math.max(1f, Math.min(w, h) * 0.28f);
							p.setShader(new LinearGradient(0, 0, band, 0, red, clear, Shader.TileMode.CLAMP));
							canvas.drawRect(0, 0, band, h, p);
							p.setShader(new LinearGradient(w, 0, w - band, 0, red, clear, Shader.TileMode.CLAMP));
							canvas.drawRect(w - band, 0, w, h, p);
							p.setShader(new LinearGradient(0, 0, 0, band, red, clear, Shader.TileMode.CLAMP));
							canvas.drawRect(0, 0, w, band, p);
							p.setShader(new LinearGradient(0, h, 0, h - band, red, clear, Shader.TileMode.CLAMP));
							canvas.drawRect(0, h - band, w, h, p);
						}
					};
					final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
							WindowManager.LayoutParams.MATCH_PARENT,
							WindowManager.LayoutParams.MATCH_PARENT,
							WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
							WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
									| WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
									| WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
									| WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
							PixelFormat.TRANSLUCENT);
					// 覆盖挖孔/刘海与系统栏区域，避免边缘（如最左侧）漏覆盖
					try { lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; } catch (Throwable ignored) { }
					try { lp.setFitInsetsTypes(0); } catch (Throwable ignored) { }
					try {
						wm.addView(v, lp);
					} catch (Throwable t) {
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
