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

	private static final int EOS = 2;
	private static final int LANG_EN = 128022;
	private static final int LANG_JA = 128046;
	private static final int LANG_ZH = 128102;

	private static OrtEnvironment env;
	private static OrtSession encoder, decoder;
	private static Model spm;
	private static SentencePieceAlgorithm algo;
	private static boolean ready = false;
	private static String lastError = "";

	public static boolean isReady() { return ready; }
	public static String lastError() { return lastError; }

	public static synchronized boolean init(Context c) {
		if (ready) return true;
		try {
			File dir = M2mModels.dir();
			if (dir == null) { lastError = "模型目录不存在"; return false; }
			File enc = new File(dir, "encoder_model_quantized.onnx");
			File dec = new File(dir, "decoder_model_quantized.onnx");
			File sp = new File(dir, "sentencepiece.bpe.model");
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
			ready = true;
			TranslateHelper.log("M2M 初始化成功（词表 " + spm.getPieceSize() + "）");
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
			ids.addAll(spm.encodeNormalized(text, algo));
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
			return spm.decodeSmart(out.subList(1, out.size()));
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
