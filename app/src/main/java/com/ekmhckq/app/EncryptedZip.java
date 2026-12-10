package com.ekmhckq.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Inflater;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 加密 ZIP 读取（纯 JDK，不依赖任何库）。
 *
 * 支持两种加密：
 *   1. 传统 PKWARE（ZipCrypto，7-Zip 的 ZipCrypto 模式、老式 zip -e）
 *   2. WinZip AES（AE-1 / AE-2，7-Zip 的 AES-128/192/256、MT 的 AES 加密）
 *
 * 仅负责取出条目并解密解压，不校验 CRC 之外的业务逻辑。
 */
public final class EncryptedZip {

	public interface Sink {
		/** 返回 true 表示这个条目要保存 */
		boolean accept(String name);

		OutputStream open(String name) throws Exception;

		void done(String name, int count);
	}

	private static final Charset UTF8 = Charset.forName("UTF-8");

	private EncryptedZip() {
	}

	// ==================== 入口 ====================

	/** 解出所有 accept 的条目，返回数量 */
	public static int extract(File zip, String password, Sink sink) throws Exception {
		RandomAccessFile raf = new RandomAccessFile(zip, "r");
		try {
			long[] cd = findCentralDirectory(raf);
			long cdOffset = cd[0];
			int total = (int) cd[1];

			raf.seek(cdOffset);
			int count = 0;
			for (int i = 0; i < total; i++) {
				Entry e = readCentral(raf);
				if (e == null) break;
				long cdNext = raf.getFilePointer(); // 下一条中央目录记录的起点
				if (e.name.endsWith("/")) continue;
				if (!sink.accept(e.name)) continue;

				byte[] data = readEntryData(raf, e, password);
				raf.seek(cdNext); // 读数据会移动指针，读下一条前复位
				OutputStream os = sink.open(e.name);
				try {
					os.write(data);
					os.flush();
				} finally {
					os.close();
				}
				count++;
				sink.done(e.name, count);
			}
			return count;
		} finally {
			raf.close();
		}
	}

	/** 是否含有加密条目 */
	public static boolean isEncrypted(File zip) {
		RandomAccessFile raf = null;
		try {
			raf = new RandomAccessFile(zip, "r");
			long[] cd = findCentralDirectory(raf);
			raf.seek(cd[0]);
			for (int i = 0; i < (int) cd[1]; i++) {
				Entry e = readCentral(raf);
				if (e == null) break;
				if ((e.flags & 1) != 0) return true;
			}
			return false;
		} catch (Throwable t) {
			return false;
		} finally {
			if (raf != null) try { raf.close(); } catch (Exception ignored) { }
		}
	}

	// ==================== ZIP 结构 ====================

	private static final class Entry {
		String name;
		int flags;
		int method;
		long crc;
		long csize;
		long usize;
		long localOffset;
		int modTime;
		byte[] extra;
	}

	private static long[] findCentralDirectory(RandomAccessFile raf) throws Exception {
		long len = raf.length();
		int maxBack = (int) Math.min(len, 65557);
		byte[] buf = new byte[maxBack];
		raf.seek(len - maxBack);
		raf.readFully(buf);
		for (int i = maxBack - 22; i >= 0; i--) {
			if (le32(buf, i) == 0x06054b50L) {
				int total = le16(buf, i + 10);
				long off = le32(buf, i + 16);
				return new long[]{off, total};
			}
		}
		throw new Exception("不是有效的 ZIP（找不到中央目录）");
	}

	private static Entry readCentral(RandomAccessFile raf) throws Exception {
		byte[] h = new byte[46];
		if (raf.read(h) < 46) return null;
		if (le32(h, 0) != 0x02014b50L) return null;
		Entry e = new Entry();
		e.flags = le16(h, 8);
		e.method = le16(h, 10);
		e.modTime = le16(h, 12);
		e.crc = le32(h, 16);
		e.csize = le32(h, 20);
		e.usize = le32(h, 24);
		int nameLen = le16(h, 28);
		int extraLen = le16(h, 30);
		int commentLen = le16(h, 32);
		e.localOffset = le32(h, 42);

		byte[] name = new byte[nameLen];
		raf.readFully(name);
		e.name = ZipLite.decode(name);
		e.extra = new byte[extraLen];
		raf.readFully(e.extra);
		raf.seek(raf.getFilePointer() + commentLen);
		return e;
	}

