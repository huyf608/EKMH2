package com.ekmhckq.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 内置离线翻译：把漫画图片里的英/日文字识别出来，翻译成中文画回原位。
 * 输出到 outDir，文件名与原图一致（PNG）。
 */
public class TranslateHelper {

	public interface Progress {
		void onPage(int index, int total, String name);
	}

	/** 上一次翻译的统计：识别行数 / 成功译出行数 */
	public static volatile int statLines = 0;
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
	public static volatile int statTranslated = 0;

	private static TextRecognizer latin;
	private static TextRecognizer ja;
	private static Translator enZh;
	private static Translator jaZh;

	private static synchronized void init(Context c) {
		if (latin != null) return;
		preloadModels(c);
		// 尝试 M2M（模型在 Download/DSH-Go/m2m）
		if (!M2mTranslator.isReady()) {
			M2mTranslator.init(c);
		}
		latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
		ja = buildJa();
		enZh = Translation.getClient(new TranslatorOptions.Builder()
				.setSourceLanguage(TranslateLanguage.ENGLISH)
				.setTargetLanguage(TranslateLanguage.CHINESE).build());
		jaZh = Translation.getClient(new TranslatorOptions.Builder()
				.setSourceLanguage(TranslateLanguage.JAPANESE)
				.setTargetLanguage(TranslateLanguage.CHINESE).build());
		// 必须等模型就绪，否则 translate 直接失败
		awaitModel(enZh);
		awaitModel(jaZh);
	}

	/** 首次启动把 assets 里内置的翻译模型复制到 ML Kit 模型目录 */
	private static void preloadModels(Context c) {
		try {
			File target = new File(c.getNoBackupFilesDir(), "com.google.mlkit.translate.models");
			if (target.exists()) {
				String[] has = target.list();
				if (has != null && has.length > 0) return;
			}
			target.mkdirs();
			copyAssetDir(c, "mlmodels", target);
		} catch (Throwable ignored) { }
	}

	private static void copyAssetDir(Context c, String path, File dest) throws Exception {
		String[] children = c.getAssets().list(path);
		if (children == null || children.length == 0) {
			dest.getParentFile().mkdirs();
			java.io.InputStream in = c.getAssets().open(path);
			java.io.FileOutputStream out = new java.io.FileOutputStream(dest);
			byte[] buf = new byte[1 << 16];
			int n;
			while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
			out.close();
			in.close();
			return;
		}
		dest.mkdirs();
		for (String ch : children) copyAssetDir(c, path + "/" + ch, new File(dest, ch));
	}

	private static void awaitModel(Translator tr) {
		if (tr == null) return;
		final CountDownLatch latch = new CountDownLatch(1);
		tr.downloadModelIfNeeded()
				.addOnSuccessListener(v -> latch.countDown())
				.addOnFailureListener(e -> latch.countDown());
		try {
			latch.await(8, TimeUnit.SECONDS);
		} catch (Throwable ignored) { }
	}

	/** 固定系统提示词：把模型设定成翻译引擎 */
	private static final String SYS_PROMPT =
			"你是一个翻译引擎。把用户发来的文本翻译成简体中文，只输出译文，不要解释、不要加引号。";
	private static final String USER_PREFIX =
			"<|im_start|>system\n" + SYS_PROMPT + "<|im_end|>\n<|im_start|>user\n";
	private static final String USER_SUFFIX =
			"<|im_end|>\n<|im_start|>assistant\n";

	/** 是否已用 GGUF（Hy-MT）引擎 */
	public static volatile boolean llamaReady = false;
	private static volatile boolean llamaTried = false;   // 失败过就不再重试，避免每页卡一次

	/** 加载 Hy-MT 模型（阻塞，放到后台线程调用） */
	public static boolean loadLlama(File gguf) {
		return loadLlama(gguf, null);
	}

