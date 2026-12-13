package com.ekmhckq.app;

import android.content.Context;

import com.sentencepiece.Model;
import com.sentencepiece.Scoring;
import com.sentencepiece.SentencePieceAlgorithm;

import java.io.File;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/** M2M-100 翻译（ONNX）：sentencepiece 分词 + encoder + decoder 贪心解码 */
public class M2mTranslator {

	private static int EOS = 2;
	private static int LANG_EN = 128022;
	private static int LANG_JA = 128046;
	private static int LANG_ZH = 128102;

	private static OrtEnvironment env;
	private static OrtSession encoder, decoder;
	private static Model spm;
	private static SentencePieceAlgorithm algo;
	// M2M100 的 id 映射来自 vocab.json（不是 spm 内置词表）
	private static java.util.Map<String, Integer> tok2id;
	private static java.util.Map<Integer, String> id2tok;
	private static boolean ready = false;
	private static String lastError = "";

	/** 从 assets/vocab.json 加载 M2M100 的 token→id 映射 */
	private static void loadVocab(Context c) {
		try {
			java.io.InputStream in = c.getAssets().open("vocab.json");
			java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
			byte[] buf = new byte[1 << 16];
			int n;
			while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
			in.close();
			org.json.JSONObject o = new org.json.JSONObject(bos.toString("UTF-8"));
			tok2id = new java.util.HashMap<String, Integer>(o.length() * 2);
			id2tok = new java.util.HashMap<Integer, String>(o.length() * 2);
			java.util.Iterator<String> it = o.keys();
			while (it.hasNext()) {
				String k = it.next();
				int v = o.getInt(k);
				tok2id.put(k, v);
				id2tok.put(v, k);
			}
			TranslateHelper.log("vocab.json 加载 " + tok2id.size() + " 项");
		} catch (Throwable t) {
			TranslateHelper.log("vocab.json 加载失败: " + t);
		}
	}

	/** spm id -> 词表 id（vocab.json） */
	private static List<Integer> toVocabIds(List<Integer> spmIds) {
		List<Integer> out = new java.util.ArrayList<Integer>();
		for (int sid : spmIds) {
			String piece = spm.tokenById(sid);
			Integer vid = tok2id == null ? null : tok2id.get(piece);
			if (vid != null) out.add(vid);
		}
		return out;
	}

	/** 词表 id（vocab.json）-> spm id，用于解码 */
	private static List<Integer> toSpmIds(List<Integer> vocabIds) {
		List<Integer> out = new java.util.ArrayList<Integer>();
		for (int vid : vocabIds) {
			String piece = id2tok == null ? null : id2tok.get(vid);
			if (piece != null) {
				int sid = spm.getIdForToken(piece);
				if (sid >= 0) out.add(sid);
			}
		}
		return out;
	}

