package LlopiSA5D2F15COM1919;

import com.mojang.blaze3d.MethodsReturnNonnullByDefault;
import java.util.HashMap;

@MethodsReturnNonnullByDefault
public class Y {
    public static HashMap<Class, byte[]> cachedClassBytes = new HashMap<>();

    public static byte[] nativeCallJava(Class capturedClass, ClassLoader itsClassLoader, String className, byte[] classBytesIn) {
        // 如果你不需要字节码修改功能，直接返回原字节码
        return classBytesIn;
    }
    public static native void javaCallNative(Class cls);
    public static native void redefineClasses(Class<?> targetClass, byte[] newClassBytes);
}