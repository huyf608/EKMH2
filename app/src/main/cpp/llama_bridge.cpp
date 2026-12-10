#include <jni.h>
#include <string>
#include <vector>
#include <android/log.h>
#include "llama.h"
#include "ggml-backend.h"
#include <dlfcn.h>

#define LOG_TAG "HyBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// 把 llama.cpp 的原生日志写到文件，便于排查加载失败
#include <cstdio>
static FILE *g_log = nullptr;
static void log_cb(ggml_log_level level, const char *text, void *user) {
    if (!g_log) g_log = fopen("/sdcard/Download/DSH-Go/llama_native.log", "a");
    if (g_log) { fputs(text, g_log); fflush(g_log); }
    __android_log_print(ANDROID_LOG_ERROR, "LlamaNative", "%s", text);
}

// 腾讯的 backend 是独立动态库（libggml-cpu-android_*.so），必须 dlopen 才会注册
static void bridge_log(const char *msg) {
    FILE *f = fopen("/sdcard/Download/DSH-Go/llama_native.log", "a");
    if (f) { fputs(msg, f); fputc('\n', f); fclose(f); }
    LOGE("%s", msg);
}

static void load_cpu_backends() {
    const char *names[] = {
        "libggml-cpu-android_armv9.2_2.so", "libggml-cpu-android_armv9.2_1.so",
        "libggml-cpu-android_armv9.0_1.so", "libggml-cpu-android_armv8.6_1.so",
        "libggml-cpu-android_armv8.2_2.so", "libggml-cpu-android_armv8.2_1.so",
        "libggml-cpu-android_armv8.0_1.so"
    };
    for (int i = 0; i < 7; i++) {
        void *h = dlopen(names[i], RTLD_NOW | RTLD_GLOBAL);
        if (h) { char b[128]; snprintf(b, sizeof b, "dlopen backend loaded: %s", names[i]); bridge_log(b); return; }
        else   { LOGE("backend miss: %s (%s)", names[i], dlerror()); }
    }
}

static llama_model   *g_model = nullptr;
static llama_context *g_ctx   = nullptr;
static const llama_vocab *g_vocab = nullptr;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ekmhckq_app_LlamaBridge_loadModel(JNIEnv *env, jclass, jstring path, jint nCtx, jint nThreads, jstring libDir) {
    const char *p = env->GetStringUTFChars(path, nullptr);
    llama_log_set(log_cb, nullptr);
    // load_all 只扫系统路径，Android 的后端库在 APK 的 lib 目录，必须显式 load
    bridge_log("loadModel begin");
    // 关键：不要链接 libggml（否则运行时会有两份注册表导致崩溃）
    // 用 dlopen + dlsym 走唯一实例
    if (libDir != nullptr) {
        const char *dir = env->GetStringUTFChars(libDir, nullptr);
        char path[512];
        // 先让 libggml 以唯一实例加载
        snprintf(path, sizeof path, "%s/libggml.so", dir);
        void *h = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
        bridge_log(h ? "libggml dlopen ok" : "libggml dlopen FAILED");
        if (h) {
            typedef void *(*load_fn)(const char *);
            load_fn loadf = (load_fn) dlsym(h, "ggml_backend_load");
            bridge_log(loadf ? "dlsym ggml_backend_load ok" : "dlsym FAILED");
            if (loadf) {
                const char *names[] = {
                    "libggml-cpu-android_armv9.2_2.so", "libggml-cpu-android_armv9.2_1.so",
                    "libggml-cpu-android_armv9.0_1.so", "libggml-cpu-android_armv8.6_1.so",
                    "libggml-cpu-android_armv8.2_2.so", "libggml-cpu-android_armv8.2_1.so",
                    "libggml-cpu-android_armv8.0_1.so"
                };
                for (int i = 0; i < 7; i++) {
                    char full[512];
                    snprintf(full, sizeof full, "%s/%s", dir, names[i]);
                    void *reg = loadf(full);
                    char msg[600];
                    snprintf(msg, sizeof msg, "load(%s) -> %p", names[i], reg);
                    bridge_log(msg);
                    if (reg) break;
                }
            }
        }
        env->ReleaseStringUTFChars(libDir, dir);
    }
    bridge_log("backend setup done");
    bridge_log("backend setup done");
    llama_backend_init();
    {
        size_t n = ggml_backend_dev_count();
        char b[96];
        snprintf(b, sizeof b, "backend dev count = %zu", n);
        bridge_log(b);
    }

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    g_model = llama_model_load_from_file(p, mp);
    env->ReleaseStringUTFChars(path, p);
    if (!g_model) { LOGE("load model failed (see llama_native.log)"); return JNI_FALSE; }

    g_vocab = llama_model_get_vocab(g_model);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = nCtx > 0 ? nCtx : 512;
    cp.n_threads = nThreads > 0 ? nThreads : 4;
    cp.n_threads_batch = cp.n_threads;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) { LOGE("create context failed"); return JNI_FALSE; }
    LOGI("model ready");
    return JNI_TRUE;
}

static std::string tokenToPiece(const llama_vocab *v, llama_token id) {
    char buf[256];
    int n = llama_token_to_piece(v, id, buf, sizeof(buf), 0, true);
    if (n <= 0) return "";
    return std::string(buf, n);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ekmhckq_app_LlamaBridge_generate(JNIEnv *env, jclass, jstring jprompt, jint maxTokens) {
    if (!g_model || !g_ctx) return env->NewStringUTF("");

    const char *prompt = env->GetStringUTFChars(jprompt, nullptr);
    std::string text(prompt);
    env->ReleaseStringUTFChars(jprompt, prompt);

    // 清空上下文，避免上一句残留
    llama_memory_clear(llama_get_memory(g_ctx), true);

    std::vector<llama_token> tokens(text.size() + 16);
    int n = llama_tokenize(g_vocab, text.c_str(), (int) text.size(),
                           tokens.data(), (int) tokens.size(), true, true);
    if (n < 0) {
        tokens.resize(-n);
        n = llama_tokenize(g_vocab, text.c_str(), (int) text.size(),
                           tokens.data(), (int) tokens.size(), true, true);
    }
    if (n <= 0) return env->NewStringUTF("");
    tokens.resize(n);

    llama_batch batch = llama_batch_get_one(tokens.data(), n);
    if (llama_decode(g_ctx, batch) != 0) { LOGE("prompt decode failed"); return env->NewStringUTF(""); }

    llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    std::string out;
    for (int i = 0; i < maxTokens; i++) {
        llama_token id = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(g_vocab, id)) break;
        out += tokenToPiece(g_vocab, id);
        llama_batch b1 = llama_batch_get_one(&id, 1);
        if (llama_decode(g_ctx, b1) != 0) break;
    }
    llama_sampler_free(smpl);
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_ekmhckq_app_LlamaBridge_release(JNIEnv *, jclass) {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_vocab = nullptr;
}
