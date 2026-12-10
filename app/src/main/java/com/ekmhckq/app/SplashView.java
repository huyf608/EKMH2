package com.ekmhckq.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 开屏动画：图标由 15/20/31 个碎片拼成。
 *
 * 碎片顶点由同一张网格共享（相邻碎片顶点完全重合），所以拼回去后严丝合缝；
 * 碎片数量与形状每次启动随机，先淡入再向中心聚拢。
 */
public class SplashView extends View {

	public interface OnDone {
		void onDone();
	}

	private static final long DURATION = 2000L;

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Random random = new Random(System.nanoTime());

	private Bitmap icon;
	private final List<Piece> pieces = new ArrayList<Piece>();

	private float iconSize;
	private float iconLeft;
	private float iconTop;

	private float progress;
	private OnDone onDone;
	private boolean started;
	private boolean finished;

	public SplashView(Context c) {
		super(c);
		paint.setFilterBitmap(true);
	}

	public void setOnDone(OnDone cb) {
		this.onDone = cb;
	}

	private void build() {
		if (icon != null || getWidth() == 0) return;
		float w = getWidth();
		float h = getHeight();
		iconSize = Math.min(w * 0.52f, dp(200));
		iconLeft = (w - iconSize) / 2f;
		iconTop = h * 0.34f - iconSize / 2f;

		icon = drawIcon(iconSize);
		buildPieces();
	}

