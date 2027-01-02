package com.ekmhckq.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 内置离线「繁体中文 → 简体中文」：
 * 识别漫画图片里的繁体中文（只保留两种排版：从左到右横排 / 从上到下竖排），
 * 转成简体后按原位置精准覆盖绘制。输出到 outDir，文件名与原图一致（PNG）。
 */
public class TranslateHelper {

	public interface Progress {
		void onPage(int index, int total, String name);
	}

	/** 上一次翻译的统计：识别行数 / 成功转换行数 */
	public static volatile int statLines = 0;
	public static volatile int statTranslated = 0;
	private static java.io.FileWriter debugWriter;

	/** 带时间戳写入调试文件，超过 2MB 自动轮转 */
	static void log(String msg) {
		String ts = new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS",
				java.util.Locale.US).format(new java.util.Date());
		String line = ts + "  " + msg;
		android.util.Log.d("EKTR", line);
		try {
			File dir = new File("/sdcard/Download/DSH-Go");
			dir.mkdirs();
			File f = new File(dir, "translate_debug.txt");
			if (f.exists() && f.length() > 2L * 1024 * 1024) {
				File old = new File(dir, "translate_debug_old.txt");
				old.delete();
				f.renameTo(old);
				debugWriter = null;
			}
			if (debugWriter == null) {
				debugWriter = new java.io.FileWriter(f, true);
			}
			debugWriter.write(line + "\n");
			debugWriter.flush();
		} catch (Throwable ignored) { }
	}

	private static TextRecognizer zh;
	private static boolean inited = false;

	private static synchronized void init(Context c) {
		if (inited) return;
		inited = true;
		T2sConverter.init(c);
		try {
			zh = TextRecognition.getClient(
					new com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions.Builder().build());
		} catch (Throwable t) {
			log("中文识别器创建失败: " + t);
		}
	}

	/** 逐张转换；返回译文文件列表（顺序与入参一致） */
	public static List<File> translateAll(Context c, List<File> src, File outDir, Progress cb) {
		log("===== 繁→简开始，共 " + src.size() + " 页 =====");
		init(c);
		statLines = 0;
		statTranslated = 0;
		outDir.mkdirs();
		List<File> out = new ArrayList<File>();
		int total = src.size();
		for (int i = 0; i < total; i++) {
			File f = src.get(i);
			File dst = new File(outDir, baseName(f.getName()) + ".png");
			try {
				if (dst.exists() && dst.length() >= 1024) {
					log("page " + f.getName() + " 使用缓存");
					out.add(dst);
					if (cb != null) cb.onPage(i, total, f.getName() + "（缓存）");
					continue;
				}
				{
					Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
					log("page " + f.getName() + " bmp="
							+ (bmp == null ? "null" : bmp.getWidth() + "x" + bmp.getHeight()));
					if (bmp == null) continue;
					Bitmap tr = translateImage(bmp, c);
					FileOutputStream fos = new FileOutputStream(dst);
					tr.compress(Bitmap.CompressFormat.PNG, 95, fos);
					fos.close();
					if (tr != bmp) tr.recycle();
					bmp.recycle();
				}
				out.add(dst);
			} catch (Throwable t) {
				log("page " + f.getName() + " 异常: " + t);
				out.add(f);   // 失败保留原图，不至于整章丢失
			}
			if (cb != null) cb.onPage(i, total, f.getName());
		}
		log("===== 繁→简结束：识别 " + statLines + " 行，转换 " + statTranslated + " 行 =====");
		return out;
	}

	private static String baseName(String n) {
		int i = n.lastIndexOf('.');
		return i > 0 ? n.substring(0, i) : n;
	}

	private static Bitmap translateImage(Bitmap src, Context ctx) throws Exception {
		int w = src.getWidth(), h = src.getHeight();
		float scale = 1f;
		Bitmap work = src;
		if (Math.max(w, h) < 1600) {
			scale = 1600f / Math.max(w, h);
			work = Bitmap.createScaledBitmap(src, (int) (w * scale), (int) (h * scale), true);
		}

		boolean fast = false;
		try { fast = UiTheme.fastMode(ctx); } catch (Throwable ignored) { }
		// 识别率拉满：高清 + 多候选（原图/Otsu 二值化；高性能模式再多试 2000px 尺度）取中文字数最多
		float[] targets = fast ? new float[]{4000f, 3000f, 2000f} : new float[]{3000f};
		float ocrScale = 1f;
		int candW = work.getWidth(), candH = work.getHeight();
		Bitmap chosen = null;
		List<Text.TextBlock> blocks = new ArrayList<Text.TextBlock>();
		int rot = 0, lines = 0, score = -1;
		for (float target : targets) {
			float sc = 1f;
			Bitmap base = work;
			int mw = Math.max(work.getWidth(), work.getHeight());
			if (mw > 0 && mw < target) {
				sc = target / mw;
				if (sc > 4f) sc = 4f;
				base = Bitmap.createScaledBitmap(work,
						(int) (work.getWidth() * sc), (int) (work.getHeight() * sc), true);
			}
			Bitmap bin = binarizeOtsu(base);
			for (int variant = 0; variant < 2; variant++) {
				Bitmap cand = variant == 0 ? base : bin;
				if (cand == null) continue;
				int cw = cand.getWidth(), ch = cand.getHeight();
				List<Text.TextBlock> b = recognize(zh, cand, 1);
				int cs = cjkScore(b);
				int cl = countLines(b);
				if (cs > score || (cs == score && lines == 0 && cl > 0)) {
					score = cs; blocks = b; lines = cl; rot = 0;
					ocrScale = sc; chosen = cand; candW = cw; candH = ch;
				}
				if (cl == 0) {
					for (int deg : new int[]{90, 270}) {
						Bitmap rb = rotate(cand, deg);
						List<Text.TextBlock> rb2 = recognize(zh, rb, 1);
						int rs = cjkScore(rb2);
						int rl = countLines(rb2);
						if (rs > score) {
							score = rs; blocks = rb2; lines = rl; rot = deg;
							ocrScale = sc; chosen = rb; candW = cw; candH = ch;
						}
					}
				}
			}
		}
		Bitmap ocrBmp = chosen == null ? work : chosen;
		log("识别：中文 " + (rot == 0 ? "横排（左→右）" : "竖排（上→下，" + rot + "°）") + " " + lines + " 行");

		Bitmap out = work.copy(Bitmap.Config.ARGB_8888, true);
		Canvas canvas = new Canvas(out);
		Paint bg2 = new Paint();
		Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
		tp.setColor(Color.WHITE);

		// 另一候选：PaddleOCR（DBNet 检测 + CTC 识别），与 ML Kit 结果按中文字数取更优
		List<PaddleOcr.Line> pl = null;
		int plScore = 0;
		try {
			if (PaddleOcr.init(ctx)) {
				pl = PaddleOcr.ocr(work);
				if (pl != null) for (PaddleOcr.Line l : pl) plScore += l.text == null ? 0 : countCjk(l.text);
			}
		} catch (Throwable t) {
			log("paddle err: " + t);
		}
		int mlScore = cjkScore(blocks);
		log("候选：MLKit=" + mlScore + " Paddle=" + plScore);

		if (pl != null && plScore >= mlScore) {
			for (PaddleOcr.Line l : pl) {
				if (l == null || l.text == null) continue;
				drawOne(out, canvas, bg2, tp, ctx, l.text.trim(), l.box);
			}
		} else {
			for (Text.TextBlock blk : blocks) {
				for (Text.Line line : blk.getLines()) {
					String raw = line.getText().trim();
					if (raw.isEmpty()) continue;
					if (!hasCjk(raw)) continue;
					Rect box = line.getBoundingBox();
					if (box == null) box = unionElements(line);
					if (box == null || box.width() < 6 || box.height() < 6) continue;
					if (rot != 0) box = unrotate(box, rot, candW, candH);
					if (ocrScale != 1f) {
						box = new Rect((int) (box.left / ocrScale), (int) (box.top / ocrScale),
								(int) (box.right / ocrScale), (int) (box.bottom / ocrScale));
					}
					drawOne(out, canvas, bg2, tp, ctx, raw, box);
				}
			}
		}
		if (chosen != null && chosen != work) {
			try { chosen.recycle(); } catch (Throwable ignored) { }
		}
		if (scale != 1f) {
			Bitmap back = Bitmap.createScaledBitmap(out, w, h, true);
			out.recycle();
			return back;
		}
		return out;
	}

	/**
	 * 用「墨迹」把覆盖框收紧到文字像素的外接框（与框外背景色差异明显的像素）。
	 * 用于修复艺术字/大行框导致覆盖一大片的问题；找不到墨迹则回退原框。
	 */
	private static Rect refineCover(Bitmap img, Rect box) {
		try {
			int l = Math.max(0, box.left - 2), t = Math.max(0, box.top - 2);
			int r = Math.min(img.getWidth() - 1, box.right + 2);
			int b = Math.min(img.getHeight() - 1, box.bottom + 2);
			if (r - l < 6 || b - t < 6) return box;
			int bg = sampleBackground(img, box);
			int br = (bg >> 16) & 0xFF, bgc = (bg >> 8) & 0xFF, bb = bg & 0xFF;
			int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
			int span = Math.min(r - l, b - t);
			int step = Math.max(1, span / 120);
			for (int y = t; y <= b; y += step) {
				for (int x = l; x <= r; x += step) {
					int c = img.getPixel(x, y);
					int cr = (c >> 16) & 0xFF, cg = (c >> 8) & 0xFF, cb = c & 0xFF;
					int d = Math.abs(cr - br) + Math.abs(cg - bgc) + Math.abs(cb - bb);
					if (d > 90) {
						if (x < minX) minX = x;
						if (x > maxX) maxX = x;
						if (y < minY) minY = y;
						if (y > maxY) maxY = y;
					}
				}
			}
			if (maxX < 0 || maxX - minX < 4 || maxY - minY < 4) return box;
			int m = Math.max(2, Math.min(maxX - minX, maxY - minY) / 12);
			return new Rect(Math.max(0, minX - m), Math.max(0, minY - m),
					Math.min(img.getWidth() - 1, maxX + m),
					Math.min(img.getHeight() - 1, maxY + m));
		} catch (Throwable t) {
			return box;
		}
	}

	/** 行内所有元素的外接框（精准覆盖用） */
	private static Rect unionElements(Text.Line line) {
		try {
			Rect r = null;
			for (Text.Element el : line.getElements()) {
				Rect b = el.getBoundingBox();
				if (b == null || b.width() <= 0 || b.height() <= 0) continue;
				if (r == null) r = new Rect(b);
				else r.union(b);
			}
			return r;
		} catch (Throwable t) {
			return null;
		}
	}

	private static boolean hasKana(String s) {
		for (int i = 0; i < s.length(); ) {
			int cp = s.codePointAt(i);
			if (cp >= 0x3040 && cp <= 0x30FF) return true;
			i += Character.charCount(cp);
		}
		return false;
	}

	private static boolean hasCjk(String s) {
		for (int i = 0; i < s.length(); ) {
			int cp = s.codePointAt(i);
			if ((cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)
					|| (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x20000 && cp <= 0x2A6DF)) return true;
			i += Character.charCount(cp);
		}
		return false;
	}

	/** Otsu 二值化（提高对比度，利于 OCR） */
	private static Bitmap binarizeOtsu(Bitmap src) {
		try {
			int w = src.getWidth(), h = src.getHeight();
			if (w <= 0 || h <= 0) return null;
			int n = w * h;
			int[] px = new int[n];
			src.getPixels(px, 0, w, 0, 0, w, h);
			int[] gray = new int[n];
			int[] hist = new int[256];
			long sum = 0;
			for (int i = 0; i < n; i++) {
				int c = px[i];
				int g = (((c >> 16) & 0xFF) * 299 + ((c >> 8) & 0xFF) * 587 + (c & 0xFF) * 114) / 1000;
				gray[i] = g;
				hist[g]++;
				sum += g * (long) hist[g] / Math.max(1, hist[g]);
			}
			// 重新计算 sum（避免上面写错）
			sum = 0;
			for (int g = 0; g < 256; g++) sum += (long) g * hist[g];
			long total = n;
			long wB = 0, sumB = 0;
			double bestVar = -1;
			int thr = 128;
			for (int t = 0; t < 256; t++) {
				wB += hist[t];
				if (wB == 0) continue;
				long wF = total - wB;
				if (wF == 0) break;
				sumB += (long) t * hist[t];
				double mB = (double) sumB / wB;
				double mF = (double) (sum - sumB) / wF;
				double var = (double) wB * wF * (mB - mF) * (mB - mF);
				if (var > bestVar) {
					bestVar = var;
					thr = t;
				}
			}
			int[] out = new int[n];
			for (int i = 0; i < n; i++) out[i] = gray[i] <= thr ? 0xFF000000 : 0xFFFFFFFF;
			Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
			b.setPixels(out, 0, w, 0, 0, w, h);
			return b;
		} catch (Throwable t) {
			return null;
		}
	}

	private static int countCjk(String s) {
		int n = 0;
		if (s == null) return 0;
		for (int i = 0; i < s.length(); ) {
			int cp = s.codePointAt(i);
			if ((cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)) n++;
			i += Character.charCount(cp);
		}
		return n;
	}

	/** 画一行：繁→简 + 墨迹收紧覆盖 + 自适应字号 */
	private static void drawOne(Bitmap out, Canvas canvas, Paint bg2, Paint tp, Context ctx, String raw, Rect box) {
		if (raw == null || raw.isEmpty()) return;
		if (!hasCjk(raw)) return;
		if (hasKana(raw)) return;                       // 日文假名结果不画
		if (box == null || box.width() < 6 || box.height() < 6) return;
		String simp = T2sConverter.convert(ctx, raw);
		if (simp == null) simp = raw;
		simp = simp.trim();
		if (simp.isEmpty()) return;
		if (simp.equals(raw.trim())) return;            // 没有可转换的繁体 → 不覆盖（避免无字处误识）
		Rect tight = refineCover(out, box);
		Rect cover = tight != null ? tight : box;
		if (cover.width() < 6 || cover.height() < 6) return;
		statLines++;
		log("  行: " + raw + " -> " + simp + " box=" + box + " cover=" + cover);
		int bgColor = sampleBackground(out, box);
		bg2.setColor(bgColor);
		canvas.drawRect(cover, bg2);
		tp.setColor(luminance(bgColor) > 140 ? Color.BLACK : Color.WHITE);
		boolean vertical = cover.height() > cover.width() * 1.25f;
		if (vertical) {
			drawVerticalFit(canvas, simp, cover, tp);
		} else {
			drawWrappedFit(canvas, simp, cover, tp);
		}
		statTranslated++;
	}

	/** 识别结果里中文字符数（用于从多候选中选最优） */
	private static int cjkScore(List<Text.TextBlock> blocks) {
		int n = 0;
		for (Text.TextBlock b : blocks) {
			for (Text.Line l : b.getLines()) {
				String t = l.getText();
				for (int i = 0; i < t.length(); ) {
					int cp = t.codePointAt(i);
					if ((cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)) n++;
					i += Character.charCount(cp);
				}
			}
		}
		return n;
	}

	private static int countLines(List<Text.TextBlock> blocks) {
		int n = 0;
		for (Text.TextBlock b : blocks) n += b.getLines().size();
		return n;
	}

	private static Bitmap rotate(Bitmap src, int deg) {
		try {
			android.graphics.Matrix m = new android.graphics.Matrix();
			m.postRotate(deg);
			return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
		} catch (Throwable t) {
			return src;
		}
	}

	/** 旋转图坐标 → 原图坐标 */
	private static Rect unrotate(Rect r, int deg, int w, int h) {
		if (deg == 90) {
			return new Rect(r.top, h - 1 - r.right, r.bottom, h - 1 - r.left);
		}
		if (deg == 270) {
			return new Rect(w - 1 - r.bottom, r.left, w - 1 - r.top, r.right);
		}
		return r;
	}

	/** 采样文字框周围像素，取中位色作为背景色 */
	private static int sampleBackground(Bitmap img, Rect box) {
		try {
			int[] rs = new int[64], gs = new int[64], bs = new int[64];
			int n = 0;
			boolean vertical = box.height() > box.width() * 1.4f;
			int top = Math.max(0, box.top - 4);
			int bottom = Math.min(img.getHeight() - 1, box.bottom + 4);
			int left = Math.max(0, box.left - 4);
			int right = Math.min(img.getWidth() - 1, box.right + 4);
			int stepX = Math.max(1, (right - left) / 16);
			int stepY = Math.max(1, (bottom - top) / 8);
			if (vertical) {
				int ln = Math.max(0, box.left - 3);
				int rn = Math.min(img.getWidth() - 1, box.right + 3);
				for (int y = Math.max(0, box.top); y <= bottom && n < 64; y += stepY) {
					rs[n] = (img.getPixel(ln, y) >> 16) & 0xFF;
					gs[n] = (img.getPixel(ln, y) >> 8) & 0xFF;
					bs[n] = img.getPixel(ln, y) & 0xFF;
					n++;
					if (n < 64) {
						rs[n] = (img.getPixel(rn, y) >> 16) & 0xFF;
						gs[n] = (img.getPixel(rn, y) >> 8) & 0xFF;
						bs[n] = img.getPixel(rn, y) & 0xFF;
						n++;
					}
				}
				if (n > 1) {
					java.util.Arrays.sort(rs, 0, n);
					java.util.Arrays.sort(gs, 0, n);
					java.util.Arrays.sort(bs, 0, n);
					int m = n / 2;
					return 0xFF000000 | (rs[m] << 16) | (gs[m] << 8) | bs[m];
				}
			}
			for (int x = left; x <= right && n < 64; x += stepX) {
				rs[n] = (img.getPixel(x, top) >> 16) & 0xFF;
				gs[n] = (img.getPixel(x, top) >> 8) & 0xFF;
				bs[n] = img.getPixel(x, top) & 0xFF;
				n++;
				if (n < 64) {
					rs[n] = (img.getPixel(x, bottom) >> 16) & 0xFF;
					gs[n] = (img.getPixel(x, bottom) >> 8) & 0xFF;
					bs[n] = img.getPixel(x, bottom) & 0xFF;
					n++;
				}
			}
			for (int y = top; y <= bottom && n < 64; y += stepY) {
				rs[n] = (img.getPixel(left, y) >> 16) & 0xFF;
				gs[n] = (img.getPixel(left, y) >> 8) & 0xFF;
				bs[n] = img.getPixel(left, y) & 0xFF;
				n++;
			}
			if (n == 0) return 0xF2000000;
			java.util.Arrays.sort(rs, 0, n);
			java.util.Arrays.sort(gs, 0, n);
			java.util.Arrays.sort(bs, 0, n);
			int m = n / 2;
			return 0xFF000000 | (rs[m] << 16) | (gs[m] << 8) | bs[m];
		} catch (Throwable t) {
			return 0xF2000000;
		}
	}

	private static int luminance(int color) {
		int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
		return (r * 299 + g * 587 + b * 114) / 1000;
	}

	/** 竖排：逐字向下，自动在覆盖框内收缩字号 */
	private static void drawVerticalFit(Canvas c, String text, Rect box, Paint p) {
		int n = text.length();
		if (n <= 0) return;
		float byW = box.width() * 0.95f;
		float byH = box.height() / n * 0.98f;
		float size = Math.min(Math.min(byW, byH), 96f);
		p.setTextSize(Math.max(8f, size));
		float x = box.left + (box.width() - p.measureText("字")) / 2f;
		float y = box.top + p.getTextSize();
		for (int i = 0; i < n; i++) {
			char ch = text.charAt(i);
			if (ch == ' ') continue;
			if (y > box.bottom + 1) break;
			c.drawText(String.valueOf(ch), x, y, p);
			y += p.getTextSize() * 1.02f;
		}
	}

	/** 横排：按宽度换行，自动收缩字号使其在覆盖框内 */
	private static void drawWrappedFit(Canvas c, String text, Rect box, Paint p) {
		float size = Math.min(box.height() * 0.92f, 96f);
		size = Math.max(8f, size);
		for (int guard = 0; guard < 48; guard++) {
			p.setTextSize(size);
			if (wrappedHeight(text, box.width() - 4, p) <= box.height() || size <= 8f) break;
			size -= 1f;
		}
		p.setTextSize(size);
		float x = box.left + 2;
		float y = box.top + p.getTextSize();
		StringBuilder line = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			line.append(text.charAt(i));
			boolean last = i == text.length() - 1;
			if (p.measureText(line.toString()) > box.width() - 4 || last) {
				c.drawText(line.toString(), x, y, p);
				line.setLength(0);
				y += p.getTextSize() * 1.12f;
				if (y > box.bottom + p.getTextSize()) break;
			}
		}
	}

	private static float wrappedHeight(String text, float maxWidth, Paint p) {
		int lines = 1;
		StringBuilder line = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			line.append(text.charAt(i));
			if (p.measureText(line.toString()) > maxWidth) {
				lines++;
				line.setLength(0);
				line.append(text.charAt(i));
			}
		}
		return lines * p.getTextSize() * 1.12f;
	}

	private static List<Text.TextBlock> recognize(TextRecognizer r, Bitmap bmp, int retries) throws Exception {
		if (r == null) { log("recognizer == null"); return new ArrayList<Text.TextBlock>(); }
		for (int attempt = 0; attempt < Math.max(1, retries); attempt++) {
			final CountDownLatch latch = new CountDownLatch(1);
			final List<Text.TextBlock> out = new ArrayList<Text.TextBlock>();
			final Throwable[] err = new Throwable[1];
			long t0 = System.currentTimeMillis();
			try {
				r.process(InputImage.fromBitmap(bmp, 0))
						.addOnSuccessListener(t -> { out.addAll(t.getTextBlocks()); latch.countDown(); })
						.addOnFailureListener(e -> { err[0] = e; latch.countDown(); });
			} catch (Throwable t) {
				err[0] = t;
				latch.countDown();
			}
			boolean done = latch.await(60, TimeUnit.SECONDS);
			String msg = err[0] == null ? "" : String.valueOf(err[0]);
			if (msg.contains("Waiting for the text optional module")) {
				log("OCR 模块下载中（第 " + (attempt + 1) + " 次），等待 5 秒");
				Thread.sleep(5000);
				continue;
			}
			log("ocr done=" + done + " blocks=" + out.size()
					+ " ms=" + (System.currentTimeMillis() - t0) + " err=" + err[0]);
			return out;
		}
		log("OCR 模块下载超时");
		return new ArrayList<Text.TextBlock>();
	}
}
