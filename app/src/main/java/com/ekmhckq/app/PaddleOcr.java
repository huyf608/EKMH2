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
import java.util.List;

/** PaddleOCR：DBNet 检测 + 日文 CTC 识别（不依赖 GMS） */
public class PaddleOcr {

	public static class Line {
		public final String text;
		public final Rect box;
		Line(String t, Rect b) { text = t; box = b; }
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
			opts.setIntraOpNumThreads(4);

			det = env.createSession(copyAsset(c, "paddleocr/ch_PP-OCRv4_det_infer.onnx"), opts);
			rec = env.createSession(copyAsset(c, "paddleocr/japan_rec.onnx"), opts);

			dict = new ArrayList<String>();
			dict.add("");                       // blank
			BufferedReader br = new BufferedReader(new InputStreamReader(
					c.getAssets().open("paddleocr/japan_dict.txt"), "UTF-8"));
			String s;
			while ((s = br.readLine()) != null) dict.add(s);
			dict.add(" ");                      // 末尾空格

			ready = true;
			TranslateHelper.log("PaddleOCR 初始化成功，字典 " + dict.size());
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

	/** 整页识别：返回文本行（含坐标） */
	public static List<Line> ocr(Bitmap src) {
		List<Line> out = new ArrayList<Line>();
		if (!ready || src == null) return out;

		Bitmap work = src;
		float scale = 1f;
		int maxSide = Math.max(src.getWidth(), src.getHeight());
		if (maxSide > 2000) {
			scale = 2000f / maxSide;
			work = Bitmap.createScaledBitmap(src,
					(int) (src.getWidth() * scale), (int) (src.getHeight() * scale), true);
		}

		List<Rect> boxes = detect(work);
		TranslateHelper.log("paddle det: " + boxes.size() + " 个文本框");

		for (Rect b : boxes) {
			try {
				String t = recognizeBox(work, b);
				if (t != null && !t.trim().isEmpty()) {
					Rect orig = new Rect((int) (b.left / scale), (int) (b.top / scale),
							(int) (b.right / scale), (int) (b.bottom / scale));
					out.add(new Line(t.trim(), orig));
				}
			} catch (Throwable ignored) { }
		}
		if (work != src) work.recycle();
		return out;
	}

	/** 检测文本框（简化的连通域） */
	private static List<Rect> detect(Bitmap img) {
		List<Rect> res = new ArrayList<Rect>();
		try {
			int w = img.getWidth(), h = img.getHeight();
			// 缩放到 32 的倍数
			int rw = Math.max(32, (w / 32) * 32);
			int rh = Math.max(32, (h / 32) * 32);
			Bitmap rb = Bitmap.createScaledBitmap(img, rw, rh, true);

			float[] data = new float[3 * rw * rh];
			int[] px = new int[rw * rh];
			rb.getPixels(px, 0, rw, 0, 0, rw, rh);
			for (int i = 0; i < px.length; i++) {
				int p = px[i];
				float r = ((p >> 16) & 0xFF) / 255f;
				float g = ((p >> 8) & 0xFF) / 255f;
				float b = p & 0xFF;
				b = (b / 255f);
				data[i] = (r - 0.5f) / 0.5f;
				data[rw * rh + i] = (g - 0.5f) / 0.5f;
				data[2 * rw * rh + i] = (b - 0.5f) / 0.5f;
			}
			rb.recycle();

			long[] shape = {1, 3, rh, rw};
			OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape);
			OrtSession.Result r = det.run(java.util.Collections.singletonMap("x", t));
			float[][][][] prob = (float[][][][]) r.get(0).getValue();
			t.close();

			int ph = prob[0][0].length, pw = prob[0][0][0].length;
			boolean[] mask = new boolean[pw * ph];
			for (int y = 0; y < ph; y++)
				for (int x = 0; x < pw; x++)
					mask[y * pw + x] = prob[0][0][y][x] > 0.3f;

			// 连通域
			boolean[] seen = new boolean[pw * ph];
			int[] stack = new int[pw * ph];
			for (int i = 0; i < mask.length; i++) {
				if (!mask[i] || seen[i]) continue;
				int top = 0, minX = pw, maxX = 0, minY = ph, maxY = 0, cnt = 0;
				stack[top++] = i;
				seen[i] = true;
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
				if (cnt < 20) continue;
				float sx = (float) w / pw, sy = (float) h / ph;
				// DBNet 正常要 unclip 外扩，这里简化成外扩 25%
				float padX = (maxX - minX) * 0.25f * sx + 3;
				float padY = (maxY - minY) * 0.25f * sy + 3;
				Rect rect = new Rect((int) Math.max(0, minX * sx - padX), (int) Math.max(0, minY * sy - padY),
						(int) Math.min(w - 1, (maxX + 1) * sx + padX), (int) Math.min(h - 1, (maxY + 1) * sy + padY));
				if (rect.width() < 8 || rect.height() < 8) continue;
				res.add(rect);
			}
			r.close();
		} catch (Throwable t) {
			TranslateHelper.log("paddle det 异常: " + t);
		}
		return res;
	}

	/** 识别单个框；竖排先转 90° */
	private static String recognizeBox(Bitmap img, Rect box) throws Exception {
		Rect clip = new Rect(Math.max(0, box.left), Math.max(0, box.top),
				Math.min(img.getWidth(), box.right), Math.min(img.getHeight(), box.bottom));
		if (clip.width() < 4 || clip.height() < 4) return null;
		Bitmap sub = Bitmap.createBitmap(img, clip.left, clip.top, clip.width(), clip.height());

		boolean vertical = clip.height() > clip.width() * 1.4f;
		if (vertical) {
			android.graphics.Matrix m = new android.graphics.Matrix();
			m.postRotate(90);
			sub = Bitmap.createBitmap(sub, 0, 0, sub.getWidth(), sub.getHeight(), m, true);
		}
		String text = rec(sub);
		if (vertical && text != null) text = text.replace(" ", "");
		return text;
	}

	/** CTC 识别 */
	private static String rec(Bitmap img) throws Exception {
		int targetH = 48;
		int w = Math.max(8, (int) (img.getWidth() * (float) targetH / img.getHeight()));
		w = Math.min(w, 1000);
		Bitmap rb = Bitmap.createScaledBitmap(img, w, targetH, true);

		float[] data = new float[3 * targetH * w];
		int[] px = new int[w * targetH];
		rb.getPixels(px, 0, w, 0, 0, w, targetH);
		rb.recycle();
		for (int i = 0; i < px.length; i++) {
			int p = px[i];
			data[i] = (((p >> 16) & 0xFF) / 255f - 0.5f) / 0.5f;
			data[w * targetH + i] = (((p >> 8) & 0xFF) / 255f - 0.5f) / 0.5f;
			data[2 * w * targetH + i] = ((p & 0xFF) / 255f - 0.5f) / 0.5f;
		}
		long[] shape = {1, 3, targetH, w};
		OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape);
		OrtSession.Result r = rec.run(java.util.Collections.singletonMap("x", t));
		float[][][] out = (float[][][]) r.get(0).getValue();
		t.close();

		StringBuilder sb = new StringBuilder();
		int prev = -1;
		int T = out[0].length;
		for (int i = 0; i < T; i++) {
			int best = 0;
			float bv = out[0][i][0];
			for (int k = 1; k < out[0][i].length; k++) {
				if (out[0][i][k] > bv) { bv = out[0][i][k]; best = k; }
			}
			if (best != 0 && best != prev && best < dict.size()) sb.append(dict.get(best));
			prev = best;
		}
		r.close();
		return sb.toString();
	}
}
