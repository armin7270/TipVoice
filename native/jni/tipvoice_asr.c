// SPDX-License-Identifier: GPL-3.0-or-later
// JNI bridge between ir.tipstopnetwork.tipvoice.engine.TinyAsrNative and the tinyasr C API (native/tinyasr/include/tinyasr.h).
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "tinyasr.h"
#include "tinylid.h"

static void throw_io(JNIEnv *env, const char *msg) {
    jclass cls = (*env)->FindClass(env, "java/io/IOException");
    if (cls != NULL) (*env)->ThrowNew(env, cls, msg);
}

static uint8_t *read_file(const char *path, size_t *len) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return NULL; }
    long size = ftell(f);
    if (size <= 0 || fseek(f, 0, SEEK_SET) != 0) { fclose(f); return NULL; }
    uint8_t *buf = malloc((size_t) size);
    if (buf != NULL && fread(buf, 1, (size_t) size, f) != (size_t) size) { free(buf); buf = NULL; }
    fclose(f);
    *len = (size_t) size;
    return buf;
}

// Pins the calling thread to the biggest cores and returns how many there are (0: unknown). See tinyasr.h.
static int pin_to_big_cores(void) {
#ifdef __linux__
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
#else
    return 0;
#endif
}

JNIEXPORT jint JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeVersion(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return (jint) tinyasr_version();
}

