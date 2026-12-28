#include <jni.h>
#include <stdint.h>
#include <string.h>
#include "tinyasr.h"

#define FN(name) Java_ir_farsivoice_Asr_##name
#define PTR(type, v) ((type *)(intptr_t)(v))

JNIEXPORT jlong JNICALL FN(load)(JNIEnv *env, jclass c, jstring asr, jstring vad, jstring par, jint threads) {
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    const char *p = (*env)->GetStringUTFChars(env, par, NULL);
    char err[256];
    tinyasr_models *m = tinyasr_load_file(a, v, err, sizeof err);
    if (m != NULL) {
        tinyasr_set_para_file(m, p, err, sizeof err); /* optional: dictation works without it */
        tinyasr_set_threads(m, (uint32_t)threads);
    }
    (*env)->ReleaseStringUTFChars(env, asr, a);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    (*env)->ReleaseStringUTFChars(env, par, p);
    return (jlong)(intptr_t)m;
}

JNIEXPORT jlong JNICALL FN(start)(JNIEnv *env, jclass c, jlong m) {
    char err[256];
    return (jlong)(intptr_t)tinyasr_session_new(PTR(tinyasr_models, m), "fa", NULL, 0, 0, err, sizeof err);
}

/* Bytes, not NewStringUTF: JNI strings are "modified UTF-8", the library returns standard UTF-8. */
static jbyteArray bytes(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize)strlen(s);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)s);
    return out;
}

JNIEXPORT jbyteArray JNICALL FN(push)(JNIEnv *env, jclass c, jlong s, jfloatArray pcm, jint n) {
    jfloat *data = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (data == NULL) return NULL;
    const char *events = tinyasr_session_push(PTR(tinyasr_session, s), data, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcm, data, JNI_ABORT);
    return bytes(env, events);
}

JNIEXPORT jbyteArray JNICALL FN(finish)(JNIEnv *env, jclass c, jlong s) {
    return bytes(env, tinyasr_session_finish(PTR(tinyasr_session, s)));
}

JNIEXPORT void JNICALL FN(freeSession)(JNIEnv *env, jclass c, jlong s) {
    tinyasr_session_free(PTR(tinyasr_session, s));
}

JNIEXPORT void JNICALL FN(free)(JNIEnv *env, jclass c, jlong m) {
    tinyasr_free(PTR(tinyasr_models, m));
}
