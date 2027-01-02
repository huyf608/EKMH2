package com.ekmhckq.app;

import android.content.Context;
import android.net.Uri;

import java.io.RandomAccessFile;
import java.security.MessageDigest;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 压缩包导入（零依赖）：zip / tar / gz / tar.gz。
 * 只提取图片，解到 filesDir/imported/&lt;时间戳&gt;/。
 *
 * 其余格式（7z / xz / bz2 / zstd / lz4）需要额外解码器，
 * 检测到会给明确提示，不会崩溃。
 */
public final class ArchiveImporter {

	public interface Progress {
		void onEntry(String name, int count);
	}

	private static final Set<String> IMAGE_EXT = new HashSet<String>(Arrays.asList(
			"jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif"
	));

	/** 支持导入的视频格式 */
	private static final Set<String> VIDEO_EXT = new HashSet<String>(Arrays.asList(
			"mp4", "m4v", "mkv", "webm", "mov", "3gp", "3g2", "avi", "flv", "ts", "m2ts", "wmv", "mpg", "mpeg", "ogv"
	));

	/** 高性能模式：大缓冲，默认关闭 */
	public static volatile boolean FAST = false;
	/** 解压线程数（高性能模式：3 ~ CPU 核数） */
	public static volatile int THREADS = 1;

	private static int bufferSize() {
		return FAST ? (1 << 20) : 8192;
	}

	private ArchiveImporter() {
	}

	/** 预处理结果：临时文件 + 指纹 + 顶层文件夹，可复用于"先选后解压" */
	public static final class Prepared {
		public final File tmp;
		public final String fingerprint;
		public final String displayName;
		public final List<Folder> folders;
		public final String[] prefix;
		public final String rootName;

		Prepared(File tmp, String fp, String name, List<Folder> folders,
				 String[] prefix, String rootName) {
			this.tmp = tmp;
			this.fingerprint = fp;
			this.displayName = name;
			this.folders = folders;
			this.prefix = prefix == null ? new String[0] : prefix;
			this.rootName = rootName == null ? "" : rootName;
		}
	}

	/**
	 * 第一步：把文件拷到缓存、算指纹、扫顶层文件夹。
	 * 只做一次拷贝，后续解压复用同一份 tmp，避免大包被读两遍。
	 */
	public static Prepared prepare(Context c, Uri uri) throws Exception {
		File tmp = new File(c.getCacheDir(), "import_tmp.bin");
		copyToFile(c, uri, tmp);

		String fp = fingerprint(tmp);
		if (isDuplicate(c, fp)) throw new DuplicateArchive();

		File work = tmp;
		Scan sc = null;
		lastScanNote = null;

		if (is7z(tmp)) {
			sc = scanSevenZFolders(tmp);
			if (sc == null && lastScanNote == null) lastScanNote = "7z 扫描返回空";
		} else if (isXz(tmp)) {
			File plain = new File(c.getCacheDir(), "import_plain.bin");
			try {
				unxz(tmp, plain);
				if (isTar(plain)) {
					work = plain;
					sc = scanTarFolders(plain);
				}
			} catch (Throwable t) {
				lastScanNote = "xz 解压失败: " + t;
			}
		} else if (isZstd(tmp)) {
			File plain = new File(c.getCacheDir(), "import_plain.bin");
			try {
				unzstd(tmp, plain);
				if (isTar(plain)) {
					work = plain;
					sc = scanTarFolders(plain);
				} else {
					lastScanNote = "zstd 解出后不是 tar";
				}
			} catch (Throwable t) {
				lastScanNote = "zstd 解压失败: " + t;
			}
		} else if (isBzip2(tmp)) {
			File plain = new File(c.getCacheDir(), "import_plain.bin");
			try {
				InputStream in = new BufferedInputStream(new FileInputStream(tmp));
				java.io.OutputStream os = new java.io.BufferedOutputStream(
						new FileOutputStream(plain), 1 << 18);
				try {
					Bzip2.decode(in, os);
				} finally {
					os.close();
					in.close();
				}
				if (isTar(plain)) {
					work = plain;
					sc = scanTarFolders(plain);
				}
			} catch (Throwable t) {
				lastScanNote = "bz2 解压失败: " + t;
			}
		} else {
			sc = scanZipFolders(tmp);
			if (sc == null && lastScanNote == null) lastScanNote = "按 zip 解析失败";
		}

		return new Prepared(work, fp, displayName(c, uri),
				sc == null ? null : sc.folders,
				sc == null ? null : sc.prefix,
				sc == null ? "" : sc.rootName);
	}

	public static final class Folder {
		public final String name;     // 完整相对路径（用于过滤）
		public final String display;  // 去掉公共前缀后的显示名
		public final int count;

		Folder(String name, String display, int count) {
			this.name = name;
			this.display = display;
			this.count = count;
		}
	}

	/**
	 * 扫描 zip 内的顶层文件夹（只读条目名，不解压）。
	 * 返回 null 表示：不是 zip / 没有子文件夹 / 读取失败 → 走"全部解压"。
	 */
	private static final class Scan {
		final List<Folder> folders;
		final String[] prefix;
		final String rootName;

		Scan(List<Folder> folders, String[] prefix, String rootName) {
			this.folders = folders;
			this.prefix = prefix;
			this.rootName = rootName;
		}
	}

	/**
	 * 用 ZipFile 读中央目录分组：按"图片所在目录"的公共前缀之后的第一段来分。
	 * 例：漫画/第01话/1.jpg、漫画/第02话/1.jpg → 公共前缀 [漫画]，分组为 第01话 / 第02话。
	 * 只有一组时不返回（无需选择）。
	 */
	private static boolean isBzip2(File f) {
		try {
			java.io.FileInputStream in = new java.io.FileInputStream(f);
			try {
				byte[] b = new byte[3];
				return in.read(b) == 3 && b[0] == 'B' && b[1] == 'Z' && b[2] == 'h';
			} finally {
				in.close();
			}
		} catch (Throwable t) {
			return false;
		}
	}

