package com.ekmhckq.app;

import android.graphics.Bitmap;
import android.graphics.Rect;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** PaddleOCR：DBNet 检测 + 日文 CTC 识别（按列聚合竖排文字） */
public class PaddleOcr {

	public static class Line {
		public final String text;
		public final Rect box;
		public final boolean vertical;
		Line(String t, Rect b, boolean v) { text = t; box = b; vertical = v; }
	}

	private static OrtEnvironment env;
	private static OrtSession det, rec;
	private static List<String> dict;
	private static boolean ready = false;

	public static synchronized boolean init(android.content.Context c) {
		if (ready) return true;
		try {
			env = OrtEnvironment.getEnvironment();
			OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
			int th = UiTheme.fastMode(c) ? UiTheme.maxThreads() : 4;
			opts.setIntraOpNumThreads(th);
			TranslateHelper.log("PaddleOCR 线程数=" + th);
			det = env.createSession(copyAsset(c, "paddleocr/ch_PP-OCRv4_det_infer.onnx"), opts);
			rec = env.createSession(copyAsset(c, "paddleocr/ch_PP-OCRv4_rec_infer.onnx"), opts);

			dict = new ArrayList<String>();
			dict.add("");
			BufferedReader br = new BufferedReader(new InputStreamReader(
					c.getAssets().open("paddleocr/ppocr_keys_v1.txt"), "UTF-8"));
			String s;
			while ((s = br.readLine()) != null) dict.add(s);
			dict.add(" ");

			ready = true;
			TranslateHelper.log("PaddleOCR 就绪，字典 " + dict.size());
			return true;
		} catch (Throwable t) {
			TranslateHelper.log("PaddleOCR 初始化失败: " + t);
			return false;
		}
	}

	private static String copyAsset(android.content.Context c, String name) throws Exception {
		java.io.File f = new java.io.File(c.getFilesDir(), new java.io.File(name).getName());
		if (!f.exists() || f.length() < 1024) {
			InputStream in = c.getAssets().open(name);
			java.io.FileOutputStream out = new java.io.FileOutputStream(f);
			byte[] buf = new byte[1 << 16];
			int n;
			while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
			out.close(); in.close();
		}
		return f.getAbsolutePath();
	}

	/** 整页识别 */
	public static List<Line> ocr(Bitmap src) {
		List<Line> out = new ArrayList<Line>();
		if (!ready || src == null) return out;

		Bitmap work = src;
		float scale = 1f;
		int maxSide = Math.max(src.getWidth(), src.getHeight());
		if (maxSide > 1600) {
			scale = 1600f / maxSide;
			work = Bitmap.createScaledBitmap(src,
					(int) (src.getWidth() * scale), (int) (src.getHeight() * scale), true);
		}

		List<Rect> blocks = detectBlocks(work);
		logBoxes("原始连通域", blocks, work.getWidth(), work.getHeight());

		List<Rect> cols = groupColumns(blocks, work.getWidth(), work.getHeight());
		logBoxes("按列聚合", cols, work.getWidth(), work.getHeight());

		for (Rect b : cols) {
			try {
				String t = recognize(b, work);
				if (t != null && !t.trim().isEmpty()) {
					// 关键：box 是缩小图坐标，必须还原到调用方的坐标系
					Rect real = b;
					if (scale != 1f) {
						real = new Rect((int) (b.left / scale), (int) (b.top / scale),
								(int) (b.right / scale), (int) (b.bottom / scale));
					}
					out.add(new Line(t.trim(), real, b.height() > b.width() * 1.4f));
				}
			} catch (Throwable ignored) { }
		}
		if (work != src) work.recycle();
		return out;
	}

	private static void logBoxes(String tag, List<Rect> bs, int w, int h) {
		StringBuilder sb = new StringBuilder(tag + ": " + bs.size() + " 个");
		for (int i = 0; i < Math.min(6, bs.size()); i++) {
			Rect r = bs.get(i);
			sb.append(" [").append(r.left).append(",").append(r.top).append(",")
					.append(r.width()).append("x").append(r.height()).append("]");
		}
		TranslateHelper.log(sb.toString());
	}

