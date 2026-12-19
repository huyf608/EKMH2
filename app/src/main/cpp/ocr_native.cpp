#include <jni.h>

// OCR 预处理：ARGB int[] -> 3 通道 BGR float[]（归一化到 [-1,1]）
extern "C" JNIEXPORT void JNICALL
Java_com_ekmhckq_app_OcrNative_normBgr(JNIEnv *env, jclass clazz,
        jintArray pixels, jint w, jint h, jfloatArray out) {
    if (pixels == nullptr || out == nullptr) return;
    jsize n = env->GetArrayLength(pixels);
    int wh = (int) w * (int) h;
    if (n < wh || env->GetArrayLength(out) < wh * 3) return;
    jint *p = env->GetIntArrayElements(pixels, nullptr);
    jfloat *o = env->GetFloatArrayElements(out, nullptr);
    for (int i = 0; i < wh; i++) {
        int v = p[i];
        o[i] = ((v & 0xFF) / 255.0f - 0.5f) / 0.5f;
        o[wh + i] = (((v >> 8) & 0xFF) / 255.0f - 0.5f) / 0.5f;
        o[2 * wh + i] = (((v >> 16) & 0xFF) / 255.0f - 0.5f) / 0.5f;
    }
    env->ReleaseIntArrayElements(pixels, p, JNI_ABORT);
    env->ReleaseFloatArrayElements(out, o, 0);
}