	/** 最近一次预扫描的诊断信息（为空表示正常） */
	static volatile String lastScanNote = null;

	private static boolean isXz(File f) {
		try {
			java.io.FileInputStream in = new java.io.FileInputStream(f);
			try {
				byte[] b = new byte[6];
				if (in.read(b) != 6) return false;
				return (b[0] & 0xFF) == 0xFD && b[1] == '7' && b[2] == 'z'
						&& b[3] == 'X' && b[4] == 'Z' && b[5] == 0;
			} finally {
				in.close();
			}
		} catch (Throwable t) {
			return false;
		}
	}

	private static boolean is7z(File f) {
		try {
			java.io.FileInputStream in = new java.io.FileInputStream(f);
			try {
				byte[] b = new byte[6];
				if (in.read(b) != 6) return false;
				return b[0] == 0x37 && b[1] == 0x7A && (b[2] & 0xFF) == 0xBC
						&& (b[3] & 0xFF) == 0xAF && b[4] == 0x27 && b[5] == 0x1C;
			} finally {
				in.close();
			}
		} catch (Throwable t) {
			return false;
		}
	}

	/** 扫描 7z 内所有含图片的目录 */
	private static Scan scanSevenZFolders(File f) {
		org.apache.commons.compress.archivers.sevenz.SevenZFile zf = null;
		try {
			zf = new org.apache.commons.compress.archivers.sevenz.SevenZFile(f);
			java.util.LinkedHashMap<String, int[]> map = new java.util.LinkedHashMap<String, int[]>();
			org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e;
			while ((e = zf.getNextEntry()) != null) {
				if (e.isDirectory() || !isMedia(e.getName())) continue;
				String dir = parentDir(e.getName());
				int[] v = map.get(dir);
				if (v == null) {
					v = new int[1];
					map.put(dir, v);
				}
				v[0]++;
			}
			if (map.size() < 2) {
				lastScanNote = "7z 只识别到 " + map.size() + " 个目录: " + map.keySet();
				return null;
			}

			List<Folder> out = new ArrayList<Folder>();
			for (java.util.Map.Entry<String, int[]> en : map.entrySet()) {
				out.add(new Folder(en.getKey(), en.getKey(), en.getValue()[0]));
			}
			return new Scan(out, new String[0], "");
		} catch (Throwable t) {
			lastScanNote = "7z 扫描异常: " + t;
			return null;
		} finally {
			try { if (zf != null) zf.close(); } catch (Exception ignored) { }
		}
	}

	private static int readSevenZ(File f, File out, Progress p,
								  java.util.Set<String> filter, String[] prefix) throws Exception {
		org.apache.commons.compress.archivers.sevenz.SevenZFile zf = null;
		int n = 0;
		try {
			zf = new org.apache.commons.compress.archivers.sevenz.SevenZFile(f);
			org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e;
			while ((e = zf.getNextEntry()) != null) {
				if (e.isDirectory() || !isMedia(e.getName())) continue;
				if (!accept(e.getName(), filter, prefix)) continue;

				File dst = uniqueFile(out, baseName(e.getName()));
				java.io.FileOutputStream fos = new java.io.FileOutputStream(dst);
				try {
					byte[] buf = new byte[1 << 16];
					int r;
					while ((r = zf.read(buf)) > 0) fos.write(buf, 0, r);
				} finally {
					fos.close();
				}
				n++;
				if (p != null) p.onEntry(e.getName(), n);
			}
		} finally {
			try { if (zf != null) zf.close(); } catch (Exception ignored) { }
		}
		return n;
	}

	/** xz / tar.xz 解压到文件 */
	private static void unxz(File src, File dst) throws Exception {
		InputStream raw = new BufferedInputStream(new FileInputStream(src));
		java.io.OutputStream os = new java.io.BufferedOutputStream(
				new FileOutputStream(dst), 1 << 18);
		try {
			org.tukaani.xz.XZInputStream xz = new org.tukaani.xz.XZInputStream(raw);
			byte[] buf = new byte[1 << 16];
			int n;
			while ((n = xz.read(buf)) > 0) os.write(buf, 0, n);
			xz.close();
		} finally {
			os.close();
			raw.close();
		}
	}

	private static boolean isZstd(File f) {
		try {
			java.io.FileInputStream in = new java.io.FileInputStream(f);
			try {
				byte[] b = new byte[4];
				if (in.read(b) != 4) return false;
				return (b[0] & 0xFF) == 0x28 && (b[1] & 0xFF) == 0xB5
						&& (b[2] & 0xFF) == 0x2F && (b[3] & 0xFF) == 0xFD;
			} finally {
				in.close();
			}
		} catch (Throwable t) {
			return false;
		}
	}

	/** zstd 解压到文件 */
	private static void unzstd(File src, File dst) throws Exception {
		// Rust native zstd（librustzstd.so）；失败/未加载则回退 Java 实现
		try {
			long n = RustZstd.decompressFile(src.getAbsolutePath(), dst.getAbsolutePath());
			if (n >= 0) return;
		} catch (Throwable ignored) { }
		InputStream raw = new BufferedInputStream(new FileInputStream(src));
		java.io.OutputStream os = new java.io.BufferedOutputStream(
				new FileOutputStream(dst), 1 << 18);
		try {
			io.airlift.compress.zstd.ZstdInputStream zin =
					new io.airlift.compress.zstd.ZstdInputStream(raw);
			byte[] buf = new byte[1 << 16];
			int n;
			while ((n = zin.read(buf)) > 0) os.write(buf, 0, n);
			zin.close();
		} finally {
			os.close();
			raw.close();
		}
	}