	/** 检测连通域（粗过滤） */
	private static List<Rect> detectBlocks(Bitmap img) {
		List<Rect> res = new ArrayList<Rect>();
		try {
			int w = img.getWidth(), h = img.getHeight();
			// 向上取整到 32 的倍数（向下取整会让图缩小、字变形）
			int rw = Math.max(32, ((w + 31) / 32) * 32);
			int rh = Math.max(32, ((h + 31) / 32) * 32);
			Bitmap rb = Bitmap.createScaledBitmap(img, rw, rh, true);

			float[] data = new float[3 * rw * rh];
			int[] px = new int[rw * rh];
			rb.getPixels(px, 0, rw, 0, 0, rw, rh);
			rb.recycle();
			// C++ 预处理（失败时回退纯 Java）
			boolean done1 = false;
			try { OcrNative.normBgr(px, rw, rh, data); done1 = true; } catch (Throwable ignored) { }
			if (!done1) {
				for (int i = 0; i < px.length; i++) {
					int p = px[i];
					// PaddleOCR 用 BGR 通道（OpenCV 传统）
					data[i] = ((p & 0xFF) / 255f - 0.5f) / 0.5f;
					data[rw * rh + i] = (((p >> 8) & 0xFF) / 255f - 0.5f) / 0.5f;
					data[2 * rw * rh + i] = (((p >> 16) & 0xFF) / 255f - 0.5f) / 0.5f;
				}
			}
			long[] shape = {1, 3, rh, rw};
			OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape);
			OrtSession.Result r = det.run(Collections.singletonMap("x", t));
			float[][][][] prob = (float[][][][]) r.get(0).getValue();
			t.close();

			int ph = prob[0][0].length, pw = prob[0][0][0].length;
			boolean[] mask = new boolean[pw * ph];
			for (int y = 0; y < ph; y++)
				for (int x = 0; x < pw; x++)
					mask[y * pw + x] = prob[0][0][y][x] > 0.18f;

			boolean[] seen = new boolean[pw * ph];
			int[] stack = new int[pw * ph];
			float sx = (float) w / pw, sy = (float) h / ph;
			for (int i = 0; i < mask.length; i++) {
				if (!mask[i] || seen[i]) continue;
				int top = 0, minX = pw, maxX = 0, minY = ph, maxY = 0, cnt = 0;
				stack[top++] = i; seen[i] = true;
				while (top > 0) {
					int cur = stack[--top];
					int cx = cur % pw, cy = cur / pw;
					cnt++;
					if (cx < minX) minX = cx;
					if (cx > maxX) maxX = cx;
					if (cy < minY) minY = cy;
					if (cy > maxY) maxY = cy;
					for (int dy = -1; dy <= 1; dy++)
						for (int dx = -1; dx <= 1; dx++) {
							int nx = cx + dx, ny = cy + dy;
							if (nx < 0 || ny < 0 || nx >= pw || ny >= ph) continue;
							int ni = ny * pw + nx;
							if (mask[ni] && !seen[ni]) { seen[ni] = true; stack[top++] = ni; }
						}
				}
				if (cnt < 8) continue;

				// ① box_score_fast：框内概率均值，过滤低置信框
				float sum = 0; int total = 0;
				for (int yy = minY; yy <= maxY; yy++)
					for (int xx = minX; xx <= maxX; xx++) {
						sum += prob[0][0][yy][xx]; total++;
					}
				float score = total == 0 ? 0 : sum / total;
				if (score < 0.45f) continue;

				// ② unclip：按 面积*ratio/周长 向外扩（DBNet 的标准做法）
				int bw = maxX - minX + 1, bh = maxY - minY + 1;
				float area = bw * bh;
				float perim = 2f * (bw + bh);
				float dist = perim > 0 ? area * 1.5f / perim : 0;
				int dl = (int) (minX * sx - dist * sx);
				int dt = (int) (minY * sy - dist * sy);
				int dr = (int) ((maxX + 1) * sx + dist * sx);
				int db = (int) ((maxY + 1) * sy + dist * sy);
				Rect rect = new Rect(Math.max(0, dl), Math.max(0, dt),
						Math.min(w - 1, dr), Math.min(h - 1, db));
				if (rect.width() < 5 || rect.height() < 5) continue;
				TranslateHelper.log("  det框 score=" + String.format("%.2f", score)
						+ " cnt=" + cnt + " -> " + rect);
				res.add(rect);
			}
			r.close();
		} catch (Throwable t) {
			TranslateHelper.log("paddle det 异常: " + t);
		}
		return res;
	}

	/** 把连通域按列聚合（竖排）或按行聚合（横排） */
	private static List<Rect> groupColumns(List<Rect> blocks, int w, int h) {
		List<Rect> out = new ArrayList<Rect>();
		if (blocks.isEmpty()) return out;

		// 判断这一页主要是横排还是竖排：多数框宽度 > 高度就是横排
		int horiz = 0;
		for (Rect r : blocks) if (r.width() > r.height()) horiz++;
		boolean horizontalPage = horiz * 2 > blocks.size();
		TranslateHelper.log("页面判断: " + (horizontalPage ? "横排" : "竖排")
				+ " (宽>高 " + horiz + "/" + blocks.size() + ")");
		if (horizontalPage) {
			return groupRows(blocks, w, h);
		}

		// 按 left 排序，再按 x 邻近聚成列
		List<Rect> sorted = new ArrayList<Rect>(blocks);
		Collections.sort(sorted, new Comparator<Rect>() {
			@Override public int compare(Rect a, Rect b) { return a.left - b.left; }
		});

		List<List<Rect>> cols = new ArrayList<List<Rect>>();
		for (Rect r : sorted) {
			boolean put = false;
			for (List<Rect> col : cols) {
				Rect last = col.get(col.size() - 1);
				int overlapX = Math.min(last.right, r.right) - Math.max(last.left, r.left);
				int minW = Math.min(last.width(), r.width());
				if (overlapX > minW * 0.5f) { col.add(r); put = true; break; }
			}
			if (!put) {
				List<Rect> col = new ArrayList<Rect>();
				col.add(r);
				cols.add(col);
			}
		}

		for (List<Rect> col : cols) {
			int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, rr = 0, b = 0;
			for (Rect r : col) {
				l = Math.min(l, r.left); t = Math.min(t, r.top);
				rr = Math.max(rr, r.right); b = Math.max(b, r.bottom);
			}
			// 外扩一点，让 rec 拿到完整字形
			int padX = Math.max(2, (rr - l) / 8);
			int padY = Math.max(2, (b - t) / 20);
			l = Math.max(0, l - padX); rr = Math.min(w - 1, rr + padX);
			t = Math.max(0, t - padY); b = Math.min(h - 1, b + padY);
			// 竖排列框不能太窄：宽至少取 高度的 1/12（约一个字宽）
			int minW = Math.max(28, (b - t) / 12);
			if (rr - l < minW) {
				int cx = (l + rr) / 2;
				l = Math.max(0, cx - minW / 2);
				rr = Math.min(w - 1, cx + minW / 2);
			}
			Rect box = new Rect(l, t, rr, b);
			// 过滤整页级的框
			if (box.width() > w * 0.6f || box.height() > h * 0.6f) {
				TranslateHelper.log("跳过超大列 " + box);
				continue;
			}
			out.add(box);
		}
		return out;
	}

	/** 横排页：按 y 重叠聚成行 */
	private static List<Rect> groupRows(List<Rect> blocks, int w, int h) {
		List<Rect> out = new ArrayList<Rect>();
		List<Rect> sorted = new ArrayList<Rect>(blocks);
		Collections.sort(sorted, new Comparator<Rect>() {
			@Override public int compare(Rect a, Rect b) { return a.top - b.top; }
		});
		List<List<Rect>> rows = new ArrayList<List<Rect>>();
		for (Rect r : sorted) {
			boolean put = false;
			for (List<Rect> row : rows) {
				Rect last = row.get(row.size() - 1);
				int overlapY = Math.min(last.bottom, r.bottom) - Math.max(last.top, r.top);
				int minH = Math.min(last.height(), r.height());
				if (overlapY > minH * 0.5f) { row.add(r); put = true; break; }
			}
			if (!put) {
				List<Rect> row = new ArrayList<Rect>();
				row.add(r);
				rows.add(row);
			}
		}
		for (List<Rect> row : rows) {
			int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, rr = 0, b = 0;
			for (Rect r : row) {
				l = Math.min(l, r.left); t = Math.min(t, r.top);
				rr = Math.max(rr, r.right); b = Math.max(b, r.bottom);
			}
			int padX = Math.max(3, (rr - l) / 40);
			int padY = Math.max(2, (b - t) / 6);
			l = Math.max(0, l - padX); rr = Math.min(w - 1, rr + padX);
			t = Math.max(0, t - padY); b = Math.min(h - 1, b + padY);
			Rect box = new Rect(l, t, rr, b);
			if (box.width() > w * 0.98f && box.height() > h * 0.5f) continue;
			out.add(box);
		}
		return out;
	}

	/** 识别一个框（竖排旋转 90°） */
	private static String recognize(Rect box, Bitmap img) {
		try {
			Rect clip = new Rect(Math.max(0, box.left), Math.max(0, box.top),
					Math.min(img.getWidth(), box.right), Math.min(img.getHeight(), box.bottom));
			if (clip.width() < 4 || clip.height() < 4) return null;
			Bitmap sub = Bitmap.createBitmap(img, clip.left, clip.top, clip.width(), clip.height());
			boolean vertical = clip.height() > clip.width() * 1.4f;
			// 日文排版方向多样（上下/下上/左右/右左），把候选方向都试一遍取置信度最高
			RecResult best = null;
			int bestDeg = 0;
			int[] degs = vertical ? new int[]{270, 90} : new int[]{0, 180};
			for (int deg : degs) {
				Bitmap cand = deg == 0 ? sub : rotate(sub, deg);
				try {
					RecResult r = recWithScore(cand);
					float score = r.score;
					// 以标点开头的多半是读反了，降权
					if (!r.text.isEmpty()) {
						char c0 = r.text.charAt(0);
						if (c0 == '。' || c0 == '、' || c0 == '！' || c0 == '？'
								|| c0 == '」' || c0 == '「') {
							score *= 0.4f;
						}
					}
					if (best == null || score > best.score) { best = new RecResult(r.text, score); bestDeg = deg; }
				} catch (Throwable ignored) { }
			}
			if (best == null) return null;
			TranslateHelper.log("  rec框 " + clip + " 方向=" + bestDeg
					+ " 置信度=" + String.format("%.2f", best.score)
					+ " 文本=" + best.text);
			String t = best.text;
			if (vertical && t != null) t = t.replace(" ", "");
			return t;
		} catch (Throwable t) {
			return null;
		}
	}

	static class RecResult {
		final String text;
		final float score;
		RecResult(String t, float s) { text = t; score = s; }
	}

	private static Bitmap rotate(Bitmap src, int deg) {
		android.graphics.Matrix m = new android.graphics.Matrix();
		m.postRotate(deg);
		return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
	}

	/** CTC 解码（返回文本与平均置信度） */
	private static RecResult recWithScore(Bitmap img) throws Exception {
		int targetH = 48;

		int w = Math.max(8, (int) (img.getWidth() * (float) targetH / img.getHeight()));
		w = Math.min(w, 3200);   // 长横排不压缩，避免字糊
		Bitmap rb = Bitmap.createScaledBitmap(img, w, targetH, true);

		float[] data = new float[3 * targetH * w];
		int[] px = new int[w * targetH];
		rb.getPixels(px, 0, w, 0, 0, w, targetH);
		rb.recycle();
		boolean done2 = false;
		try { OcrNative.normBgr(px, w, targetH, data); done2 = true; } catch (Throwable ignored) { }
		if (!done2) {
			for (int i = 0; i < px.length; i++) {
				int p = px[i];
				// BGR
				data[i] = ((p & 0xFF) / 255f - 0.5f) / 0.5f;
				data[w * targetH + i] = (((p >> 8) & 0xFF) / 255f - 0.5f) / 0.5f;
				data[2 * w * targetH + i] = (((p >> 16) & 0xFF) / 255f - 0.5f) / 0.5f;
			}
		}
		long[] shape = {1, 3, targetH, w};
		OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape);
		OrtSession.Result r = rec.run(Collections.singletonMap("x", t));
		float[][][] out = (float[][][]) r.get(0).getValue();
		t.close();
		r.close();

		StringBuilder sb = new StringBuilder();
		int prev = -1;
		float sum = 0f;
		int cnt = 0;
		for (int i = 0; i < out[0].length; i++) {
			float[] row = out[0][i];
			int best = 0;
			float bv = row[0];
			for (int k = 1; k < row.length; k++) {
				if (row[k] > bv) { bv = row[k]; best = k; }
			}
			if (best != 0) { sum += bv; cnt++; }
			if (best != 0 && best != prev && best < dict.size()) sb.append(dict.get(best));
			prev = best;
		}
		return new RecResult(sb.toString(), cnt == 0 ? 0f : sum / cnt);
	}

	private static String rec(Bitmap img) throws Exception {
		RecResult r = recWithScore(img);
		return r.text;
	}

	public static void log(String s) { TranslateHelper.log(s); }
}
