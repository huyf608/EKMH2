package com.ekmhckq.app;

/** llama.cpp JNI 桥（Hy-MT GGUF 推理） */
public class LlamaBridge {

	static {
		// 按依赖顺序加载：ggml 系列先，llama 次之，桥最后
		try { System.loadLibrary("omp"); } catch (Throwable ignored) { }
		try { System.loadLibrary("ggml-base"); } catch (Throwable ignored) { }
		try { System.loadLibrary("ggml"); } catch (Throwable ignored) { }
		try { System.loadLibrary("llama"); } catch (Throwable ignored) { }
		System.loadLibrary("llama_bridge");
	}

	public static native boolean loadModel(String path, int nCtx, int nThreads);

	public static native String generate(String prompt, int maxTokens);

	public static native void release();
}
