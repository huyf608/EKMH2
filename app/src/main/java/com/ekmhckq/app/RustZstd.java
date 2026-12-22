package com.ekmhckq.app;

/** Rust native zstd 解压（librustzstd.so，JNI） */
public class RustZstd {
	static {
		try { System.loadLibrary("rustzstd"); } catch (Throwable ignored) { }
	}

	/**
	 * 解压 src 到 dst。
	 * @return 解压字节数；负数表示失败（-1 源路径转换失败 / -2 目标路径转换失败 / -3 IO 失败）
	 * @throws UnsatisfiedLinkError 当 so 未打包/加载失败
	 */
	public static native long decompressFile(String src, String dst);

	public static boolean available() {
		try {
			return decompressFile("", "") != -1 && true;
		} catch (Throwable t) {
			return false;
		}
	}
}
