package sun.misc;

import java.lang.reflect.Field;

/**
 * 编译期占位类：Android 运行时自带 sun.misc.Unsafe（boot 类优先），
 * 这个声明只用于让 aircompressor 通过编译，不会被真正加载。
 */
public final class Unsafe {

	public static final Unsafe theUnsafe = null;

	// 编译期常量：会被内联，运行时不需要真字段
	public static final int ARRAY_BYTE_BASE_OFFSET = 16;
	public static final int ARRAY_BYTE_INDEX_SCALE = 1;
	public static final int ARRAY_SHORT_BASE_OFFSET = 16;
	public static final int ARRAY_INT_BASE_OFFSET = 16;
	public static final int ARRAY_LONG_BASE_OFFSET = 16;

	public int arrayBaseOffset(Class<?> clazz) { return 16; }
	public int arrayIndexScale(Class<?> clazz) { return 1; }

	public long objectFieldOffset(Field f) { return 0; }
	public long staticFieldOffset(Field f) { return 0; }

	public byte getByte(Object o, long off) { return 0; }
	public short getShort(Object o, long off) { return 0; }
	public int getInt(Object o, long off) { return 0; }
	public long getLong(Object o, long off) { return 0; }

	public void putByte(Object o, long off, byte v) { }
	public void putShort(Object o, long off, short v) { }
	public void putInt(Object o, long off, int v) { }
	public void putLong(Object o, long off, long v) { }

	public byte getByte(long addr) { return 0; }
	public short getShort(long addr) { return 0; }
	public int getInt(long addr) { return 0; }
	public long getLong(long addr) { return 0; }

	public void putByte(long addr, byte v) { }
	public void putShort(long addr, short v) { }
	public void putInt(long addr, int v) { }
	public void putLong(long addr, long v) { }

	public void copyMemory(Object src, long srcOff, Object dst, long dstOff, long len) { }
	public void copyMemory(long src, long dst, long len) { }
}