	/** 扫描 tar 内所有含图片的目录（同 zip 的分组规则） */
	private static Scan scanTarFolders(File f) {
		try {
			InputStream in = new BufferedInputStream(new FileInputStream(f));
			try {
				byte[] h = new byte[512];
				java.util.LinkedHashMap<String, int[]> map = new java.util.LinkedHashMap<String, int[]>();
				String longName = null;
				while (true) {
					int got = readFully(in, h);
					if (got < 512 || isZero(h)) break;

					String name = cstr(h, 0, 100);
					String pfx = cstr(h, 345, 155);
					if (pfx.length() > 0) name = pfx + "/" + name;
					long size = parseOctal(h, 124, 12);
					int type = h[156] & 0xFF;

					if (type == 'L') {
						byte[] buf = new byte[(int) size];
						readFully(in, buf);
						longName = cstr(buf, 0, buf.length);
						skipPadding(in, size);
						continue;
					}
					if (type == 'x') {
						byte[] buf = new byte[(int) size];
						readFully(in, buf);
						String p = parsePaxPath(buf);
						if (p != null) longName = p;
						skipPadding(in, size);
						continue;
					}
					if (type == '5' || type == 'g') {
						skipFully(in, size);
						skipPadding(in, size);
						continue;
					}
					if (longName != null) {
						name = longName;
						longName = null;
					}
					if (isMedia(name) && size > 0) {
						String dir = parentDir(name);
						int[] v = map.get(dir);
						if (v == null) {
							v = new int[1];
							map.put(dir, v);
						}
						v[0]++;
					}
					skipFully(in, size);
					skipPadding(in, size);
				}
				if (map.size() < 2) {
				lastScanNote = "7z 只识别到 " + map.size() + " 个目录: " + map.keySet();
				return null;
			}

				List<Folder> out = new ArrayList<Folder>();
				for (java.util.Map.Entry<String, int[]> e : map.entrySet()) {
					out.add(new Folder(e.getKey(), e.getKey(), e.getValue()[0]));
				}
				return new Scan(out, new String[0], "");
			} finally {
				in.close();
			}
		} catch (Throwable t) {
			return null;
		}
	}

	private static Scan scanZipFolders(File f) {
		try {
			java.util.LinkedHashMap<String, int[]> map = new java.util.LinkedHashMap<String, int[]>();
			for (ZipLite.Entry e : ZipLite.list(f)) {
				if (e.name.endsWith("/") || !isMedia(e.name)) continue;
				String dir = parentDir(e.name);
				int[] v = map.get(dir);
				if (v == null) {
					v = new int[1];
					map.put(dir, v);
				}
				v[0]++;
			}
			if (map.size() < 2) {
				lastScanNote = "7z 只识别到 " + map.size() + " 个目录: " + map.keySet();
				return null;
			}

			List<String> dirs = new ArrayList<String>(map.keySet());
			String[] prefix = commonPrefix(dirs);
			String root = prefix.length > 0 ? prefix[prefix.length - 1] : "";
			final String rootName = root;

			List<Folder> out = new ArrayList<Folder>();
			for (java.util.Map.Entry<String, int[]> e : map.entrySet()) {
				String dir = e.getKey();
				String display;
				if ("（根目录）".equals(dir)) {
					display = dir;
				} else {
					String[] parts = dir.split("/");
					StringBuilder sb = new StringBuilder();
					for (int i = prefix.length; i < parts.length; i++) {
						if (sb.length() > 0) sb.append('/');
						sb.append(parts[i]);
					}
					display = sb.length() == 0 ? dir : sb.toString();
				}
				out.add(new Folder(dir, display, e.getValue()[0]));
			}
			return new Scan(out, prefix, rootName);
		} catch (Throwable t) {
			return null;
		}
	}

	/** 条目所在目录的相对路径；根目录返回「（根目录）」 */
	private static String parentDir(String name) {
		String n = name.replace('\\', '/');
		int slash = n.lastIndexOf('/');
		return slash > 0 ? n.substring(0, slash) : "（根目录）";
	}

	private static String[] commonPrefix(List<String> dirs) {
		String[] first = dirs.get(0).isEmpty() ? new String[0] : dirs.get(0).split("/");
		int len = first.length;
		for (String d : dirs) {
			String[] parts = d.isEmpty() ? new String[0] : d.split("/");
			int i = 0;
			while (i < len && i < parts.length && parts[i].equals(first[i])) i++;
			len = i;
			if (len == 0) break;
		}
		String[] out = new String[len];
		System.arraycopy(first, 0, out, 0, len);
		return out;
	}

	/** 目录相对公共前缀后的第一段；正好等于前缀则算根 */
	private static String groupOfDir(String dir, String[] prefix) {
		String[] parts = dir.isEmpty() ? new String[0] : dir.split("/");
		int i = 0;
		while (i < prefix.length && i < parts.length && parts[i].equals(prefix[i])) i++;
		if (i >= parts.length) return "（根目录）";
		return parts[i];
	}

	/** 条目所属分组（按公共前缀） */
	private static String groupOf(String entryName, String[] prefix) {
		String n = entryName.replace('\\', '/');
		int slash = n.lastIndexOf('/');
		String dir = slash > 0 ? n.substring(0, slash) : "";
		return groupOfDir(dir, prefix);
	}

