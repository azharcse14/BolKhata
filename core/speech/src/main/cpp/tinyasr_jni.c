// JNI for com.bolkhata.core.speech.TinyAsr: a thin layer over tinyasr.h. Handles are C pointers; 0 is NULL, which
// every tinyasr function accepts. Built by tools/build_tinyasr.sh.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "tinyasr.h"

#define FN(type, name) JNIEXPORT type JNICALL Java_com_bolkhata_core_speech_TinyAsr_##name
#define MAX_CPUS 64

static void throw_error(JNIEnv *env, const char *message) {
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), message);
}

// Bytes, not a Java string: JNI strings use a modified UTF-8.
static jbyteArray to_bytes(JNIEnv *env, const char *json) {
    if (json == NULL) return NULL;
    jsize n = (jsize)strlen(json);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)json);
    return out;
}

// Advice from tinyasr.h: run on the big cores only, with one thread for each. Returns their number, or 1.
static int pin_to_big_cores(void) {
    int capacity[MAX_CPUS], n = 0, max = 0, big = 0;
    for (; n < MAX_CPUS; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &capacity[n]) != 1) capacity[n] = 0;
        fclose(f);
        if (capacity[n] > max) max = capacity[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++)
        if (max > 0 && capacity[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    if (big == 0 || sched_setaffinity(0, sizeof set, &set) != 0) return 1;
    return big < 4 ? big : 4;
}

// Call every function on the same thread.
FN(jlong, load)(JNIEnv *env, jobject self, jstring model, jstring vad) {
    char err[512] = {0};
    const char *m = (*env)->GetStringUTFChars(env, model, NULL);
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    tinyasr_models *models = tinyasr_load_file(m, v, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, model, m);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    if (models == NULL) throw_error(env, err);
    else tinyasr_set_threads(models, (uint32_t)pin_to_big_cores());
    return (jlong)(intptr_t)models;
}

FN(void, free)(JNIEnv *env, jobject self, jlong models) { tinyasr_free((tinyasr_models *)(intptr_t)models); }

FN(jlong, start)(JNIEnv *env, jobject self, jlong models, jstring language) {
    char err[512] = {0};
    const char *l = (*env)->GetStringUTFChars(env, language, NULL);
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)(intptr_t)models, l, NULL, 0, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, language, l);
    if (s == NULL) throw_error(env, err);
    return (jlong)(intptr_t)s;
}

FN(jbyteArray, push)(JNIEnv *env, jobject self, jlong session, jfloatArray pcm, jint count) {
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return NULL;
    const char *json = tinyasr_session_push((tinyasr_session *)(intptr_t)session, samples, (size_t)count);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    return to_bytes(env, json);
}

FN(jbyteArray, finish)(JNIEnv *env, jobject self, jlong session) {
    return to_bytes(env, tinyasr_session_finish((tinyasr_session *)(intptr_t)session));
}

FN(void, end)(JNIEnv *env, jobject self, jlong session) {
    tinyasr_session_free((tinyasr_session *)(intptr_t)session);
}
