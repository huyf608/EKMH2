package com.ekmhckq.app;

/** llama.cpp JNI 桥（Hy-MT GGUF 推理） */
public class LlamaBridge {

	static {
		System.loadLibrary("llama_bridge");
	}

	public static native boolean loadModel(String path, int nCtx, int nThreads);

	public static native String generate(String prompt, int maxTokens);

	public static native void release();
}