JNIEXPORT jlong JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeLoad(JNIEnv *env, jclass cls, jstring asrPath,
                                                                       jstring vadPath, jint threads) {
    (void) cls;
    const char *ap = (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vp = (*env)->GetStringUTFChars(env, vadPath, NULL);
    size_t alen = 0, vlen = 0;
    uint8_t *asr = ap ? read_file(ap, &alen) : NULL;
    uint8_t *vad = vp ? read_file(vp, &vlen) : NULL;
    if (ap) (*env)->ReleaseStringUTFChars(env, asrPath, ap);
    if (vp) (*env)->ReleaseStringUTFChars(env, vadPath, vp);
    if (asr == NULL || vad == NULL) {
        free(asr); free(vad);
        throw_io(env, "Could not read the language pack files");
        return 0;
    }
    char err[256] = {0};
    tinyasr_models *m = tinyasr_load(asr, alen, vad, vlen, err, sizeof err);
    free(asr); free(vad);
    if (m == NULL) {
        char msg[300];
        snprintf(msg, sizeof msg, "Language pack failed to load: %s", err[0] ? err : "unknown error");
        throw_io(env, msg);
        return 0;
    }
    if (threads > 1) tinyasr_set_threads(m, (uint32_t) threads);
    return (jlong) (intptr_t) m;
}

JNIEXPORT jint JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativePinBigCores(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return pin_to_big_cores();
}

JNIEXPORT void JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeFree(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    tinyasr_free((tinyasr_models *) (intptr_t) handle);
}

JNIEXPORT jobjectArray JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeLanguages(JNIEnv *env, jclass cls,
                                                                                   jlong handle) {
    (void) cls;
    const tinyasr_models *m = (const tinyasr_models *) (intptr_t) handle;
    uint32_t n = tinyasr_lang_count(m);
    jobjectArray out = (*env)->NewObjectArray(env, (jsize) n, (*env)->FindClass(env, "java/lang/String"), NULL);
    for (uint32_t i = 0; out != NULL && i < n; i++) {
        const char *code = tinyasr_lang(m, i);
        jstring s = (*env)->NewStringUTF(env, code ? code : "");
        (*env)->SetObjectArrayElement(env, out, (jsize) i, s);
        (*env)->DeleteLocalRef(env, s);
    }
    return out;
}

// Transcribes a whole recording in exactly one language (tinyasr v10).
// Returns "<lang>\n[{word}, ...]": the language recognized in and all words.
JNIEXPORT jstring JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeTranscribe(JNIEnv *env, jclass cls,
                                                                               jlong handle, jfloatArray pcm,
                                                                               jstring lang, jint beam) {
    (void) cls;
    const tinyasr_models *m = (const tinyasr_models *) (intptr_t) handle;
    if (m == NULL) { throw_io(env, "No language pack loaded"); return NULL; }
    const char *l = lang ? (*env)->GetStringUTFChars(env, lang, NULL) : NULL;
    char err[256] = {0};
    tinyasr_file *f = tinyasr_file_new(m, l, (uint32_t) (beam < 0 ? 0 : beam), err, sizeof err);
    if (l) (*env)->ReleaseStringUTFChars(env, lang, l);
    if (f == NULL) {
        char msg[300];
        snprintf(msg, sizeof msg, "Could not start transcription: %s", err[0] ? err : "unknown error");
        throw_io(env, msg);
        return NULL;
    }
    jsize n = (*env)->GetArrayLength(env, pcm);
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples != NULL) {
        tinyasr_file_push(f, samples, (size_t) n);
        (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    }
    tinyasr_file_finish(f);

    size_t cap = 4096, len = 0;
    char *buf = malloc(cap);
    if (buf == NULL) { tinyasr_file_free(f); throw_io(env, "Out of memory"); return NULL; }
    buf[0] = '\0';
    int words = 0;
    const char *piece;
    while ((piece = tinyasr_file_next(f)) != NULL) {
        // piece is a JSON array "[...]"; append its inner items.
        const char *start = strchr(piece, '[');
        const char *end = strrchr(piece, ']');
        if (start == NULL || end == NULL || end <= start + 1) continue;
        size_t inner = (size_t) (end - start - 1);
        int blank = 1;
        for (size_t i = 0; i < inner; i++) if (start[1 + i] != ' ' && start[1 + i] != '\n') { blank = 0; break; }
        if (blank) continue;
        if (len + inner + 2 >= cap) {
            while (len + inner + 2 >= cap) cap *= 2;
            char *grown = realloc(buf, cap);
            if (grown == NULL) { free(buf); tinyasr_file_free(f); throw_io(env, "Out of memory"); return NULL; }
            buf = grown;
        }
        if (words++) buf[len++] = ',';
        memcpy(buf + len, start + 1, inner);
        len += inner;
        buf[len] = '\0';
    }
    const char *flang = tinyasr_file_lang(f);
    size_t llen = flang ? strlen(flang) : 0;
    char *out = malloc(llen + len + 4);
    if (out == NULL) { free(buf); tinyasr_file_free(f); throw_io(env, "Out of memory"); return NULL; }
    if (llen) memcpy(out, flang, llen);
    out[llen] = '\n';
    out[llen + 1] = '[';
    memcpy(out + llen + 2, buf, len);
    out[llen + 2 + len] = ']';
    out[llen + 3 + len] = '\0';
    free(buf);
    tinyasr_file_free(f);
    jstring result = (*env)->NewStringUTF(env, out);
    free(out);
    return result;
}

// ---- Live (streaming) sessions: partial text while recording. Preview only; the final transcript still comes
// from nativeTranscribe over the whole recording. Failures return 0 / NULL instead of throwing, so the caller can
// silently drop the preview and keep dictation working.

static double monotonic_seconds(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0.0;
    return (double) ts.tv_sec + (double) ts.tv_nsec / 1e9;
}

// Returns a session handle in the one language [lang], or 0 when it could not start.
JNIEXPORT jlong JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeSessionNew(
        JNIEnv *env, jclass cls, jlong handle, jstring lang, jint beam, jboolean lowCpu) {
    (void) cls;
    const tinyasr_models *m = (const tinyasr_models *) (intptr_t) handle;
    if (m == NULL) return 0;
    const char *l = lang ? (*env)->GetStringUTFChars(env, lang, NULL) : NULL;
    char err[256] = {0};
    tinyasr_session *session = tinyasr_session_new(m, l, monotonic_seconds,
                                                   (uint32_t) (beam < 0 ? 0 : beam), lowCpu ? 1 : 0,
                                                   err, sizeof err);
    if (l) (*env)->ReleaseStringUTFChars(env, lang, l);
    return (jlong) (intptr_t) session;
}

// Feeds mono 16 kHz float PCM; returns the JSON array of events (commit / partial / replace / language / eou),
// or NULL for a null session. The native string is copied by NewStringUTF before the next session call.
JNIEXPORT jstring JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeSessionPush(
        JNIEnv *env, jclass cls, jlong session, jfloatArray pcm) {
    (void) cls;
    tinyasr_session *s = (tinyasr_session *) (intptr_t) session;
    if (s == NULL || pcm == NULL) return NULL;
    jsize n = (*env)->GetArrayLength(env, pcm);
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return NULL;
    const char *events = tinyasr_session_push(s, samples, (size_t) n);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    return events ? (*env)->NewStringUTF(env, events) : NULL;
}

// Flushes the session; returns the final JSON array of events, or NULL for a null session.
JNIEXPORT jstring JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeSessionFinish(
        JNIEnv *env, jclass cls, jlong session) {
    (void) cls;
    tinyasr_session *s = (tinyasr_session *) (intptr_t) session;
    if (s == NULL) return NULL;
    const char *events = tinyasr_session_finish(s);
    return events ? (*env)->NewStringUTF(env, events) : NULL;
}

JNIEXPORT void JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeSessionFree(
        JNIEnv *env, jclass cls, jlong session) {
    (void) env; (void) cls;
    tinyasr_session_free((tinyasr_session *) (intptr_t) session);
}

// ---- tinylid spoken-language identification (0.1.38): which of the candidates is spoken.
// Failures return 0 / NULL so the caller silently stays with the manual language.

JNIEXPORT jlong JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeLidLoad(
        JNIEnv *env, jclass cls, jstring lidPath, jstring vadPath) {
    (void) cls;
    const char *lp = lidPath ? (*env)->GetStringUTFChars(env, lidPath, NULL) : NULL;
    const char *vp = vadPath ? (*env)->GetStringUTFChars(env, vadPath, NULL) : NULL;
    size_t llen = 0, vlen = 0;
    uint8_t *lid = lp ? read_file(lp, &llen) : NULL;
    uint8_t *vad = vp ? read_file(vp, &vlen) : NULL;
    if (lp) (*env)->ReleaseStringUTFChars(env, lidPath, lp);
    if (vp) (*env)->ReleaseStringUTFChars(env, vadPath, vp);
    if (lid == NULL || vad == NULL) { free(lid); free(vad); return 0; }
    TinylidModel *m = tinylid_load(lid, llen);
    free(lid);
    if (m == NULL) { free(vad); return 0; }
    // Hear only the speech (silence/music/noise left out), as tinylid recommends.
    if (tinylid_set_vad(m, vad, vlen) != 0) { free(vad); tinylid_free(m); return 0; }
    free(vad);
    return (jlong) (intptr_t) m;
}

// Returns "<lang> <p>" (p = probability among the candidates), or NULL for no speech /
// no known candidate. Candidates restrict the verdict, e.g. "fa,az".
JNIEXPORT jstring JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeLidDetect(
        JNIEnv *env, jclass cls, jlong handle, jfloatArray pcm, jstring candidates) {
    (void) cls;
    TinylidModel *m = (TinylidModel *) (intptr_t) handle;
    if (m == NULL || pcm == NULL) return NULL;
    jsize n = (*env)->GetArrayLength(env, pcm);
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return NULL;
    const char *c = candidates ? (*env)->GetStringUTFChars(env, candidates, NULL) : NULL;
    char lang[32] = {0};
    float p = 0.0f;
    int32_t ok = tinylid_detect(m, samples, (size_t) n, c, lang, sizeof lang, &p);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    if (c) (*env)->ReleaseStringUTFChars(env, candidates, c);
    if (ok != 1 || lang[0] == '\0') return NULL;
    char out[64];
    snprintf(out, sizeof out, "%s %.4f", lang, (double) p);
    return (*env)->NewStringUTF(env, out);
}

JNIEXPORT void JNICALL Java_ir_tipstopnetwork_tipvoice_engine_TinyAsrNative_nativeLidFree(
        JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    tinylid_free((TinylidModel *) (intptr_t) handle);
}