	public static List<Folder> scanFolders(Context c, Uri uri) {
		java.io.InputStream raw = null;
		try {
			raw = c.getContentResolver().openInputStream(uri);
			if (raw == null) return null;
			java.util.zip.ZipInputStream zin =
					new java.util.zip.ZipInputStream(new BufferedInputStream(raw));
			java.util.LinkedHashMap<String, int[]> map = new java.util.LinkedHashMap<String, int[]>();
			java.util.zip.ZipEntry e;
			while ((e = zin.getNextEntry()) != null) {
				String n = e.getName();
				if (n.endsWith("/") || !isMedia(n)) continue;
				String top = n.contains("/") ? n.substring(0, n.indexOf('/')) : "";
				int[] v = map.get(top);
				if (v == null) {
					v = new int[1];
					map.put(top, v);
				}
				v[0]++;
			}
			if (map.size() < 2) {
				lastScanNote = "7z 只识别到 " + map.size() + " 个目录: " + map.keySet();
				return null;
			}

			List<Folder> out = new ArrayList<Folder>();
			for (java.util.Map.Entry<String, int[]> en : map.entrySet()) {
				String nm = en.getKey().isEmpty() ? "（根目录）" : en.getKey();
				out.add(new Folder(nm, nm, en.getValue()[0]));
			}
			return out;
		} catch (Throwable t) {
			return null;
		} finally {
			try { if (raw != null) raw.close(); } catch (Exception ignored) { }
		}
	}

	/** 返回成功导入的图片数量（无密码） */
	public static int importFrom(Context c, Uri uri, Progress p) throws Exception {
		return importFrom(c, uri, null, p);
	}

	/** 带密码（全部解压） */
	public static int importFrom(Context c, Uri uri, String password, Progress p) throws Exception {
		return importFrom(c, uri, password, null, p);
	}

	/** 带密码 + 只解压指定顶层文件夹（filter=null 表示全部） */
	public static int importFrom(Context c, Uri uri, String password,
								 java.util.Set<String> filter, Progress p) throws Exception {
		File tmp = new File(c.getCacheDir(), "import_tmp.bin");
		copyToFile(c, uri, tmp);

		String fp = fingerprint(tmp);
		if (isDuplicate(c, fp)) throw new DuplicateArchive();

		File outDir = new File(c.getFilesDir(), "imported/" + System.currentTimeMillis());
		if (!outDir.exists() && !outDir.mkdirs()) throw new Exception("无法创建目录");
		int n = importInto(c, tmp, outDir, password, p, displayName(c, uri), filter);
		writeId(outDir, fp);
		return n;
	}

	/** 从 SAF Uri 取原始文件名 */
	private static String displayName(Context c, Uri uri) {
		try {
			android.database.Cursor cur = c.getContentResolver().query(uri, null, null, null, null);
			if (cur != null) {
				try {
					String col = android.provider.OpenableColumns.DISPLAY_NAME;
					if (cur.moveToFirst()) {
						int idx = cur.getColumnIndex(col);
						if (idx >= 0) {
							String n = cur.getString(idx);
							if (n != null && n.length() > 0) return n;
						}
					}
				} finally {
					cur.close();
				}
			}
		} catch (Throwable ignored) {
		}
		String last = uri.getLastPathSegment();
		return last == null ? "image" : last;
	}

	/** 内容指纹：大小 + 首 1MB + 尾 1MB，足够区分不同压缩包 */
	private static String fingerprint(File f) {
		try {
			MessageDigest md = MessageDigest.getInstance("MD5");
			md.update(Long.toString(f.length()).getBytes("UTF-8"));
			RandomAccessFile raf = new RandomAccessFile(f, "r");
			try {
				byte[] buf = new byte[1 << 20];
				int n = raf.read(buf);
				if (n > 0) md.update(buf, 0, n);
				raf.seek(Math.max(0, f.length() - (1 << 20)));
				n = raf.read(buf);
				if (n > 0) md.update(buf, 0, n);
			} finally {
				raf.close();
			}
			StringBuilder sb = new StringBuilder();
			for (byte b : md.digest()) sb.append(String.format("%02x", b));
			return sb.toString();
		} catch (Exception e) {
			return "";
		}
	}

	private static boolean isDuplicate(Context c, String fp) {
		if (fp.isEmpty()) return false;
		File root = new File(c.getFilesDir(), "imported");
		File[] dirs = root.listFiles();
		if (dirs == null) return false;
		for (File d : dirs) {
			File id = new File(d, ".archive_id");
			if (id.isFile() && fp.equals(readText(id))) return true;
		}
		return false;
	}

	/** 记录章节来源名（压缩包名 / 文件夹名） */
	private static void writeName(File dir, String name) {
		try {
			java.io.FileOutputStream fos = new java.io.FileOutputStream(new File(dir, ".name"));
			try {
				fos.write(name.getBytes("UTF-8"));
			} finally {
				fos.close();
			}
		} catch (Exception ignored) {
		}
	}

	/** 目录路径的最后一段 */
	public static String shortName(String dir) {
		if (dir == null) return "";
		String n = dir.replace('\\', '/');
		int i = n.lastIndexOf('/');
		return i >= 0 ? n.substring(i + 1) : n;
	}

	private static void writeId(File dir, String fp) {
		try {
			java.io.FileOutputStream os = new java.io.FileOutputStream(new File(dir, ".archive_id"));
			try {
				os.write(fp.getBytes("UTF-8"));
			} finally {
				os.close();
			}
		} catch (Exception ignored) {
		}
	}