	private Bitmap drawIcon(float size) {
		Bitmap bm = Bitmap.createBitmap((int) size, (int) size, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(bm);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		p.setColor(0xFF15161A);
		c.drawRoundRect(new RectF(0, 0, size, size), size * 0.22f, size * 0.22f, p);

		Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
		t.setColor(Color.WHITE);
		t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
		t.setTextSize(size * 0.40f);
		t.setTextAlign(Paint.Align.CENTER);
		Paint.FontMetrics fm = t.getFontMetrics();
		c.drawText("EK", size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, t);
		return bm;
	}

	/** 随机不规则切割：把图标矩形反复切成 target 块（15 / 20 / 31） */
	private void buildPieces() {
		int mode = random.nextInt(3);
		final int target = mode == 0 ? 15 : (mode == 1 ? 20 : 31);

		List<float[]> parts = new ArrayList<float[]>();
		parts.add(new float[]{0, 0, iconSize, 0, iconSize, iconSize, 0, iconSize});

		int guard = 0;
		while (parts.size() < target && guard++ < 4000) {
			int idx = largestIndex(parts);
			float[] poly = parts.get(idx);
			int n = poly.length / 2;
			float cx = 0, cy = 0;
			for (int i = 0; i < n; i++) {
				cx += poly[i * 2];
				cy += poly[i * 2 + 1];
			}
			cx /= n;
			cy /= n;

			double ang = random.nextDouble() * Math.PI * 2;
			float nx = (float) Math.cos(ang);
			float ny = (float) Math.sin(ang);
			// 切线随机偏移，避免总是从正中间切
			float d = nx * cx + ny * cy + (random.nextFloat() - 0.5f) * iconSize * 0.18f;

			List<float[]> a = clip(poly, nx, ny, d);
			List<float[]> b = clip(poly, -nx, -ny, -d);
			if (a.size() >= 3 && b.size() >= 3) {
				parts.remove(idx);
				parts.add(flatten(a));
				parts.add(flatten(b));
			}
		}

		float spread = Math.max(getWidth(), getHeight()) * 0.6f;
		pieces.clear();
		for (float[] poly : parts) {
			Piece piece = new Piece();
			piece.paths = new ArrayList<Path>();
			Path p = new Path();
			p.moveTo(poly[0], poly[1]);
			for (int i = 2; i < poly.length; i += 2) p.lineTo(poly[i], poly[i + 1]);
			p.close();
			piece.paths.add(p);

			double ang = random.nextDouble() * Math.PI * 2;
			float dist = spread * (0.5f + random.nextFloat() * 0.9f);
			piece.startX = (float) (Math.cos(ang) * dist);
			piece.startY = (float) (Math.sin(ang) * dist) - getHeight() * 0.12f;
			piece.delay = random.nextFloat() * 0.28f;
			piece.fadeDur = 0.20f + random.nextFloat() * 0.14f;
			pieces.add(piece);
		}
	}

	/** 取面积最大的一块，保证切割后大小均匀 */
	private int largestIndex(List<float[]> parts) {
		int best = 0;
		float bestArea = -1;
		for (int i = 0; i < parts.size(); i++) {
			float a = area(parts.get(i));
			if (a > bestArea) {
				bestArea = a;
				best = i;
			}
		}
		return best;
	}

	private static float area(float[] poly) {
		int n = poly.length / 2;
		float s = 0;
		for (int i = 0; i < n; i++) {
			float x1 = poly[i * 2], y1 = poly[i * 2 + 1];
			float x2 = poly[((i + 1) % n) * 2], y2 = poly[((i + 1) % n) * 2 + 1];
			s += x1 * y2 - x2 * y1;
		}
		return Math.abs(s) / 2f;
	}

	/** 半平面裁剪：保留 nx*x + ny*y <= d 的部分（凸多边形仍凸） */
	private static List<float[]> clip(float[] poly, float nx, float ny, float d) {
		List<float[]> out = new ArrayList<float[]>();
		int n = poly.length / 2;
		for (int i = 0; i < n; i++) {
			float ax = poly[i * 2], ay = poly[i * 2 + 1];
			float bx = poly[((i + 1) % n) * 2], by = poly[((i + 1) % n) * 2 + 1];
			float sa = nx * ax + ny * ay - d;
			float sb = nx * bx + ny * by - d;

			if (sa <= 0) out.add(new float[]{ax, ay});
			if ((sa < 0 && sb > 0) || (sa > 0 && sb < 0)) {
				float t = sa / (sa - sb);
				out.add(new float[]{ax + (bx - ax) * t, ay + (by - ay) * t});
			}
		}
		return out;
	}

	private static float[] flatten(List<float[]> pts) {
		float[] out = new float[pts.size() * 2];
		for (int i = 0; i < pts.size(); i++) {
			out[i * 2] = pts.get(i)[0];
			out[i * 2 + 1] = pts.get(i)[1];
		}
		return out;
	}

	private float rnd(float min, float max) {
		return min + random.nextFloat() * (max - min);
	}

	public void start() {
		if (started) return;
		started = true;
		ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
		va.setDuration(DURATION);
		va.setInterpolator(new DecelerateInterpolator(1.5f));
		va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
			@Override
			public void onAnimationUpdate(ValueAnimator a) {
				progress = (Float) a.getAnimatedValue();
				invalidate();
			}
		});
		va.addListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(Animator a) {
				finished = true;
				invalidate();
				if (onDone != null) onDone.onDone();
			}
		});
		va.start();
	}

	@Override
	protected void onSizeChanged(int w, int h, int ow, int oh) {
		super.onSizeChanged(w, h, ow, oh);
		build();
	}

	@Override
	protected void onDraw(Canvas canvas) {
		build();
		canvas.drawColor(UiTheme.bg(getContext()));
		if (icon == null) return;

		if (finished) {
			canvas.drawBitmap(icon, iconLeft, iconTop, paint);
			drawTexts(canvas, 1f);
			return;
		}

		for (Piece pc : pieces) {
			// 淡入
			float alpha = clamp((progress - pc.delay) / pc.fadeDur);
			if (alpha <= 0) continue;

			// 聚拢：后半段开始移动，最后精确归位
			float moveStart = 0.38f + pc.delay * 0.5f;
			float t = clamp((progress - moveStart) / (1f - moveStart));
			float ease = 1f - (1f - t) * (1f - t);
			if (ease > 0.995f) ease = 1f;
			float ox = pc.startX * (1f - ease);
			float oy = pc.startY * (1f - ease);

			int base = canvas.save();
			canvas.translate(iconLeft + ox, iconTop + oy);
			// 略微外扩，消除相邻碎片的抗锯齿细缝
			canvas.scale(1.008f, 1.008f, iconSize / 2f, iconSize / 2f);
			paint.setAlpha((int) (255 * alpha));
			// 每个子路径单独裁剪绘制（多次 clipPath 是交集，不能叠加）
			for (Path p : pc.paths) {
				int s2 = canvas.save();
				canvas.clipPath(p);
				canvas.drawBitmap(icon, 0, 0, paint);
				canvas.restoreToCount(s2);
			}
			paint.setAlpha(255);
			canvas.restoreToCount(base);
		}

		// 末尾用完整图标淡入，彻底消除拼缝
		if (progress > 0.9f) {
			float f = clamp((progress - 0.9f) / 0.1f);
			paint.setAlpha((int) (255 * f));
			canvas.drawBitmap(icon, iconLeft, iconTop, paint);
			paint.setAlpha(255);
		}

		drawTexts(canvas, clamp((progress - 0.55f) / 0.35f));
	}

	private void drawTexts(Canvas canvas, float alpha) {
		if (alpha <= 0) return;
		int w = getWidth();
		int a = (int) (255 * alpha);

		textPaint.setTextAlign(Paint.Align.CENTER);
		textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
		textPaint.setColor(UiTheme.text(getContext()));
		textPaint.setTextSize(sp(21));
		textPaint.setAlpha(a);
		float titleY = iconTop + iconSize + dp(58);
		canvas.drawText("EKMHCKQ", w / 2f, titleY, textPaint);

		textPaint.setColor(UiTheme.sub(getContext()));
		textPaint.setTextSize(sp(12.5f));
		String[] lines = {"遇事不决，可问春风", "春风不语，即随本心", "可若本心坚定，怎会遇事不决"};
		float y = titleY + dp(42);
		for (String s : lines) {
			textPaint.setAlpha((int) (a * 0.9f));
			canvas.drawText(s, w / 2f, y, textPaint);
			y += dp(27);
		}
	}

	private static float clamp(float v) {
		return v < 0 ? 0 : (v > 1 ? 1 : v);
	}

	private float dp(float v) {
		return v * getResources().getDisplayMetrics().density + 0.5f;
	}

	private float sp(float v) {
		return v * getResources().getDisplayMetrics().scaledDensity;
	}

	private static final class Piece {
		List<Path> paths;
		float startX, startY;
		float delay;
		float fadeDur;
	}
}