	public static boolean loadLlama(File gguf, Context ctx) {
		if (llamaReady) return true;
		if (llamaTried) return false;
		llamaTried = true;
		try {
			int threads = 4;
			if (ctx != null) {
				threads = UiTheme.fastMode(ctx) ? UiTheme.maxThreads() : 4;
			}
			log("llama 线程数=" + threads + " 后端=" + LlamaBridge.loadedCpu);
			boolean ok = LlamaBridge.loadModel(gguf.getAbsolutePath(), 2048, threads,
					ctx == null ? null : BackendLibs.ensureOne(ctx));
			llamaReady = ok;
			if (ok) {
				// 预热：先让模型按系统提示词进入翻译状态
				try {
					LlamaBridge.generate(USER_PREFIX + "Hello" + USER_SUFFIX, 16);
				} catch (Throwable ignored) { }
			}
			log("llama load=" + ok + " path=" + gguf);
			return ok;
		} catch (Throwable t) {
			log("llama load ERROR: " + t);
			return false;
		}
	}

	private static TextRecognizer buildJa() {
		try {
			return TextRecognition.getClient(
					new com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions.Builder().build());
		} catch (Throwable t) {
			android.util.Log.e("EKTR", "日文识别器创建失败: " + t);
			return null;
		}
	}