	private static String readText(File f) {
		try {
			java.io.FileInputStream in = new java.io.FileInputStream(f);
			try {
				byte[] b = new byte[(int) f.length()];
				int off = 0;
				while (off < b.length) {
					int r = in.read(b, off, b.length - off);
					if (r < 0) break;
					off += r;
				}
				return new String(b, 0, off, "UTF-8");
			} finally {
				in.close();
			}
		} catch (Exception e) {
			return "";
		}
	}

	/** 同一压缩包重复导入时抛出 */
	public static final class DuplicateArchive extends Exception {
		public DuplicateArchive() {
			super("该压缩包已经导入过了");
		}
	}

	/** 第二步：用已拷好的临时文件解压成一个章节 */
	public static int extract(Context c, Prepared p, String password,
							  java.util.Set<String> filter, Progress progress) throws Exception {
		File root = new File(c.getFilesDir(), "imported");
		if (!root.exists()) root.mkdirs();
		File out = new File(root, uniqueDirName(root, p.displayName));
		out.mkdirs();
		int n = importInto(c, p.tmp, out, password, progress, p.displayName, filter);
		if (n <= 0) {
			deleteDir(out);
			return 0;
		}
		writeName(out, p.displayName);
		return n;
	}

	/** 每项单独成一章 */
	public static int extractEach(Context c, Prepared p, String password,
								  java.util.Set<String> filter, Progress progress) throws Exception {
		File root = new File(c.getFilesDir(), "imported");
		if (!root.exists()) root.mkdirs();
		int total = 0;
		for (String key : filter) {
			String nm = baseName(key);
			if (nm.length() == 0) nm = "未命名";
			File out = new File(root, uniqueDirName(root, nm));
			out.mkdirs();
			java.util.Set<String> one = new java.util.HashSet<String>();
			one.add(key);
			int n = importInto(c, p.tmp, out, password, progress, nm, one);
			if (n <= 0) {
				deleteDir(out);
				continue;
			}
			writeName(out, nm);
			total += n;
		}
		return total;
	}

	private static String uniqueDirName(File root, String name) {
		String safe = name.replace('/', '_').replace('\\', '_').trim();
		if (safe.length() == 0) safe = "未命名";
		if (safe.length() > 40) safe = safe.substring(0, 40);
		File f = new File(root, safe);
		if (!f.exists()) return safe;
		int i = 2;
		while (true) {
			File g = new File(root, safe + " (" + i + ")");
			if (!g.exists()) return safe + " (" + i + ")";
			i++;
		}
	}

	/** 真正干活；任何异常都清掉本次创建的目录，避免留下空章节 */
	private static int importInto(Context c, File tmp, File outDir, String password,
								  Progress p, String name, java.util.Set<String> filter) throws Exception {
		try {
			return doImport(tmp, outDir, password, p, name, filter, new String[0]);
		} catch (Exception e) {
			deleteDir(outDir);
			throw e;
		}
	}

	private static int doImport(File tmp, File outDir, String password, Progress p,
							   String name, java.util.Set<String> filter, String[] prefix) throws Exception {

		byte[] head = new byte[16];
		FileInputStream fis = new FileInputStream(tmp);
		try {
			//noinspection ResultOfMethodCallIgnored
			fis.read(head);
		} finally {
			fis.close();
		}

		int result;
		// 直接选了一张图片：原样存进本章目录
		if (isImageBytes(head) || isImage(name) || isVideoName(name)) {
			FileInputStream in = new FileInputStream(tmp);
			try {
				save(in, outDir, name);
			} finally {
				in.close();
			}
			if (p != null) p.onEntry(name, 1);
			return 1;
		}

		if (head[0] == 'P' && head[1] == 'K') {
			if (EncryptedZip.isEncrypted(tmp)) {
				if (password == null) throw new EncryptedZip.PasswordRequired("压缩包");
				result = readEncryptedZip(tmp, outDir, password, filter, prefix, p);
				if (result == 0) deleteDir(outDir);
				return result;
			}
			result = readZip(tmp, outDir, p, filter, prefix);
			if (result == 0) deleteDir(outDir);
			return result;
		}
		if (head[0] == 'B' && head[1] == 'Z' && head[2] == 'h') {
			File plain = new File(tmp.getParentFile(), "import_plain.bin");
			try {
				InputStream in = new BufferedInputStream(new FileInputStream(tmp));
				java.io.OutputStream os = new java.io.BufferedOutputStream(
						new FileOutputStream(plain), 1 << 18);
				try {
					Bzip2.decode(in, os);
				} finally {
					os.close();
					in.close();
				}
				result = isTar(plain) ? readTar(plain, outDir, p, filter, prefix)
						: saveSingle(plain, outDir, p);
			} finally {
				plain.delete();
			}
			if (result == 0) deleteDir(outDir);
			return result;
		}
		if ((head[0] & 0xFF) == 0xFD && head[1] == '7' && head[2] == 'z') {
			File plain = new File(tmp.getParentFile(), "import_plain.bin");
			try {
				unxz(tmp, plain);
				result = isTar(plain) ? readTar(plain, outDir, p, filter, prefix)
						: saveSingle(plain, outDir, p);
			} finally {
				plain.delete();
			}
			if (result == 0) deleteDir(outDir);
			return result;
		}
		if ((head[0] & 0xFF) == 0x28 && (head[1] & 0xFF) == 0xB5
				&& (head[2] & 0xFF) == 0x2F && (head[3] & 0xFF) == 0xFD) {
			File plain = new File(tmp.getParentFile(), "import_plain.bin");
			try {
				unzstd(tmp, plain);
				result = isTar(plain) ? readTar(plain, outDir, p, filter, prefix)
						: saveSingle(plain, outDir, p);
			} finally {
				plain.delete();
			}
			if (result == 0) deleteDir(outDir);
			return result;
		}
		if ((head[0] & 0xFF) == 0x04 && (head[1] & 0xFF) == 0x22
				&& (head[2] & 0xFF) == 0x4D && (head[3] & 0xFF) == 0x18) {
			return readLz4(tmp, outDir, p);
		}
		if (head[0] == 0x37 && head[1] == 0x7A && (head[2] & 0xFF) == 0xBC) {
			result = readSevenZ(tmp, outDir, p, filter, prefix);
			if (result == 0) deleteDir(outDir);
			return result;
		}
		if ((head[0] & 0xFF) == 0x1F && (head[1] & 0xFF) == 0x8B) {
			result = readGzip(tmp, outDir, p);
		} else {
			result = readTar(tmp, outDir, p);
		}
		if (result == 0) deleteDir(outDir);
		return result;
	}

