package com.ekmhckq.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 纯 Java 的 bzip2 解码器（只解压，不压缩）。
 *
 * 支持 .bz2 单文件与 .tar.bz2：解出的是原始字节流，
 * 上层再判断是不是 tar。
 */
public final class Bzip2 {

	private static final int BLOCK_MAGIC = 0x31415926; // bzip2 块魔数（MSB 读取）
	private static final int EOS_MAGIC = 0x17724538;   // 流结束魔数

	private Bzip2() {
	}

	/** 解压整个流，返回解出的字节数 */
	public static long decode(InputStream in, OutputStream out) throws IOException {
		BitReader br = new BitReader(in);
		int head = br.bits(32);              // "BZh" + 级别
		if ((head >>> 8) != 0x425A68) throw new IOException("不是 bzip2 文件");

		long total = 0;
		while (true) {
			int hi = br.bits(32);
			if (hi == BLOCK_MAGIC) {
				br.bits(16);                 // 低 16 位魔数
				br.bits(32);                 // 块 CRC（不解）
				boolean randomized = br.bits(1) != 0;
				int origPtr = br.bits(24);
				if (randomized) throw new IOException("不支持 bzip2 旧版随机化块");

				// 映射表：先读 16 位索引，仅对置位的 16 字节组再读 16 位
				int[] seqToUnseq = new int[256];
				int nInUse = 0;
				int hh = br.bits(16);
				for (int i = 0; i < 16; i++) {
					if ((hh & (1 << (15 - i))) == 0) continue;
					int v = br.bits(16);
					for (int j = 0; j < 16; j++) {
						if ((v & (1 << (15 - j))) != 0) seqToUnseq[nInUse++] = i * 16 + j;
					}
				}
				alphaSize = nInUse + 2;

				int nGroups = br.bits(3);
				int nSelectors = br.bits(15);
				int[] mtfGroups = new int[nGroups];
				for (int i = 0; i < nGroups; i++) mtfGroups[i] = i;

				int[] selectors = new int[nSelectors];
				for (int i = 0; i < nSelectors; i++) {
					int j = 0;
					while (br.bits(1) == 1) j++;
					int v = mtfGroups[j];
					System.arraycopy(mtfGroups, 0, mtfGroups, 1, j);
					mtfGroups[0] = v;
					selectors[i] = v;
				}

				Huffman[] tables = new Huffman[nGroups];
				for (int g = 0; g < nGroups; g++) {
					int[] lens = new int[alphaSize];
					int cur = br.bits(5);
					for (int i = 0; i < alphaSize; i++) {
						while (true) {
							if (cur < 1 || cur > 20) throw new IOException("bzip2 表长度非法");
							if (br.bits(1) == 0) break;
							cur += br.bits(1) == 1 ? -1 : 1;
						}
						lens[i] = cur;
					}
					tables[g] = new Huffman(lens);
				}

				total += decodeBlock(br, out, origPtr, seqToUnseq, nInUse, selectors, tables);
			} else if (hi == EOS_MAGIC) {
				br.bits(16);
				br.bits(32);                 // 流 CRC
				return total;
			} else {
				throw new IOException("不是 bzip2 文件");
			}
		}
	}

	private static int alphaSize;