	/** 逐张翻译；返回译文文件列表（顺序与入参一致） */
	public static List<File> translateAll(Context c, List<File> src, File outDir, Progress cb) {
		log("===== 翻译开始，共 " + src.size() + " 页 =====");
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
				out.add(f);   // 失败保留原图，不至于整章丢失
			}
			if (cb != null) cb.onPage(i, total, f.getName());
		}
		log("===== 翻译结束：识别 " + statLines + " 行，译出 " + statTranslated + " 行 =====");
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

		// 先让 ML Kit（拉丁/英文）快速试一次；认出英文就用它
		List<Text.TextBlock> blocks = recognize(latin, work, 1);
		int mlLines = countLines(blocks);
		boolean isEnglish = mlLines >= 2 && latinRatio(blocks) > 0.6f;
		if (isEnglish) {
			log("识别：ML Kit（英文）" + mlLines + " 行");
			// 直接走下面的 ML Kit 绘制，不再做日文识别（否则每页要等 2 分钟）
		} else {
			// 不是英文页 → 用 PaddleOCR（日文/竖排）
			List<PaddleOcr.Line> pl = PaddleOcr.init(ctx) ? PaddleOcr.ocr(work) : null;
			int plLines = pl == null ? 0 : pl.size();
			log("识别：paddle=" + plLines + " mlkit=" + mlLines);
			if (plLines > 0) {
				return drawPaddleLines(work, pl, w, h, scale);
			}
			// Paddle 认不出、又不是英文页 → 保留原图，避免用拉丁识别器乱盖
			log("Paddle 未识别到文字，跳过本页");
			if (scale != 1f) {
				Bitmap back = Bitmap.createScaledBitmap(work, w, h, true);
				work.recycle();
				return back;
			}
			return work;
		}
		int rot = 0;
		if (!isEnglish && ja != null) {
			List<Text.TextBlock> jaBlocks = recognize(ja, work);
			if (countLines(jaBlocks) > countLines(blocks)) blocks = jaBlocks;
		}
		// 竖排日文：横着认不出来，转 90°/270° 再试，取行数最多的
		if (!isEnglish && ja != null && countLines(blocks) < 3) {
			for (int deg : new int[]{90, 270}) {
				Bitmap rb = rotate(work, deg);
				List<Text.TextBlock> b2 = recognize(ja, rb);
				if (countLines(b2) > countLines(blocks)) {
					blocks = b2;
					rot = deg;
				}
			}
		}

		Bitmap out = work.copy(Bitmap.Config.ARGB_8888, true);
		Canvas canvas = new Canvas(out);
		Paint bg = new Paint();
		bg.setColor(0xF2000000);
		Paint bg2 = new Paint();
		Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
		tp.setColor(Color.WHITE);

		for (Text.TextBlock blk : blocks) {
			for (Text.Line line : blk.getLines()) {
				String raw = line.getText().trim();
				if (raw.isEmpty()) continue;
				int lang = detectLang(raw);
				if (lang == 0) continue;
				Rect box = line.getBoundingBox();
				if (box == null) continue;
				if (rot != 0) box = unrotate(box, rot, out.getWidth(), out.getHeight());
				if (box.height() < 6 || box.width() < 10) continue;

				statLines++;
				long t0 = System.currentTimeMillis();
				String zh = translate(lang == 2 ? jaZh : enZh, raw, lang == 2);
				log("  MLKit行(" + (lang == 2 ? "ja" : "en") + ") "
						+ (System.currentTimeMillis() - t0) + "ms: " + raw + " -> " + zh);
				if (zh == null || zh.trim().isEmpty()) continue;
				statTranslated++;

				// 行框往往比实际文字窄，向外扩一点，避免残留英文
				int padL = Math.max(4, box.height() / 6);
				int padR = Math.max(30, box.height());
				int padV = Math.max(2, box.height() / 8);
				Rect cover = new Rect(
						Math.max(0, box.left - padL),
						Math.max(0, box.top - padV),
						Math.min(out.getWidth(), box.right + padR),
						Math.min(out.getHeight(), box.bottom + padV));

				// 取文字附近背景色做覆盖色，文字按对比度自动选黑或白
				int bgColor = sampleBackground(out, box);
				bg2.setColor(bgColor);
				canvas.drawRect(cover, bg2);
				tp.setColor(luminance(bgColor) > 140 ? Color.BLACK : Color.WHITE);
				tp.setTextSize(Math.max(16f, box.height() * 0.66f));
				drawWrapped(canvas, zh, cover, tp);
			}
		}
		if (scale != 1f) {
			Bitmap back = Bitmap.createScaledBitmap(out, w, h, true);
			out.recycle();
			return back;
		}
		return out;
	}

	/** ML Kit 结果里拉丁字母的占比，用来判断是不是英文页 */
	private static float latinRatio(List<Text.TextBlock> blocks) {
		int latin = 0, total = 0;
		for (Text.TextBlock b : blocks) {
			for (Text.Line l : b.getLines()) {
				String t = l.getText();
				for (int i = 0; i < t.length(); i++) {
					char ch = t.charAt(i);
					if (ch == ' ') continue;
					total++;
					if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) latin++;
				}
			}
		}
		return total == 0 ? 0f : (float) latin / total;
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

	/** 采样文字框上下一圈的像素，取中位色作为背景色 */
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
				// 竖排：采左右两侧，避免采到同一列的文字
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

	/** 用 PaddleOCR 的行结果翻译并绘制 */
	private static Bitmap drawPaddleLines(Bitmap work, List<PaddleOcr.Line> lines,
			int origW, int origH, float scale) {
		Bitmap out = work.copy(Bitmap.Config.ARGB_8888, true);
		Canvas canvas = new Canvas(out);
		Paint bg = new Paint();
		Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
		tp.setColor(Color.BLACK);

		for (PaddleOcr.Line line : lines) {
			String raw = line.text.trim();
			if (raw.isEmpty()) continue;
			int lang = detectLang(raw);
			if (lang == 0) lang = 2;          // Paddle 是日文字典，默认按日文
			Rect box = line.box;
			if (box.height() < 6 || box.width() < 10) continue;
			// 过滤异常大的框（检测把整页当一个字时会这样）
			if (box.width() > out.getWidth() * 0.6f || box.height() > out.getHeight() * 0.6f) {
				log("paddle 跳过超大框 " + raw);
				continue;
			}

			statLines++;
			long t0 = System.currentTimeMillis();
			String zh = translate(lang == 2 ? jaZh : enZh, raw, lang == 2);
			log("  翻译 " + (lang == 2 ? "ja" : "en") + " 耗时 "
					+ (System.currentTimeMillis() - t0) + "ms: " + raw + " -> " + zh);
			log("paddle(" + (lang == 2 ? "ja" : "en") + "): " + raw + " -> " + zh);
			if (zh == null || zh.trim().isEmpty()) continue;
			statTranslated++;

			// padding 按框「宽」算：竖排框很高，用高度算会把框撑爆
			int padL = Math.max(2, box.width() / 8);
			int padR = Math.max(4, box.width() / 5);
			int padV = Math.max(2, box.height() / 25);
			Rect cover = new Rect(
					Math.max(0, box.left - padL), Math.max(0, box.top - padV),
					Math.min(out.getWidth(), box.right + padR),
					Math.min(out.getHeight(), box.bottom + padV));
			int bgColor = sampleBackground(out, box);
			bg.setColor(bgColor);
			canvas.drawRect(cover, bg);
			log("  绘制 框=" + box + " 覆盖=" + cover
					+ " 底色=#" + Integer.toHexString(bgColor)
					+ " 字号=" + String.format("%.1f", tp.getTextSize()));
			tp.setColor(luminance(bgColor) > 140 ? Color.BLACK : Color.WHITE);
			boolean vertical = cover.height() > cover.width() * 1.4f;
			if (vertical) {
				// 竖排列：字号接近原字高（框宽就是字高），逐字向下
				float size = Math.min(Math.min(box.width() * 0.95f,
						cover.height() / Math.max(1, zh.trim().length()) * 0.98f), 96f);
				tp.setTextSize(Math.max(10f, size));
				drawVertical(canvas, zh.trim(), cover, tp);
			} else {
				// 横排：字号取框高的 95%（尽量贴近原字高）
				float size = Math.min(box.height() * 0.95f, 96f);
				tp.setTextSize(Math.max(12f, size));
				drawWrapped(canvas, zh.trim(), cover, tp);
			}
		}

		if (scale != 1f) {
			Bitmap back = Bitmap.createScaledBitmap(out, origW, origH, true);
			out.recycle();
			return back;
		}
		return out;
	}

	/** 竖排绘制：逐字向下 */
	private static void drawVertical(Canvas c, String text, Rect box, Paint p) {
		float x = box.left + (box.width() - p.measureText("字")) / 2f;
		float y = box.top + p.getTextSize();
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			if (ch == ' ') continue;
			if (y > box.bottom + p.getTextSize()) break;
			c.drawText(String.valueOf(ch), x, y, p);
			y += p.getTextSize() * 1.02f;
		}
	}

	private static void drawWrapped(Canvas c, String text, Rect box, Paint p) {
		int maxWidth = box.width();
		StringBuilder line = new StringBuilder();
		float x = box.left + 4;
		float y = box.top + p.getTextSize();
		for (int i = 0; i < text.length(); i++) {
			line.append(text.charAt(i));
			boolean last = i == text.length() - 1;
			if (p.measureText(line.toString()) > maxWidth || last) {
				c.drawText(line.toString(), x, y, p);
				line.setLength(0);
				y += p.getTextSize() * 1.12f;
				if (y > box.bottom + p.getTextSize()) break;
			}
		}
	}

	private static String translate(Translator tr, String text) {
		return translate(tr, text, tr == jaZh);
	}

	private static String translate(Translator tr, String text, boolean japanese) {
		// 优先 M2M-100（本地 ONNX，质量好）
		if (M2mTranslator.isReady()) {
			String r = M2mTranslator.translate(text, japanese);
			if (r != null && !r.trim().isEmpty()) return r.trim();
			log("M2M 返回空，回退 ML Kit: " + text);
		}
		if (llamaReady) {
			try {
				String prompt = USER_PREFIX + text + USER_SUFFIX;
				String r = LlamaBridge.generate(prompt, 160);
				log("hy(" + llamaReady + "): " + text + " -> " + r);
				if (r != null && !r.trim().isEmpty()) return r.trim();
			} catch (Throwable t) {
				log("hy ERROR: " + t);
			}
		}
		if (tr == null) return null;
		final CountDownLatch latch = new CountDownLatch(1);
		final String[] holder = new String[1];
		tr.translate(text)
				.addOnSuccessListener(s -> { holder[0] = s; latch.countDown(); })
				.addOnFailureListener(e -> latch.countDown());
		try {
			latch.await(3, TimeUnit.SECONDS);
		} catch (Throwable ignored) { }
		return holder[0];
	}

	private static List<Text.TextBlock> recognize(TextRecognizer r, Bitmap bmp) throws Exception {
		return recognize(r, bmp, 24);
	}

	private static List<Text.TextBlock> recognize(TextRecognizer r, Bitmap bmp, int retries) throws Exception {
		if (r == null) { log("recognizer == null"); return new ArrayList<Text.TextBlock>(); }

		// 日文 OCR 模块是运行时下载的，下载期间会抛 "Waiting for the text optional module"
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
			if (err[0] != null) log("ocr FAILED: " + err[0]);
			return out;
		}
		log("OCR 模块下载超时");
		return new ArrayList<Text.TextBlock>();
	}

	private static int detectLang(String s) {
		int latinN = 0, kana = 0, cjk = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) latinN++;
			else if (c >= 0x3040 && c <= 0x30FF) kana++;
			else if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
		}
		if (kana >= 1) return 2;
		if (latinN >= 3 && cjk == 0) return 1;
		return 0;
	}
}