	private static void deleteDir(File dir) {
		File[] fs = dir.listFiles();
		if (fs != null) for (File f : fs) f.delete();
		dir.delete();
	}

	// ==================== 加密 zip ====================

	private static int readEncryptedZip(File f, final File out, String password,
										final java.util.Set<String> filter, final String[] prefix,
										final Progress p) throws Exception {
		return EncryptedZip.extract(f, password, new EncryptedZip.Sink() {
			@Override
			public boolean accept(String name) {
				return isMedia(name) && ArchiveImporter.accept(name, filter, prefix);
			}

			@Override
			public OutputStream open(String name) throws Exception {
				return new FileOutputStream(uniqueFile(out, baseName(name)));
			}

			@Override
			public void done(String name, int count) {
				if (p != null) p.onEntry(name, count);
			}
		});
	}

	// ==================== zip ====================

	private static int readZip(File f, File out, Progress p, java.util.Set<String> filter,
							   String[] prefix) throws Exception {
		try {
			return readZipCentral(f, out, p, filter, prefix);
		} catch (java.util.zip.ZipException ze) {
			String m = String.valueOf(ze.getMessage()).toLowerCase(Locale.ROOT);
			if (m.contains("encrypt")) {
				throw new Exception("该 ZIP 已加密，需要密码（暂不支持），请先解密或改用 tar / gz");
			}
			// 中央目录异常时退回流式读取
			return readZipStream(f, out, p);
		}
	}

	/** 流式读取，兼容缺少中央目录的 zip */
	private static int readZipStream(File f, File out, Progress p) throws Exception {
		java.util.zip.ZipInputStream zin =
				new java.util.zip.ZipInputStream(new BufferedInputStream(new FileInputStream(f)));
		int n = 0;
		try {
			java.util.zip.ZipEntry ze;
			byte[] buf = new byte[8192];
			while ((ze = zin.getNextEntry()) != null) {
				if (ze.isDirectory() || !isMedia(ze.getName())) continue;
				File dst = uniqueFile(out, baseName(ze.getName()));
				OutputStream os = new FileOutputStream(dst);
				try {
					int r;
					while ((r = zin.read(buf)) > 0) os.write(buf, 0, r);
					os.flush();
				} finally {
					os.close();
				}
				if (dst.length() > 0) {
					n++;
					if (p != null) p.onEntry(ze.getName(), n);
				}
			}
		} finally {
			zin.close();
		}
		return n;
	}

	private static int readZipCentral(File f, File out, Progress p,
									  java.util.Set<String> filter, String[] prefix) throws Exception {
		List<ZipLite.Entry> all = ZipLite.list(f);
		List<ZipLite.Entry> targets = new ArrayList<ZipLite.Entry>();
		for (ZipLite.Entry e : all) {
			if (e.name.endsWith("/") || !isMedia(e.name)) continue;
			if (!accept(e.name, filter, prefix)) continue;
			targets.add(e);
		}
		if (targets.isEmpty()) return 0;

		int threads = Math.max(1, Math.min(THREADS, targets.size()));
		if (threads <= 1) {
			int n = 0;
			for (ZipLite.Entry e : targets) {
				readOne(f, e, out);
				n++;
				if (p != null) p.onEntry(e.name, n);
			}
			return n;
		}

		final java.util.concurrent.atomic.AtomicInteger done =
				new java.util.concurrent.atomic.AtomicInteger();
		final java.util.concurrent.atomic.AtomicReference<Throwable> err =
				new java.util.concurrent.atomic.AtomicReference<Throwable>();
		java.util.concurrent.ExecutorService pool =
				java.util.concurrent.Executors.newFixedThreadPool(threads);
		try {
			List<java.util.concurrent.Future<?>> futures =
					new ArrayList<java.util.concurrent.Future<?>>();
			for (final ZipLite.Entry e : targets) {
				futures.add(pool.submit(new Runnable() {
					@Override
					public void run() {
						if (err.get() != null) return;
						try {
							readOne(f, e, out);
							int n = done.incrementAndGet();
							if (p != null) p.onEntry(e.name, n);
						} catch (Throwable t) {
							err.compareAndSet(null, t);
						}
					}
				}));
			}
			for (java.util.concurrent.Future<?> fu : futures) fu.get();
		} finally {
			pool.shutdown();
		}
		Throwable t = err.get();
		if (t != null) {
			if (t instanceof Exception) throw (Exception) t;
			throw new Exception(t);
		}
		return done.get();
	}

