package com.ekmhckq.app;

/** C++ OCR 预处理（ARGB int[] → 3 通道 BGR float[]，归一化 [-1,1]） */
public class OcrNative {
	static {
		try { System.loadLibrary("llama_bridge"); } catch (Throwable ignored) { }
	}

	public static native void normBgr(int[] pixels, int w, int h, float[] out);

	public static boolean available() {
		try {
			normBgr(new int[1], 1, 1, new float[3]);
			return true;
		} catch (Throwable t) {
			return false;
		}
	}
}
