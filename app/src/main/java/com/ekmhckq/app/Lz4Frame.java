package com.ekmhckq.app;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 纯 Java 的 LZ4 帧格式（.lz4 / .tar.lz4）解码器。
 *
 * 帧结构：魔数 0x184D2204 → 帧描述符 → 若干数据块 → 结束标记 0。
 * 只解码，不校验 xxHash（校验失败也不影响解压结果）。
 */
public final class Lz4Frame {

	private static final int MAGIC = 0x184D2204;

	private Lz4Frame() {
	}

	/** 把 LZ4 帧流解压写入 out，返回字节数 */
	public static long decode(InputStream in, OutputStream out) throws IOException {
		long total = 0;
		byte[] b4 = new byte[4];
		while (true) {
			int magic = readIntOrEof(in, b4);
			if (magic < 0) break;                   // 文件结束
			if (magic == 0) break;                  // 显式结束标记
			if (magic != MAGIC) throw new IOException("不是 LZ4 帧格式");
			total += decodeFrame(in, out);
		}
		return total;
	}

	private static long decodeFrame(InputStream in, OutputStream out) throws IOException {
		int flg = in.read();
		int bd = in.read();
		if (flg < 0 || bd < 0) throw new EOFException();

		boolean blockChecksum = (flg & 0x10) != 0;
		boolean contentSize = (flg & 0x08) != 0;
		boolean contentChecksum = (flg & 0x04) != 0;

		if (contentSize) skip(in, 8);
		skip(in, 1);                               // 头部校验

		int maxBlock = blockSize(bd);
		byte[] src = new byte[maxBlock];
		byte[] dst = new byte[maxBlock * 3];
		long written = 0;
		byte[] b4 = new byte[4];

		while (true) {
			int size = readInt(in, b4);
			if (size == 0) break;

			boolean raw = (size & 0x80000000) != 0;
			int len = size & 0x7FFFFFFF;
			if (len > maxBlock) throw new IOException("LZ4 块过大");
			readFully(in, src, len);

			if (raw) {
				out.write(src, 0, len);
				written += len;
			} else {
				int n = decodeBlock(src, len, dst);
				out.write(dst, 0, n);
				written += n;
			}
			if (blockChecksum) skip(in, 4);
		}
		if (contentChecksum) skip(in, 4);
		return written;
	}

	private static int blockSize(int bd) {
		int code = (bd >> 4) & 0x07;
		return 1 << (8 + 2 * code); // 64KB ~ 4MB
	}

	/** LZ4 块解码（顺序的 literals + match 复制） */
	static int decodeBlock(byte[] src, int srcLen, byte[] dst) {
		int sp = 0, dp = 0;
		while (sp < srcLen) {
			int token = src[sp++] & 0xFF;

			int lit = token >>> 4;
			if (lit == 15) {
				int b;
				do {
					b = src[sp++] & 0xFF;
					lit += b;
				} while (b == 255);
			}
			System.arraycopy(src, sp, dst, dp, lit);
			sp += lit;
			dp += lit;
			if (sp >= srcLen) break;

			int offset = (src[sp] & 0xFF) | ((src[sp + 1] & 0xFF) << 8);
			sp += 2;
			if (offset == 0 || offset > dp) throw new IllegalStateException("LZ4 偏移非法");

			int match = token & 0x0F;
			if (match == 15) {
				int b;
				do {
					b = src[sp++] & 0xFF;
					match += b;
				} while (b == 255);
			}
			match += 4;

			int from = dp - offset;
			for (int i = 0; i < match; i++) dst[dp + i] = dst[from + i];
			dp += match;
		}
		return dp;
	}

	/** 读 4 字节小端；流已结束返回 -1 */
	private static int readIntOrEof(InputStream in, byte[] b) throws IOException {
		int first = in.read();
		if (first < 0) return -1;
		readFully(in, b, 3);
		return (first & 0xFF) | ((b[0] & 0xFF) << 8) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 24);
	}

	private static int readInt(InputStream in, byte[] b) throws IOException {
		readFully(in, b, 4);
		return (b[0] & 0xFF) | ((b[1] & 0xFF) << 8) | ((b[2] & 0xFF) << 16) | ((b[3] & 0xFF) << 24);
	}

	private static void readFully(InputStream in, byte[] b, int len) throws IOException {
		int off = 0;
		while (off < len) {
			int r = in.read(b, off, len - off);
			if (r < 0) throw new EOFException();
			off += r;
		}
	}

	private static void skip(InputStream in, long n) throws IOException {
		while (n > 0) {
			long s = in.skip(n);
			if (s <= 0) {
				if (in.read() < 0) throw new EOFException();
				s = 1;
			}
			n -= s;
		}
	}
}