	/** 读取并写出单个条目（每线程独立打开文件，避免 seek 竞争） */
	private static void readOne(File f, ZipLite.Entry e, File out) throws Exception {
		java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
		try {
			byte[] head = new byte[30];
			raf.seek(e.offset);
			raf.readFully(head);
			int nameLen = (head[26] & 0xFF) | ((head[27] & 0xFF) << 8);
			int extraLen = (head[28] & 0xFF) | ((head[29] & 0xFF) << 8);
			raf.seek(e.offset + 30 + nameLen + extraLen);

			byte[] raw = new byte[(int) e.csize];
			raf.readFully(raw);
			byte[] data = e.method == 8 ? inflate(raw, e.size) : raw;

			File dst = uniqueFile(out, baseName(e.name));
			java.io.FileOutputStream fos = new java.io.FileOutputStream(dst);
			try {
				fos.write(data);
				fos.flush();
			} finally {
				fos.close();
			}
		} finally {
			raf.close();
		}
	}

	private static byte[] inflate(byte[] data, long size) throws Exception {
		java.util.zip.Inflater inf = new java.util.zip.Inflater(true);
		try {
			inf.setInput(data);
			byte[] buf = new byte[1 << 16];
			java.io.ByteArrayOutputStream bos =
					new java.io.ByteArrayOutputStream((int) Math.max(1024, size));
			while (!inf.finished()) {
				int r = inf.inflate(buf);
				if (r == 0) {
					if (inf.needsInput() || inf.needsDictionary()) break;
				}
				bos.write(buf, 0, r);
			}
			return bos.toByteArray();
		} finally {
			inf.end();
		}
	}

	private static int readGzip(File f, File out, Progress p) throws Exception {
		File plain = new File(f.getParentFile(), "import_plain.bin");
		InputStream gin = new GZIPInputStream(new BufferedInputStream(new FileInputStream(f)));
		OutputStream os = new FileOutputStream(plain);
		try {
			byte[] buf = new byte[8192];
			int r;
			while ((r = gin.read(buf)) > 0) os.write(buf, 0, r);
			os.flush();
		} finally {
			try { gin.close(); } catch (Exception ignored) { }
			os.close();
		}
		if (isTar(plain)) return readTar(plain, out, p);
		return saveSingle(plain, out, p);
	}

	// ==================== lz4 ====================

	/** .lz4 / .tar.lz4：解出内层，再看是 tar 还是单图 */
	private static int readLz4(File f, File out, Progress p) throws Exception {
		File plain = new File(f.getParentFile(), "import_lz4.bin");
		InputStream in = new BufferedInputStream(new FileInputStream(f));
		OutputStream os = new FileOutputStream(plain);
		try {
			Lz4Frame.decode(in, os);
			os.flush();
		} finally {
			try { in.close(); } catch (Exception ignored) { }
			os.close();
		}
		return isTar(plain) ? readTar(plain, out, p) : saveSingle(plain, out, p);
	}

	// ==================== tar ====================

	private static int readTar(File f, File out, Progress p) throws Exception {
		return readTar(f, out, p, null, new String[0]);
	}

	private static int readTar(File f, File out, Progress p,
							   java.util.Set<String> filter, String[] prefix) throws Exception {
		InputStream in = new BufferedInputStream(new FileInputStream(f));
		try {
			return readTarStream(in, out, p, filter, prefix);
		} finally {
			in.close();
		}
	}

	/** 手写 ustar 解析：512 字节头 + 512 对齐数据块 */
	private static int readTarStream(InputStream in, File out, Progress p) throws Exception {
		return readTarStream(in, out, p, null, new String[0]);
	}

	private static int readTarStream(InputStream in, File out, Progress p,
									 java.util.Set<String> filter, String[] prefix) throws Exception {
		byte[] h = new byte[512];
		int n = 0;
		String longName = null;

		while (true) {
			int got = readFully(in, h);
			if (got < 512) break;
			if (isZero(h)) break;

			String name = cstr(h, 0, 100);
			String pfx = cstr(h, 345, 155);
			if (pfx.length() > 0) name = pfx + "/" + name;

			long size = parseOctal(h, 124, 12);
			int type = h[156] & 0xFF;

			if (type == 'L') { // GNU 长文件名
				byte[] buf = new byte[(int) size];
				readFully(in, buf);
				longName = cstr(buf, 0, buf.length);
				skipPadding(in, size);
				continue;
			}
			if (type == 'x') {
				byte[] buf = new byte[(int) size];
				readFully(in, buf);
				String pax = parsePaxPath(buf);
				if (pax != null) longName = pax;
				skipPadding(in, size);
				continue;
			}
			if (type == '5' || type == 'g') { // 目录/扩展头
				skipFully(in, size);
				skipPadding(in, size);
				continue;
			}
			if (longName != null) {
				name = longName;
				longName = null;
			}

			if (isMedia(name) && size > 0 && accept(name, filter, prefix)) {
				if (extract(in, out, name, size)) {
					n++;
					if (p != null) p.onEntry(name, n);
				}
			} else {
				skipFully(in, size);
			}
			skipPadding(in, size);
		}
		return n;
	}

	private static boolean extract(InputStream in, File dir, String name, long size) throws Exception {
		File f = uniqueFile(dir, baseName(name));
		OutputStream os = new FileOutputStream(f);
		try {
			byte[] buf = new byte[8192];
			long left = size;
			while (left > 0) {
				int r = in.read(buf, 0, (int) Math.min(buf.length, left));
				if (r <= 0) break;
				os.write(buf, 0, r);
				left -= r;
			}
			os.flush();
		} finally {
			os.close();
		}
		return f.length() > 0;
	}

	// ==================== 单文件 ====================

	private static int saveSingle(File plain, File out, Progress p) throws Exception {
		byte[] head = new byte[12];
		FileInputStream fis = new FileInputStream(plain);
		try { fis.read(head); } finally { fis.close(); }
		if (!isImageBytes(head)) return 0;

		InputStream in = new BufferedInputStream(new FileInputStream(plain));
		try {
			if (save(in, out, "image_" + System.currentTimeMillis())) {
				if (p != null) p.onEntry("image", 1);
				return 1;
			}
		} finally {
			in.close();
		}
		return 0;
	}

