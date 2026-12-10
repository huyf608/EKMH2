package com.ekmhckq.app;

/** llama.cpp JNI 桥（Hy-MT GGUF 推理） */
public class LlamaBridge {

	/** 已加载的 CPU 后端库名（供诊断） */
	public static volatile String loadedCpu = null;

	static {
		// 按依赖顺序加载：ggml 系列先，llama 次之，桥最后
		try { System.loadLibrary("omp"); } catch (Throwable ignored) { }
		try { System.loadLibrary("ggml-base"); } catch (Throwable ignored) { }
		try { System.loadLibrary("ggml"); } catch (Throwable ignored) { }
		try { System.loadLibrary("llama"); } catch (Throwable ignored) { }
		// 腾讯的 CPU 后端是独立库，按 CPU 版本从高到低尝试
		String[] cpu = {
				"ggml-cpu-android_armv9.2_2", "ggml-cpu-android_armv9.2_1",
				"ggml-cpu-android_armv9.0_1", "ggml-cpu-android_armv8.6_1",
				"ggml-cpu-android_armv8.2_2", "ggml-cpu-android_armv8.2_1",
				"ggml-cpu-android_armv8.0_1"
		};
		loadedCpu = null;
		for (String n : cpu) {
			try { System.loadLibrary(n); loadedCpu = n; break; } catch (Throwable ignored) { }
		}
		System.loadLibrary("llama_bridge");
	}

	public static native boolean loadModel(String path, int nCtx, int nThreads, String libDir);

	public static native String generate(String prompt, int maxTokens);

	public static native void release();
}
