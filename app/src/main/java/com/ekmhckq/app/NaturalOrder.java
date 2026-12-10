package com.ekmhckq.app;

import java.io.File;
import java.util.Comparator;

/** 文件名自然排序：1.jpg < 2.jpg < 10.jpg */
public final class NaturalOrder implements Comparator<File> {

	public static final NaturalOrder INSTANCE = new NaturalOrder();

	private NaturalOrder() {
	}

	@Override
	public int compare(File a, File b) {
		return compareNames(a.getName(), b.getName());
	}

	public static int compareNames(String x, String y) {
		int i = 0, j = 0;
		while (i < x.length() && j < y.length()) {
			char cx = x.charAt(i), cy = y.charAt(j);
			if (Character.isDigit(cx) && Character.isDigit(cy)) {
				int si = i, sj = j;
				while (i < x.length() && Character.isDigit(x.charAt(i))) i++;
				while (j < y.length() && Character.isDigit(y.charAt(j))) j++;
				String nx = trimZeros(x.substring(si, i));
				String ny = trimZeros(y.substring(sj, j));
				if (nx.length() != ny.length()) return nx.length() - ny.length();
				int c = nx.compareTo(ny);
				if (c != 0) return c;
			} else {
				if (cx != cy) return cx - cy;
				i++;
				j++;
			}
		}
		return (x.length() - i) - (y.length() - j);
	}

	private static String trimZeros(String s) {
		int k = 0;
		while (k < s.length() - 1 && s.charAt(k) == '0') k++;
		return s.substring(k);
	}
}