	// ==================== 工具 ====================

	/** filter 为 null 表示全部；否则只接受分组在集合内的条目 */
	private static boolean accept(String entryName, java.util.Set<String> filter, String[] prefix) {
		if (filter == null) return true;
		return filter.contains(parentDir(entryName));
	}

	private static boolean isImage(String name) {
		int dot = name.lastIndexOf('.');
		if (dot < 0) return false;
		return IMAGE_EXT.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
	}

	public static boolean isVideoName(String name) {
		if (name == null) return false;
		int dot = name.lastIndexOf('.');
		if (dot < 0) return false;
		return VIDEO_EXT.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
	}

	/** 图片（含动图）或视频 */
	private static boolean isMedia(String name) {
		return isImage(name) || isVideoName(name);
	}

	private static boolean isImageBytes(byte[] b) {
		if (b.length < 4) return false;
		if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return true;              // JPEG
		if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return true; // PNG
		if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return true;                    // GIF
		if (b[0] == 'B' && b[1] == 'M') return true;                                   // BMP
		if (b.length < 12) return false;
		if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
				&& b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return true; // WebP
		// HEIC / HEIF / AVIF：偏移 4 起为 "ftyp" + brand
		if (b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
			String brand = new String(b, 8, 4);
			return brand.startsWith("hei") || brand.startsWith("hev")
					|| brand.startsWith("mif1") || brand.startsWith("avif")
					|| brand.startsWith("isom") || brand.startsWith("mp4") || brand.startsWith("qt");
		}
		// WebM / MKV (EBML)
		if (b.length >= 4 && (b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45
				&& (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) return true;
		// AVI (RIFF....AVI )
		if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
				&& b[8] == 'A' && b[9] == 'V' && b[10] == 'I') return true;
		// FLV
		if (b[0] == 'F' && b[1] == 'L' && b[2] == 'V') return true;
		return false;
	}

	private static boolean isTar(File f) {
		try {
			FileInputStream in = new FileInputStream(f);
			try {
				byte[] b = new byte[265];
				if (in.read(b) < 265) return false;
				return new String(b, 257, 5, "ISO-8859-1").equals("ustar");
			} finally {
				in.close();
			}
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean save(InputStream in, File dir, String entryName) throws Exception {
		File f = uniqueFile(dir, baseName(entryName));
		int bs = bufferSize();
		OutputStream os = new java.io.BufferedOutputStream(new FileOutputStream(f), bs);
		try {
			byte[] buf = new byte[bs];
			int r;
			while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
			os.flush();
		} finally {
			os.close();
		}
		return f.length() > 0;
	}

	private static String baseName(String name) {
		String s = name.replace('\\', '/');
		int i = s.lastIndexOf('/');
		if (i >= 0) s = s.substring(i + 1);
		return s.isEmpty() ? "image" : s;
	}

	private static File uniqueFile(File dir, String base) {
		File f = new File(dir, base);
		int i = 1;
		while (f.exists()) {
			int dot = base.lastIndexOf('.');
			if (dot > 0) f = new File(dir, base.substring(0, dot) + "_" + i + base.substring(dot));
			else f = new File(dir, base + "_" + i);
			i++;
		}
		return f;
	}

	private static void copyToFile(Context c, Uri uri, File dst) throws Exception {
		InputStream in = c.getContentResolver().openInputStream(uri);
		if (in == null) throw new Exception("无法读取文件");
		int bs = bufferSize();
		OutputStream os = new java.io.BufferedOutputStream(new FileOutputStream(dst), bs);
		try {
			byte[] buf = new byte[bs];
			int r;
			while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
			os.flush();
		} finally {
			try { in.close(); } catch (Exception ignored) { }
			os.close();
		}
	}

	private static int readFully(InputStream in, byte[] b) throws Exception {
		int off = 0;
		while (off < b.length) {
			int r = in.read(b, off, b.length - off);
			if (r < 0) break;
			off += r;
		}
		return off;
	}

	private static void skipFully(InputStream in, long n) throws Exception {
		byte[] b = new byte[8192];
		while (n > 0) {
			int r = in.read(b, 0, (int) Math.min(b.length, n));
			if (r < 0) return;
			n -= r;
		}
	}

	private static void skipPadding(InputStream in, long size) throws Exception {
		long pad = (512 - (size % 512)) % 512;
		if (pad > 0) skipFully(in, pad);
	}

	private static boolean isZero(byte[] b) {
		for (byte x : b) if (x != 0) return false;
		return true;
	}

	/** 从 PAX 扩展头里取真实路径（path=...） */
	private static String parsePaxPath(byte[] buf) {
		String text = ZipLite.decode(buf);
		for (String line : text.split("\n")) {
			int sp = line.indexOf(' ');
			if (sp < 0) continue;
			String kv = line.substring(sp + 1);
			if (kv.startsWith("path=")) return kv.substring(5);
		}
		return null;
	}

	private static String cstr(byte[] b, int off, int len) {
		int end = off;
		int max = Math.min(off + len, b.length);
		while (end < max && b[end] != 0) end++;
		byte[] raw = new byte[end - off];
		System.arraycopy(b, off, raw, 0, raw.length);
		return ZipLite.decode(raw).trim();
	}

	private static long parseOctal(byte[] b, int off, int len) {
		String s = cstr(b, off, len).replace("\0", "").trim();
		if (s.isEmpty()) return 0;
		try {
			return Long.parseLong(s, 8);
		} catch (Exception e) {
			return 0;
		}
	}
}