	private static long decodeBlock(BitReader br, OutputStream out, int origPtr,
									int[] seqToUnseq, int nInUse,
									int[] selectors, Huffman[] tables) throws IOException {
		int dbufSize = 900000;
		int[] unzftab = new int[256];
		int[] ll8 = new int[dbufSize];
		int[] mtf = new int[256];
		for (int i = 0; i < nInUse; i++) mtf[i] = i;

		int nblock = 0;
		int selectorIndex = 0;
		int symCount = 0;
		Huffman cur = null;
		int runPos = 0;
		int runLen = 0;
		int symTotal = nInUse;

		while (true) {
			if (symCount == 0) {
				if (selectorIndex >= selectors.length) throw new IOException("bzip2 selector 越界");
				cur = tables[selectors[selectorIndex++]];
				symCount = 50;
			}
			symCount--;

			int nextSym = cur.decode(br);

			if (nextSym <= 1) {
				if (runPos == 0) {
					runPos = 1;
					runLen = 0;
				}
				runLen += (runPos << nextSym);
				runPos <<= 1;
				continue;
			}

			if (runPos != 0) {
				runPos = 0;
				if (runLen < 0 || nblock + runLen > dbufSize) throw new IOException("bzip2 块溢出");
				int uc = seqToUnseq[mtf[0]];
				unzftab[uc] += runLen;
				for (int k = 0; k < runLen; k++) ll8[nblock++] = uc;
			}

			if (nextSym > symTotal) break;   // EOB

			if (nblock >= dbufSize) throw new IOException("bzip2 块溢出");
			int idx = nextSym - 1;
			int v = mtf[idx];
			System.arraycopy(mtf, 0, mtf, 1, idx);
			mtf[0] = v;
			int ch = seqToUnseq[v];
			unzftab[ch]++;
			ll8[nblock++] = ch;
		}

		if (origPtr >= nblock) throw new IOException("bzip2 origPtr 越界");

		// 逆 BWT
		int[] cftab = new int[257];
		int sum = 0;
		for (int i = 0; i < 256; i++) {
			cftab[i] = sum;
			sum += unzftab[i];
		}
		cftab[256] = sum;
		int[] tt = new int[nblock];
		for (int i = 0; i < nblock; i++) {
			int ch = ll8[i];
			tt[cftab[ch]++] = i;
		}

		// 输出 + RLE1 解码
		int tPos = tt[origPtr];
		int count = 0;
		int prev = -1;
		for (int i = 0; i < nblock; i++) {
			int ch = ll8[tPos];
			tPos = tt[tPos];
			if (count == 4) {
				for (int k = 0; k < ch; k++) out.write(prev);
				count = 0;
				prev = -1;
				continue;
			}
			if (ch == prev) count++;
			else {
				count = 1;
				prev = ch;
			}
			out.write(ch);
		}
		return nblock;
	}

	/** 位读取（bzip2 为 MSB 优先） */
	private static final class BitReader {
		private final InputStream in;
		private long buf;
		private int cnt;

		BitReader(InputStream in) {
			this.in = in;
		}

		int bits(int n) throws IOException {
			while (cnt < n) {
				int b = in.read();
				if (b < 0) throw new IOException("bzip2 数据提前结束");
				buf = (buf << 8) | (b & 0xFFL);
				cnt += 8;
			}
			int v = (int) ((buf >>> (cnt - n)) & ((1L << n) - 1));
			cnt -= n;
			buf &= (cnt == 0) ? 0L : ((1L << cnt) - 1);
			return v;
		}
	}

	/** 规范 Huffman 解码表 */
	private static final class Huffman {
		private final int[] limit;
		private final int[] base;
		private final int[] perm;
		private final int minLen;
		private final int maxLen;

		Huffman(int[] lengths) throws IOException {
			int n = lengths.length;
			int[] count = new int[23];
			for (int l : lengths) {
				if (l < 1 || l > 20) throw new IOException("Huffman 长度越界");
				count[l]++;
			}
			minLen = 1;
			maxLen = 20;
			limit = new int[23];
			base = new int[23];
			perm = new int[n];

			int[] pos = new int[23];
			int pp = 0;
			for (int len = 1; len <= 20; len++) {
				pos[len] = pp;
				pp += count[len];
			}
			for (int i = 0; i < n; i++) {
				int len = lengths[i];
				perm[pos[len]++] = i;
			}

			int code = 0;
			int idx = 0;
			for (int len = 1; len <= 20; len++) {
				int c = count[len];
				if (c > 0) {
					base[len] = idx - code;
					idx += c;
					code += c;
				}
				limit[len] = code - 1;
				code <<= 1;
			}
		}

		int decode(BitReader br) throws IOException {
			int code = 0;
			for (int len = minLen; len <= maxLen; len++) {
				code = (code << 1) | br.bits(1);
				if (code <= limit[len]) {
					return perm[base[len] + code];
				}
			}
			throw new IOException("Huffman 码无匹配");
		}
	}
}
