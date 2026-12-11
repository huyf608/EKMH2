package com.ekmhckq.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * M2M-100 翻译模型：检查 Download/DSH-Go/m2m 是否存在，缺哪个下哪个。
 * 目标目录和下载地址都可以按需替换。
 */
public class M2mModels {

	public static final String DIR = "/sdcard/Download/DSH-Go/m2m";
	public static final String BASE =
			"https://hf-mirror.com/Xenova/m2m100_418M/resolve/main/";

	/** {本地文件名, 远程相对路径} */
	public static final String[][] FILES = {
			{"encoder_model_quantized.onnx", "onnx/encoder_model_quantized.onnx"},
			{"decoder_model_merged_quantized.onnx", "onnx/decoder_model_merged_quantized.onnx"},
			{"sentencepiece.bpe.model", "sentencepiece.bpe.model"},
			{"tokenizer.json", "tokenizer.json"},
	};

	public interface Callback {
		void onProgress(long done, long total, String name);
		void onDone(File dir);
		void onError(String msg);
	}

	/** 检查并补齐模型，返回模型目录 */
	public static void ensure(final Context c, final Callback cb) {
		final Handler ui = new Handler(Looper.getMainLooper());
		new Thread(new Runnable() {
			@Override
			public void run() {
				File dir = new File(DIR);
				dir.mkdirs();
				for (String[] pair : FILES) {
					File out = new File(dir, pair[0]);
					if (out.exists() && out.length() > 1024) {
						TranslateHelper.log("模型已存在: " + pair[0]);
						continue;
					}
					File tmp = new File(dir, pair[0] + ".part");
					HttpURLConnection conn = null;
					try {
						conn = (HttpURLConnection) new URL(BASE + pair[1]).openConnection();
						conn.setConnectTimeout(20000);
						conn.setReadTimeout(60000);
						conn.setInstanceFollowRedirects(true);
						conn.connect();
						long total = conn.getContentLengthLong();
						InputStream in = conn.getInputStream();
						FileOutputStream fos = new FileOutputStream(tmp);
						byte[] buf = new byte[1 << 16];
						long done = 0, last = 0;
						int n;
						while ((n = in.read(buf)) > 0) {
							fos.write(buf, 0, n);
							done += n;
							if (done - last > 1024 * 1024) {
								last = done;
								final long d = done, t = total;
								final String nm = pair[0];
								ui.post(new Runnable() {
									@Override public void run() { cb.onProgress(d, t, nm); }
								});
							}
						}
						fos.close();
						in.close();
						if (!tmp.renameTo(out)) {
							tmp.delete();
							throw new Exception("rename failed");
						}
						TranslateHelper.log("下载完成: " + pair[0]);
					} catch (Throwable t) {
						try { tmp.delete(); } catch (Throwable ignored) { }
						final String m = "下载失败 " + pair[0] + ": " + t;
						TranslateHelper.log(m);
						ui.post(new Runnable() {
							@Override public void run() { cb.onError(m); }
						});
						return;
					} finally {
						if (conn != null) conn.disconnect();
					}
				}
				final File f = dir;
				ui.post(new Runnable() {
					@Override public void run() { cb.onDone(f); }
				});
			}
		}).start();
	}

	/** 模型目录（不检查存在性，供初始化用） */
	public static File dir() {
		return new File(DIR);
	}

	public static File file(String name) {
		return new File(DIR, name);
	}
}