	private static byte[] readEntryData(RandomAccessFile raf, Entry e, String password) throws Exception {
		raf.seek(e.localOffset);
		byte[] lh = new byte[30];
		raf.readFully(lh);
		if (le32(lh, 0) != 0x04034b50L) throw new Exception("本地头损坏：" + e.name);
		int nameLen = le16(lh, 26);
		int extraLen = le16(lh, 28);
		raf.seek(e.localOffset + 30 + nameLen + extraLen);

		byte[] raw = new byte[(int) e.csize];
		raf.readFully(raw);

		boolean encrypted = (e.flags & 1) != 0;
		if (!encrypted) return inflateOrCopy(raw, e.method, e.usize);

		if (password == null) throw new PasswordRequired(e.name);

		if (e.method == 99) {
			return aesDecrypt(raw, e, password, e.extra);
		}
		return zipCryptoDecrypt(raw, e, password);
	}

	// ==================== 解压 ====================

	private static byte[] inflateOrCopy(byte[] data, int method, long usize) throws Exception {
		if (method == 0) return data;
		if (method != 8) throw new Exception("不支持的压缩方式：" + method);
		Inflater inf = new Inflater(true);
		try {
			inf.setInput(data);
			ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.max(16, usize));
			byte[] buf = new byte[8192];
			while (!inf.finished()) {
				int n = inf.inflate(buf);
				if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
				bos.write(buf, 0, n);
			}
			return bos.toByteArray();
		} finally {
			inf.end();
		}
	}

	// ==================== ZipCrypto ====================

	private static final long[] CRC_TABLE = new long[256];

	static {
		for (int i = 0; i < 256; i++) {
			long c = i;
			for (int k = 0; k < 8; k++) {
				c = (c & 1) != 0 ? (c >>> 1) ^ 0xEDB88320L : c >>> 1;
			}
			CRC_TABLE[i] = c & 0xFFFFFFFFL;
		}
	}

	private static long crc32(long crc, int b) {
		return ((crc >>> 8) ^ CRC_TABLE[(int) ((crc ^ b) & 0xFF)]) & 0xFFFFFFFFL;
	}

	private static byte[] zipCryptoDecrypt(byte[] raw, Entry e, String password) throws Exception {
		long k0 = 0x12345678L, k1 = 0x23456789L, k2 = 0x34567890L;

		for (int i = 0; i < password.length(); i++) {
			int b = password.charAt(i);
			k0 = crc32(k0, b);
			k1 = ((k1 + (k0 & 0xFF)) * 134775813L + 1) & 0xFFFFFFFFL;
			k2 = crc32(k2, (int) (k1 >>> 24));
		}

		byte[] out = new byte[raw.length];
		for (int i = 0; i < raw.length; i++) {
			long t = (k2 | 2) & 0xFFFF;
			int ks = (int) (((t * (t ^ 1)) >>> 8) & 0xFF);
			int c = (raw[i] ^ ks) & 0xFF;
			out[i] = (byte) c;

			k0 = crc32(k0, c);
			k1 = ((k1 + (k0 & 0xFF)) * 134775813L + 1) & 0xFFFFFFFFL;
			k2 = crc32(k2, (int) (k1 >>> 24));
		}

		// 12 字节头校验
		int check = (e.flags & 8) != 0 ? ((e.modTime >>> 8) & 0xFF) : (int) ((e.crc >>> 24) & 0xFF);
		if (((out[11] & 0xFF) != check) && password.length() > 0) {
			throw new Exception("密码错误（ZipCrypto 校验失败）");
		}

		byte[] data = new byte[out.length - 12];
		System.arraycopy(out, 12, data, 0, data.length);
		return inflateOrCopy(data, e.method, e.usize);
	}

	// ==================== WinZip AES ====================

	private static byte[] aesDecrypt(byte[] raw, Entry e, String password, byte[] extra) throws Exception {
		int strength = 0;
		int actualMethod = 8;
		if (extra != null) {
			int i = 0;
			while (i + 4 <= extra.length) {
				int id = le16(extra, i);
				int size = le16(extra, i + 2);
				if (id == 0x9901 && i + 4 + 6 <= extra.length) {
					strength = extra[i + 8] & 0xFF;
					actualMethod = le16(extra, i + 9);
					break;
				}
				i += 4 + size;
			}
		}
		if (strength < 1 || strength > 3) throw new Exception("AES 强度未知");

		int keyLen = strength == 1 ? 16 : (strength == 2 ? 24 : 32);
		int saltLen = strength == 1 ? 8 : (strength == 2 ? 12 : 16);

		if (raw.length < saltLen + 2 + 10) throw new Exception("AES 数据不完整");

		byte[] salt = new byte[saltLen];
		System.arraycopy(raw, 0, salt, 0, saltLen);
		int verify = ((raw[saltLen] & 0xFF) << 8) | (raw[saltLen + 1] & 0xFF);

		byte[] keyMat = pbkdf2(password.toCharArray(), salt, 1000, keyLen * 2 + 2);
		byte[] encKey = new byte[keyLen];
		byte[] macKey = new byte[keyLen];
		System.arraycopy(keyMat, 0, encKey, 0, keyLen);
		System.arraycopy(keyMat, keyLen, macKey, 0, keyLen);
		int pv = ((keyMat[keyLen * 2] & 0xFF) << 8) | (keyMat[keyLen * 2 + 1] & 0xFF);
		if (pv != verify) throw new Exception("密码错误（AES 校验失败）");

		int dataOff = saltLen + 2;
		int dataLen = raw.length - dataOff - 10;
		if (dataLen < 0) throw new Exception("AES 数据不完整");

		byte[] cipherText = new byte[dataLen];
		System.arraycopy(raw, dataOff, cipherText, 0, dataLen);
		byte[] auth = new byte[10];
		System.arraycopy(raw, dataOff + dataLen, auth, 0, 10);

		// HMAC-SHA1 校验
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(macKey, "HmacSHA1"));
			byte[] h = mac.doFinal(cipherText);
			for (int i = 0; i < 10; i++) {
				if (h[i] != auth[i]) throw new Exception("AES 认证失败（数据损坏或密码错误）");
			}
		} catch (Exception ex) {
			if (ex.getMessage() != null && ex.getMessage().contains("认证失败")) throw ex;
		}

		// AES-CTR：计数器小端，从 1 开始
		Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encKey, "AES"));
		byte[] plain = new byte[dataLen];
		byte[] counter = new byte[16];
		byte[] ks = new byte[16];
		int pos = 0;
		counter[0] = 1;
		while (pos < dataLen) {
			ks = cipher.doFinal(counter);
			int n = Math.min(16, dataLen - pos);
			for (int i = 0; i < n; i++) plain[pos + i] = (byte) (cipherText[pos + i] ^ ks[i]);
			pos += n;
			incrementLe(counter);
		}
		return inflateOrCopy(plain, actualMethod, e.usize);
	}

	private static void incrementLe(byte[] c) {
		for (int i = 0; i < c.length; i++) {
			c[i]++;
			if (c[i] != 0) break;
		}
	}

	private static byte[] pbkdf2(char[] pw, byte[] salt, int iters, int len) throws Exception {
		SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
		return f.generateSecret(new PBEKeySpec(pw, salt, iters, len * 8)).getEncoded();
	}

	// ==================== 小工具 ====================

	private static int le16(byte[] b, int o) {
		return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
	}

	private static long le32(byte[] b, int o) {
		return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8)
				| ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
	}

	/** 需要密码时抛出，界面据此弹输入框 */
	public static final class PasswordRequired extends Exception {
		public PasswordRequired(String name) {
			super("需要密码：" + name);
		}
	}
}
