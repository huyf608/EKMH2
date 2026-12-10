package com.ekmhckq.app;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.List;

/**
 * 轻量 zip 目录解析：只读中央目录，不解压数据。
 *
 * 关键点：文件名编码自适应——先按 UTF-8 严格解码，失败再按 GBK，
 * 这样国内用 GBK 打包（无 UTF-8 标志）的 zip 也不会乱码。
 */
public final class ZipLite {

	public static final class Entry {
		public String name;
		public int flags;
		public int method;
		public long csize;
		public long size;
		public long offset;
	}

	private ZipLite() {
	}

	/** 读取中央目录里的全部条目 */
	public static List<Entry> list(File f) throws Exception {
		RandomAccessFile raf = new RandomAccessFile(f, "r");
		try {
			long len = raf.length();
			int back = (int) Math.min(len, 65557);
			byte[] tail = new byte[back];
			raf.seek(len - back);
			raf.readFully(tail);

			int eocd = -1;
			for (int i = back - 22; i >= 0; i--) {
				if (le32(tail, i) == 0x06054b50L) {
					eocd = i;
					break;
				}
			}
			if (eocd < 0) throw new Exception("不是有效的 ZIP");

			int total = le16(tail, eocd + 10);
			long cdOffset = le32(tail, eocd + 16);

			raf.seek(cdOffset);
			byte[] head = new byte[46];
			List<Entry> out = new ArrayList<Entry>();

			for (int i = 0; i < total; i++) {
				raf.readFully(head);
				if (le32(head, 0) != 0x02014b50L) break;

				Entry e = new Entry();
				e.flags = le16(head, 8);
				e.method = le16(head, 10);
				e.csize = le32(head, 20);
				e.size = le32(head, 24);
				int nameLen = le16(head, 28);
				int extraLen = le16(head, 30);
				int commentLen = le16(head, 32);
				e.offset = le32(head, 42);

				byte[] nb = new byte[nameLen];
				raf.readFully(nb);
				e.name = decode(nb);

				raf.seek(raf.getFilePointer() + extraLen + commentLen);
				out.add(e);
			}
			return out;
		} finally {
			raf.close();
		}
	}

	/** UTF-8 严格优先，失败回退 GBK */
	public static String decode(byte[] b) {
		Charset utf8 = Charset.forName("UTF-8");
		try {
			return utf8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(b)).toString();
		} catch (CharacterCodingException ignored) {
			try {
				return Charset.forName("GBK").newDecoder()
						.onMalformedInput(CodingErrorAction.REPLACE)
						.onUnmappableCharacter(CodingErrorAction.REPLACE)
						.decode(ByteBuffer.wrap(b)).toString();
			} catch (Exception e) {
				return new String(b);
			}
		}
	}

	private static int le16(byte[] b, int o) {
		return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
	}

	private static long le32(byte[] b, int o) {
		return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8)
				| ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
	}
}