	/** 从 meta.json 读语言 token（自己导出的模型带这个文件） */
	private static void loadMeta(File dir) {
		File f = new File(dir, "meta.json");
		if (!f.exists()) return;
		try {
			StringBuilder sb = new StringBuilder();
			java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f));
			String line;
			while ((line = br.readLine()) != null) sb.append(line);
			br.close();
			org.json.JSONObject o = new org.json.JSONObject(sb.toString());
			EOS = o.optInt("eos", EOS);
			org.json.JSONObject lang = o.optJSONObject("lang_tokens");
			if (lang != null) {
				LANG_EN = lang.optInt("en", LANG_EN);
				LANG_JA = lang.optInt("ja", LANG_JA);
				LANG_ZH = lang.optInt("zh", LANG_ZH);
			}
			TranslateHelper.log("M2M meta: en=" + LANG_EN + " ja=" + LANG_JA + " zh=" + LANG_ZH + " eos=" + EOS);
		} catch (Throwable t) {
			TranslateHelper.log("M2M meta 读取失败: " + t);
		}
	}

	public static boolean isReady() { return ready; }
	public static String lastError() { return lastError; }

	public static synchronized boolean init(Context c) {
		if (ready) return true;
		try {
			File dir = M2mModels.dir();
			if (dir == null) { lastError = "模型目录不存在"; return false; }
			File enc = new File(dir, "encoder_model_fp16.onnx");
			File dec = new File(dir, "decoder_model_fp16.onnx");
			File sp = new File(dir, "sentencepiece.bpe.model");
			if (!sp.exists()) {
				// 内置分词模型：从 assets 解压到模型目录
				try {
					java.io.InputStream in = c.getAssets().open("sentencepiece.bpe.model");
					java.io.FileOutputStream out = new java.io.FileOutputStream(sp);
					byte[] buf = new byte[1 << 16];
					int n;
					while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
					out.close();
					in.close();
					TranslateHelper.log("spm 已从 assets 解压");
				} catch (Throwable t) {
					TranslateHelper.log("spm 解压失败: " + t);
				}
			}
			if (!enc.exists() || !dec.exists() || !sp.exists()) {
				lastError = "模型文件缺失";
				TranslateHelper.log("M2M 初始化失败: " + lastError);
				return false;
			}
			env = OrtEnvironment.getEnvironment();
			OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
			opts.setIntraOpNumThreads(UiTheme.fastMode(c) ? UiTheme.maxThreads() : 4);
			encoder = env.createSession(enc.getAbsolutePath(), opts);
			decoder = env.createSession(dec.getAbsolutePath(), opts);
			spm = Model.parseFrom(Paths.get(sp.getAbsolutePath()));
			algo = new SentencePieceAlgorithm(true, Scoring.HIGHEST_SCORE);
			loadMeta(dir);
			loadVocab(c);
			ready = true;
			TranslateHelper.log("M2M 初始化成功");
			return true;
		} catch (Throwable t) {
			lastError = String.valueOf(t);
			TranslateHelper.log("M2M 初始化异常: " + t);
			return false;
		}
	}

	public static String translate(String text, boolean japanese) {
		if (!ready) return null;
		try {
			int lang = japanese ? LANG_JA : LANG_EN;
			List<Integer> ids = new ArrayList<Integer>();
			ids.add(lang);
			ids.addAll(toVocabIds(spm.encodeNormalized(text, algo)));
			ids.add(EOS);

			int n = ids.size();
			long[] shape = {1, n};
			long[] maskArr = new long[n];
			java.util.Arrays.fill(maskArr, 1L);

			long[] idArr = new long[n];
			for (int i = 0; i < n; i++) idArr[i] = ids.get(i);

			OnnxTensor in = OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(idArr), shape);
			OnnxTensor mask = OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(maskArr), shape);
			java.util.Map<String, OnnxTensor> feed = new java.util.HashMap<String, OnnxTensor>();
			feed.put("input_ids", in);
			feed.put("attention_mask", mask);
			OrtSession.Result er = encoder.run(feed);
			float[][][] hidden = (float[][][]) er.get(0).getValue();
			in.close(); mask.close();

			float[] hflat = flatten(hidden);
			long[] hshape = {1, n, 1024};

			List<Integer> out = new ArrayList<Integer>();
			out.add(LANG_ZH);
			for (int step = 0; step < 64; step++) {
				long[] decIds = new long[out.size()];
				for (int i = 0; i < decIds.length; i++) decIds[i] = out.get(i);
				long[] ds = {1, out.size()};
				OnnxTensor decIn = OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(decIds), ds);
				OnnxTensor encMask = OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(maskArr), shape);
				OnnxTensor encH = OnnxTensor.createTensor(env, java.nio.FloatBuffer.wrap(hflat), hshape);
				java.util.Map<String, OnnxTensor> df = new java.util.HashMap<String, OnnxTensor>();
				df.put("input_ids", decIn);
				df.put("encoder_attention_mask", encMask);
				df.put("encoder_hidden_states", encH);
				OrtSession.Result dr = decoder.run(df);
				float[][][] logits = (float[][][]) dr.get(0).getValue();
				int T = logits[0].length, V = logits[0][T - 1].length;
				int best = 0;
				float bv = logits[0][T - 1][0];
				for (int k = 1; k < V; k++) {
					if (logits[0][T - 1][k] > bv) { bv = logits[0][T - 1][k]; best = k; }
				}
				decIn.close(); encMask.close(); encH.close(); dr.close();
				if (best == EOS) break;
				out.add(best);
			}
			er.close();
			return spm.decodeSmart(toSpmIds(out.subList(1, out.size())));
		} catch (Throwable t) {
			TranslateHelper.log("M2M 翻译异常: " + t);
			return null;
		}
	}

	private static float[] flatten(float[][][] a) {
		int b = a.length, s = a[0].length, d = a[0][0].length;
		float[] out = new float[b * s * d];
		for (int i = 0; i < b; i++)
			for (int j = 0; j < s; j++)
				System.arraycopy(a[i][j], 0, out, (i * s + j) * d, d);
		return out;
	}
}
